package com.enonic.xp.core.impl.app;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import com.google.common.io.ByteSource;

import com.enonic.xp.app.ApplicationDescriptor;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.core.internal.Millis;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.icon.IconUpdate;
import com.enonic.xp.node.CreateNodeParams;
import com.enonic.xp.node.DeleteNodeParams;
import com.enonic.xp.node.ListNodesParams;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeIds;
import com.enonic.xp.node.NodeListEntry;
import com.enonic.xp.node.NodeName;
import com.enonic.xp.node.NodeNotFoundException;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.node.Nodes;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.schema.SchemaNodePropertyNames;
import com.enonic.xp.util.BinaryReference;

public class ApplicationRepoServiceImpl
    implements ApplicationRepoService
{
    // the applications are the children of the root of the application repository, see ApplicationRepoConstants
    static final NodePath APPLICATIONS_ROOT = NodePath.ROOT;

    private static final String MIGRATED = "migrated";

    private final NodeService nodeService;

    public ApplicationRepoServiceImpl( final NodeService nodeService )
    {
        this.nodeService = nodeService;
    }

    @Override
    public Node upsertApplicationNode( final AppInfo application, final ByteSource source )
    {
        return upsertApplicationNode( application, source, Millis.now() );
    }

    @Override
    public Node upsertApplicationNode( final AppInfo application, final ByteSource source, final Instant installedTime )
    {
        if ( doGetNodeByName( application.name ) != null )
        {
            return this.nodeService.update( ApplicationNodeTransformer.toUpdateNodeParams( application, source, installedTime ) );
        }
        else
        {
            return this.nodeService.create( ApplicationNodeTransformer.toCreateNodeParams( application, source, installedTime ) );
        }
    }

    @Override
    public Node createApplicationNode( final ApplicationKey applicationKey )
    {
        return ApplicationHelper.runAsAdmin( () -> {
            final PropertyTree data = new PropertyTree();
            final Instant now = Millis.now();
            data.setInstant( ApplicationPropertyNames.INSTALLED_TIME, now );
            data.setInstant( ApplicationPropertyNames.MODIFIED_TIME, now );
            data.setLong( ApplicationPropertyNames.SCHEMA_REVISION, 0L );
            return this.nodeService.create( CreateNodeParams.create()
                                                .parent( APPLICATIONS_ROOT )
                                                .name( applicationKey.getName() )
                                                .data( data )
                                                .inheritPermissions( true )
                                                .refresh( RefreshMode.ALL )
                                                .build() );
        } );
    }

    /**
     * Node of an application in the application repository: it holds the application descriptor and icon, and is the parent of
     * the persisted schema ({@code cms}).
     */
    static NodePath applicationNodePath( final ApplicationKey applicationKey )
    {
        return new NodePath( APPLICATIONS_ROOT, NodeName.from( applicationKey.getName() ) );
    }

    /**
     * Root of the persisted schema ({@code cms}) below the application node.
     */
    static NodePath cmsNodePath( final ApplicationKey applicationKey )
    {
        return new NodePath( applicationNodePath( applicationKey ), SchemaNodeLayout.CMS_NODE_PATH.getName() );
    }

    /**
     * Node of the persisted cms descriptor ({@code cms/cms}), the marker of an application owning a schema.
     */
    static NodePath cmsDescriptorNodePath( final ApplicationKey applicationKey )
    {
        return schemaNodePath( applicationKey, SchemaNodeLayout.Kind.CMS.nodePath( null ) );
    }

    /**
     * The absolute path of a schema node located relative to the application node.
     */
    static NodePath schemaNodePath( final ApplicationKey applicationKey, final NodePath relativePath )
    {
        return new NodePath( applicationNodePath( applicationKey ) + relativePath.toString() );
    }

    @Override
    public void deleteApplicationNode( final ApplicationKey applicationKey )
    {
        this.nodeService.delete( DeleteNodeParams.create()
                                           .nodePath( applicationNodePath( applicationKey ) )
                                           .refresh( RefreshMode.ALL )
                                           .build() );
    }

    /**
     * The previously persisted schema is replaced by the new one. A failure while writing leaves no schema at all
     * (the persisted nodes are removed again), never a mix of old and new: reinstalling a fixed version repairs it.
     * The {@code cms} node exists once a cms schema is persisted, it marks the application as owning a schema; the descriptor is
     * persisted on the application node once the application ships a descriptor or an icon, whether or not it owns a schema.
     */
    @Override
    public void persistApplicationSchema( final ApplicationKey applicationKey, final Map<String, ByteSource> resources )
    {
        ApplicationHelper.runAsAdmin( () -> {
            final NodePath appPath = applicationNodePath( applicationKey );

            // the old schema goes with its revision: the revision written last is new to the node, whatever the old one was
            deletePersistedSchema( appPath );
            final Map<NodePath, PersistedNode> nodes;

            try
            {
                nodes = groupByNode( resources );

                final PersistedNode application = nodes.remove( NodePath.ROOT );
                if ( application != null )
                {
                    // an icon without a descriptor still needs the descriptor to be attached to
                    final String yaml = application.descriptor != null
                        ? readString( application.descriptor )
                        : YmlApplicationDescriptorSerializer.serialize( ApplicationDescriptor.create().key( applicationKey ).build() );
                    final IconUpdate iconUpdate =
                        application.icon != null ? IconUpdate.replace( application.icon, application.iconMimeType ) : IconUpdate.KEEP;
                    // the descriptor as shipped: written to a node the old one was removed from, nothing to count
                    writeApplicationDescriptor( appPath, yaml, iconUpdate, false );
                }

                if ( !nodes.isEmpty() )
                {
                    // the cms node is the marker of an application owning a schema: created as soon as it ships one
                    this.nodeService.create( CreateNodeParams.create()
                                                 .name( SchemaNodeLayout.CMS_NODE_PATH.getName() )
                                                 .parent( appPath )
                                                 .inheritPermissions( true )
                                                 .refresh( RefreshMode.ALL )
                                                 .build() );
                    nodes.forEach( ( relativePath, node ) -> createSchemaNode( appPath, relativePath, node ) );
                }
            }
            catch ( RuntimeException e )
            {
                try
                {
                    deletePersistedSchema( appPath );
                    markSchemaPersisted( applicationKey );
                }
                catch ( Exception cleanupFailure )
                {
                    e.addSuppressed( cleanupFailure );
                }
                throw e;
            }

            markSchemaPersisted( applicationKey );
            this.nodeService.refresh( RefreshMode.ALL );
        } );
    }

    // a node as persisted: its descriptor and, for the kinds that have one, its icon
    private static final class PersistedNode
    {
        ByteSource descriptor;

        ByteSource icon;

        String iconMimeType;
    }

    /**
     * The resources by the node they are persisted in, the application node under {@link NodePath#ROOT}, in the order received.
     */
    private static Map<NodePath, PersistedNode> groupByNode( final Map<String, ByteSource> resources )
    {
        final Map<NodePath, PersistedNode> nodes = new LinkedHashMap<>();
        resources.forEach( ( path, content ) -> {
            final SchemaNodeLayout.Location location = SchemaNodeLayout.locate( path );
            if ( location == null )
            {
                throw new IllegalArgumentException( "Not a persisted application resource: " + path );
            }
            final PersistedNode node = nodes.computeIfAbsent( location.nodePath(), key -> new PersistedNode() );
            if ( location.icon() )
            {
                node.icon = content;
                node.iconMimeType = SchemaResourcePaths.iconMimeType( path );
            }
            else
            {
                node.descriptor = content;
            }
        } );
        return nodes;
    }

    /**
     * A schema node holds its descriptor as text and its icon as a binary named by its format. An icon without a descriptor is
     * not a schema and is dropped.
     */
    private void createSchemaNode( final NodePath appPath, final NodePath relativePath, final PersistedNode node )
    {
        if ( node.descriptor == null )
        {
            return;
        }
        final PropertyTree data = new PropertyTree();
        data.setString( SchemaNodePropertyNames.RESOURCE, readString( node.descriptor ) );

        final CreateNodeParams.Builder params = CreateNodeParams.create()
            .name( relativePath.getName() )
            .parent( new NodePath( appPath, SchemaNodeLayout.CMS_NODE_PATH.getName() ) )
            .inheritPermissions( true )
            .refresh( RefreshMode.ALL );

        if ( node.icon != null )
        {
            final BinaryReference reference = SchemaNodeLayout.iconReference( node.iconMimeType );
            data.setBinaryReference( SchemaNodePropertyNames.ICON, reference );
            params.attachBinary( reference, node.icon );
        }

        this.nodeService.create( params.data( data ).build() );
    }

    /**
     * The persisted schema of the application was changed through the schema API: one more revision since the install, the
     * modification time of the application moves to now, and the version of the application node moves. The schema lives in nodes
     * below the application node, which a write of does not move it, and the version is what every node of the cluster checks its
     * cached schema against on every read (the revision of {@code NodeResourceApplicationUrlResolver}). Called after the write,
     * never before: a node seeing the new version reads the new schema. Must run in the context of the application repository.
     */
    static void markSchemaChanged( final NodeService nodeService, final ApplicationKey applicationKey )
    {
        writeSchemaRevision( nodeService, applicationKey, data -> {
            data.setLong( ApplicationPropertyNames.SCHEMA_REVISION, nextRevision( data.getLong( ApplicationPropertyNames.SCHEMA_REVISION ) ) );
            data.setInstant( ApplicationPropertyNames.MODIFIED_TIME, Millis.now() );
        } );
    }

    // one more change since the install or creation; a node without a revision counts from zero
    private static long nextRevision( final Long revision )
    {
        return revision == null ? 1 : revision + 1;
    }

    /**
     * The persisted schema of the application is the one its bundle ships, written on install: no revision since. The version of
     * the application node moves as {@link #markSchemaChanged} moves it, after the schema is written: the old revision was removed
     * with the old schema up front, so the node does not hold a revision at this point and zero is new to it. A node edited to
     * what it already holds would keep its version.
     */
    private void markSchemaPersisted( final ApplicationKey applicationKey )
    {
        writeSchemaRevision( this.nodeService, applicationKey, data -> data.setLong( ApplicationPropertyNames.SCHEMA_REVISION, 0L ) );
    }

    private static void writeSchemaRevision( final NodeService nodeService, final ApplicationKey applicationKey,
                                             final Consumer<PropertyTree> edit )
    {
        final NodePath appPath = applicationNodePath( applicationKey );
        if ( !nodeService.nodeExists( appPath ) )
        {
            return;
        }
        nodeService.update( UpdateNodeParams.create().path( appPath ).editor( toBeEdited -> edit.accept( toBeEdited.data ) ).build() );
    }

    @Override
    public boolean hasApplicationDescriptor( final ApplicationKey applicationKey )
    {
        final Node node = ApplicationHelper.runAsAdmin( () -> this.nodeService.getByPath( applicationNodePath( applicationKey ) ) );
        return node != null && node.data().getString( SchemaNodePropertyNames.DESCRIPTOR ) != null;
    }

    @Override
    public boolean hasCmsDescriptor( final ApplicationKey applicationKey )
    {
        return ApplicationHelper.runAsAdmin( () -> this.nodeService.nodeExists( cmsDescriptorNodePath( applicationKey ) ) );
    }

    @Override
    public Node upsertApplicationDescriptor( final ApplicationKey applicationKey, final String descriptor, final IconUpdate iconUpdate )
    {
        return ApplicationHelper.runAsAdmin( () -> {
            final NodePath appPath = applicationNodePath( applicationKey );
            if ( !this.nodeService.nodeExists( appPath ) )
            {
                throw new NodeNotFoundException( String.format( "Application node [%s] not found", appPath ) );
            }
            final Node node = writeApplicationDescriptor( appPath, descriptor, iconUpdate, true );
            this.nodeService.refresh( RefreshMode.ALL );
            return node;
        } );
    }

    /**
     * The descriptor is a property of the application node, the icon a binary of it named by its format ({@code enonic.svg} or
     * {@code enonic.png}), whatever the bundle shipped it as. A binary attached under the previous name (svg replaced by png) is no
     * longer referenced and dropped by the update.
     *
     * @param change whether a descriptor written over one the node holds is a change of the application, counted in its schema
     *               revision and moving its modification time in the same write; the first descriptor of a node never is, it is
     *               part of its creation
     */
    private Node writeApplicationDescriptor( final NodePath appPath, final String descriptor, final IconUpdate iconUpdate,
                                             final boolean change )
    {
        final BinaryReference iconReference = iconUpdate instanceof IconUpdate.Replace replace ? appIconReference( replace ) : null;

        final UpdateNodeParams.Builder params = UpdateNodeParams.create().path( appPath ).editor( toBeEdited -> {
            if ( change && toBeEdited.data.getString( SchemaNodePropertyNames.DESCRIPTOR ) != null )
            {
                toBeEdited.data.setLong( ApplicationPropertyNames.SCHEMA_REVISION,
                                         nextRevision( toBeEdited.data.getLong( ApplicationPropertyNames.SCHEMA_REVISION ) ) );
                toBeEdited.data.setInstant( ApplicationPropertyNames.MODIFIED_TIME, Millis.now() );
            }
            toBeEdited.data.setString( SchemaNodePropertyNames.DESCRIPTOR, descriptor );
            switch ( iconUpdate )
            {
                case IconUpdate.Keep _ ->
                {
                }
                case IconUpdate.Remove _ -> toBeEdited.data.removeProperties( SchemaNodePropertyNames.ICON );
                case IconUpdate.Replace _ -> toBeEdited.data.setBinaryReference( SchemaNodePropertyNames.ICON, iconReference );
            }
        } ).refresh( RefreshMode.ALL );

        if ( iconUpdate instanceof IconUpdate.Replace replace )
        {
            params.attachBinary( iconReference, replace.data() );
        }
        return this.nodeService.update( params.build() );
    }

    private static BinaryReference appIconReference( final IconUpdate.Replace replace )
    {
        final BinaryReference reference = SchemaResourcePaths.appIconBinaryReference( replace.mimeType() );
        if ( reference == null )
        {
            throw new IllegalArgumentException( "unsupported icon mime type: " + replace.mimeType() );
        }
        return reference;
    }

    /**
     * Removes the persisted schema for one to be persisted anew: the {@code cms} subtree, and the descriptor, icon and schema
     * revision from the application node, whichever of them exist.
     */
    private void deletePersistedSchema( final NodePath appPath )
    {
        final NodePath cmsPath = new NodePath( appPath, SchemaNodeLayout.CMS_NODE_PATH.getName() );
        if ( this.nodeService.nodeExists( cmsPath ) )
        {
            this.nodeService.delete( DeleteNodeParams.create().nodePath( cmsPath ).refresh( RefreshMode.ALL ).build() );
        }

        final Node appNode = this.nodeService.getByPath( appPath );
        if ( appNode != null && ( appNode.data().getString( SchemaNodePropertyNames.DESCRIPTOR ) != null ||
            appNode.data().getBinaryReference( SchemaNodePropertyNames.ICON ) != null ||
            appNode.data().getLong( ApplicationPropertyNames.SCHEMA_REVISION ) != null ) )
        {
            this.nodeService.update( UpdateNodeParams.create().path( appPath ).editor( toBeEdited -> {
                toBeEdited.data.removeProperties( SchemaNodePropertyNames.DESCRIPTOR );
                toBeEdited.data.removeProperties( SchemaNodePropertyNames.ICON );
                toBeEdited.data.removeProperties( ApplicationPropertyNames.SCHEMA_REVISION );
            } ).refresh( RefreshMode.ALL ).build() );
        }
    }

    private static String readString( final ByteSource content )
    {
        try
        {
            return content.asCharSource( StandardCharsets.UTF_8 ).read();
        }
        catch ( IOException e )
        {
            throw new UncheckedIOException( e );
        }
    }

    @Override
    public ByteSource getApplicationSource( final NodeId nodeId )
    {
        return this.nodeService.getBinary( nodeId, BinaryReference.from( ApplicationNodeTransformer.APPLICATION_BINARY_REF ) );
    }

    @Override
    public Node getApplicationNode( final ApplicationKey applicationKey )
    {
        return doGetNodeByName( applicationKey.getName() );
    }

    @Override
    public Nodes getApplications()
    {
        final NodeIds applicationIds = ApplicationHelper.runAsAdmin(
            () -> this.nodeService.list( ListNodesParams.create().parentPath( APPLICATIONS_ROOT ).build() )
                .filter( entry -> APPLICATIONS_ROOT.equals( entry.nodePath().getParentPath() ) )
                .map( NodeListEntry::nodeId )
                .collect( NodeIds.collector() ) );

        return this.nodeService.getByIds( applicationIds );
    }

    @Override
    public Node updateStartedState( final ApplicationKey appKey, final boolean started )
    {
        final Node applicationNode = doGetNodeByName( appKey.getName() );

        if ( applicationNode == null )
        {
            throw new NodeNotFoundException( "Didnt find application node in repo" );
        }

        return this.nodeService.update( UpdateNodeParams.create()
                                                         .id( applicationNode.id() )
                                                         .editor(
                                                             toBeEdited -> toBeEdited.data.setBoolean( ApplicationPropertyNames.STARTED,
                                                                                                       started ) )
                                                          .refresh( RefreshMode.ALL )
                                                         .build() );
    }

    @Override
    public boolean isMigrated()
    {
        final Node root = ApplicationHelper.runAsAdmin( () -> this.nodeService.getById( NodeId.ROOT ) );
        return Boolean.TRUE.equals( root.data().getBoolean( MIGRATED ) );
    }

    @Override
    public void markMigrated( final boolean migrated )
    {
        final UpdateNodeParams params = UpdateNodeParams.create()
            .id( NodeId.ROOT )
            .editor( toBeEdited -> toBeEdited.data.setBoolean( MIGRATED, migrated ) )
            .refresh( RefreshMode.ALL )
            .build();
        ApplicationHelper.runAsAdmin( () -> this.nodeService.update( params ) );
    }

    private Node doGetNodeByName( final String applicationName )
    {
        return this.nodeService.getByPath( new NodePath( APPLICATIONS_ROOT, NodeName.from( applicationName ) ) );
    }
}
