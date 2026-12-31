package com.enonic.xp.repo.impl.storage;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.blob.BlobKeys;
import com.enonic.xp.core.internal.Millis;
import com.enonic.xp.node.AttachedBinaries;
import com.enonic.xp.node.AttachedBinary;
import com.enonic.xp.node.Attributes;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeCommitEntry;
import com.enonic.xp.node.NodeCommitId;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeIds;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodePaths;
import com.enonic.xp.node.NodeVersion;
import com.enonic.xp.node.NodeVersionId;
import com.enonic.xp.node.NodeVersionIds;
import com.enonic.xp.node.NodeVersionKey;
import com.enonic.xp.node.Nodes;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntries;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.NodeStoreVersion;
import com.enonic.xp.repo.impl.branch.BranchService;
import com.enonic.xp.repo.impl.branch.storage.NodeFactory;
import com.enonic.xp.repo.impl.commit.CommitService;
import com.enonic.xp.repo.impl.elasticsearch.NodeStoreDocumentFactory;
import com.enonic.xp.repo.impl.elasticsearch.document.IndexDocument;
import com.enonic.xp.repo.impl.node.NodePermissionsResolver;
import com.enonic.xp.repo.impl.node.dao.NodeVersionService;
import com.enonic.xp.repo.impl.version.VersionService;
import com.enonic.xp.security.acl.AccessControlList;
import com.enonic.xp.security.acl.Permission;

@Component
public class NodeStorageServiceImpl
    implements NodeStorageService
{
    private final VersionService versionService;

    private final BranchService branchService;

    private final CommitService commitService;

    private final NodeVersionService nodeVersionService;

    private final IndexDataService indexDataService;

    @Activate
    public NodeStorageServiceImpl( @Reference final VersionService versionService, @Reference final BranchService branchService,
                                   @Reference final CommitService commitService, @Reference final NodeVersionService nodeVersionService,
                                   @Reference final IndexDataService indexDataService )
    {
        this.versionService = versionService;
        this.branchService = branchService;
        this.commitService = commitService;
        this.nodeVersionService = nodeVersionService;
        this.indexDataService = indexDataService;
    }

    @Override
    public NodeVersionData store( final StoreNodeParams params, final InternalContext context )
    {
        final Node node = params.getNode();

        final Instant timestamp = Millis.fromOrElseNow( node.getTimestamp() );
        final NodeVersionId nodeVersionId = params.isNewVersion() ? new NodeVersionId() : node.getNodeVersionId();
        final NodeStoreVersion nodeStoreVersion = NodeStoreVersion.from( node );
        final NodeVersionKey nodeVersionKey = nodeVersionService.store( nodeStoreVersion, context );

        final NodeVersion nodeVersion = NodeVersion.create()
            .nodeId( node.id() )
            .nodeVersionId( nodeVersionId )
            .nodeVersionKey( nodeVersionKey )
            .binaryBlobKeys( getBinaryBlobKeys( node.getAttachedBinaries() ) )
            .nodePath( node.path() )
            .nodeCommitId( params.getNodeCommitId() )
            .attributes( params.getVersionAttributes() )
            .timestamp( timestamp )
            .build();

        final NodeBranchEntry nodeBranchEntry = NodeBranchEntry.fromNodeVersion( nodeVersion );

        this.versionService.store( nodeVersion, context );
        this.branchService.store( nodeBranchEntry, context );
        this.indexDataService.store( NodeStoreDocumentFactory.from( nodeStoreVersion, nodeBranchEntry ), context );

        return new NodeVersionData( Node.create( node ).timestamp( timestamp ).nodeVersionId( nodeVersionId ).build(), nodeVersion );
    }

    @Override
    public void push( final NodeBranchEntry nodeBranchEntry, final InternalContext context )
    {
        final IndexDocument document = createIndexDocument( nodeBranchEntry, context );
        this.branchService.push( nodeBranchEntry, context );
        this.indexDataService.store( document, context );
    }

    @Override
    public void pushAll( final Collection<NodeBranchEntry> nodeBranchEntries, final InternalContext context )
    {
        final Map<NodeBranchEntry, IndexDocument> documents = new LinkedHashMap<>();
        nodeBranchEntries.forEach( entry -> documents.put( entry, createIndexDocument( entry, context ) ) );

        final List<IndexDocument> pushed = new ArrayList<>();
        try
        {
            documents.forEach( ( entry, document ) -> {
                this.branchService.push( entry, context );
                pushed.add( document );
            } );
        }
        finally
        {
            this.indexDataService.storeAll( pushed, context );
        }
    }

    private IndexDocument createIndexDocument( final NodeBranchEntry nodeBranchEntry, final InternalContext context )
    {
        return NodeStoreDocumentFactory.from( this.nodeVersionService.get( nodeBranchEntry.getNodeVersionKey(), context ),
                                              nodeBranchEntry );
    }

    @Override
    public void storeVersion( final StoreNodeVersionParams params, final InternalContext context )
    {
        final NodeVersionKey nodeVersionKey = this.nodeVersionService.store( params.getNodeVersion(), context );

        this.versionService.store( NodeVersion.create()
                                       .nodeId( params.getNodeId() )
                                       .nodeVersionId( params.getNodeVersionId() )
                                       .nodeVersionKey( nodeVersionKey )
                                       .binaryBlobKeys( getBinaryBlobKeys( params.getNodeVersion().attachedBinaries() ) )
                                       .nodePath( params.getNodePath() )
                                       .nodeCommitId( params.getNodeCommitId() )
                                       .timestamp( params.getTimestamp() )
                                       .attributes( params.getAttributes() )
                                       .build(), context );
    }

    @Override
    public void storeCommit( final StoreNodeCommitParams params, final InternalContext context )
    {
        final NodeCommitEntry nodeCommitEntry = NodeCommitEntry.create()
            .nodeCommitId( params.getNodeCommitId() )
            .message( params.getMessage() )
            .committer( params.getCommitter() )
            .timestamp( Millis.fromOrElseNow( params.getTimestamp() ) )
            .build();
        this.commitService.store( nodeCommitEntry, context );
    }

    @Override
    public void delete( final Collection<NodeBranchEntry> entries, final InternalContext context )
    {
        if ( entries.isEmpty() )
        {
            return;
        }

        branchService.delete( entries, context );
        indexDataService.delete( entries.stream().map( NodeBranchEntry::getNodeId ).collect( Collectors.toList() ), context );
    }

    @Override
    public void deleteFromIndex( final NodeId nodeId, final InternalContext internalContext )
    {
        indexDataService.delete( Collections.singleton( nodeId ), internalContext );
    }

    @Override
    public NodeCommitEntry commit( final NodeCommitEntry nodeCommitEntry, final NodeVersionIds versionIds, final InternalContext context )
    {
        final NodeCommitId nodeCommitId = new NodeCommitId();
        final NodeCommitEntry updatedCommitEntry = NodeCommitEntry.create( nodeCommitEntry )
            .timestamp( Millis.fromOrElseNow( nodeCommitEntry.getTimestamp() ) )
            .nodeCommitId( nodeCommitId )
            .build();
        this.commitService.store( updatedCommitEntry, context );

        for ( final NodeVersionId versionId : versionIds )
        {
            final NodeVersion existingVersion = this.versionService.getVersion( versionId, context );

            final NodeVersion updatedVersion = NodeVersion.create()
                .nodeVersionId( existingVersion.getNodeVersionId() )
                .nodeVersionKey( existingVersion.getNodeVersionKey() )
                .binaryBlobKeys( existingVersion.getBinaryBlobKeys() )
                .nodeId( existingVersion.getNodeId() )
                .nodePath( existingVersion.getNodePath() )
                .timestamp( existingVersion.getTimestamp() )
                .attributes( existingVersion.getAttributes() )
                .nodeCommitId( nodeCommitId )
                .build();
            this.versionService.store( updatedVersion, context );
        }
        return updatedCommitEntry;
    }

    @Override
    public Attributes changeAttributes( final NodeVersionId versionId, final Attributes addAttributes, final Set<String> removeAttributes,
                                        final InternalContext context )
    {
        final NodeVersion existingVersion = this.versionService.getVersion( versionId, context );

        final Attributes attributes = existingVersion.getAttributes();
        final Attributes.Builder builder = Attributes.create();
        if ( attributes != null )
        {
            builder.addAll( attributes.entrySet().stream().filter( entry -> !removeAttributes.contains( entry.getKey() ) ).toList() );
        }
        final Attributes newAttrs = builder.addAll( addAttributes.entrySet() ).buildKeepingLast();
        final NodeVersion updatedVersion = NodeVersion.create()
            .nodeVersionId( existingVersion.getNodeVersionId() )
            .nodeVersionKey( existingVersion.getNodeVersionKey() )
            .binaryBlobKeys( existingVersion.getBinaryBlobKeys() )
            .nodeId( existingVersion.getNodeId() )
            .nodePath( existingVersion.getNodePath() )
            .timestamp( existingVersion.getTimestamp() )
            .attributes( newAttrs )
            .nodeCommitId( existingVersion.getNodeCommitId() )
            .build();
        this.versionService.store( updatedVersion, context );
        return newAttrs;
    }

    @Override
    public Node get( final NodeId nodeId, final InternalContext context )
    {
        final NodeBranchEntry nodeBranchEntry = this.branchService.get( nodeId, context );

        if ( nodeBranchEntry == null )
        {
            return null;
        }

        final NodeStoreVersion nodeVersion = nodeVersionService.get( nodeBranchEntry.getNodeVersionKey(), context );

        return canRead( nodeVersion.permissions(), context ) ? NodeFactory.create( nodeVersion, nodeBranchEntry ) : null;
    }

    @Override
    public NodeVersionData getNodeVersionData( final NodeId nodeId, final InternalContext context )
    {
        final NodeBranchEntry nodeBranchEntry = this.branchService.get( nodeId, context );

        if ( nodeBranchEntry == null )
        {
            return null;
        }

        final NodeStoreVersion nodeStoreVersion = nodeVersionService.get( nodeBranchEntry.getNodeVersionKey(), context );

        if ( !canRead( nodeStoreVersion.permissions(), context ) )
        {
            return null;
        }

        final NodeVersion nodeVersion = this.versionService.getVersion( nodeBranchEntry.getVersionId(), context );
        final Node node = NodeFactory.create( nodeStoreVersion, nodeBranchEntry );
        return new NodeVersionData( node, nodeVersion );
    }

    @Override
    public Node get( final NodePath nodePath, final InternalContext context )
    {
        final NodeBranchEntry nodeBranchEntry = this.branchService.get( nodePath, context );

        if ( nodeBranchEntry == null )
        {
            return null;
        }

        final NodeStoreVersion nodeVersion = nodeVersionService.get( nodeBranchEntry.getNodeVersionKey(), context );

        return canRead( nodeVersion.permissions(), context ) ? NodeFactory.create( nodeVersion, nodeBranchEntry ) : null;
    }

    @Override
    public Nodes get( final NodeIds nodeIds, final InternalContext context )
    {
        if ( nodeIds.isEmpty() )
        {
            return Nodes.empty();
        }
        final Stream<NodeBranchEntry> stream = this.branchService.get( nodeIds, context ).stream();
        return doReturnNodes( stream, context );
    }

    @Override
    public Nodes get( final NodePaths nodePaths, final InternalContext context )
    {
        final Stream<NodeBranchEntry> stream =
            nodePaths.stream().map( nodePath -> this.branchService.get( nodePath, context ) ).filter( Objects::nonNull );
        return doReturnNodes( stream, context );
    }

    @Override
    public Node get( final NodeVersionId nodeVersionId, final InternalContext context )
    {
        final NodeVersion nodeVersion = versionService.getVersion( nodeVersionId, context );

        if ( nodeVersion == null )
        {
            return null;
        }

        final NodeStoreVersion nodeStoreVersion = nodeVersionService.get( nodeVersion.getNodeVersionKey(), context );

        if ( nodeStoreVersion == null || !canRead( nodeStoreVersion.permissions(), context ) )
        {
            return null;
        }

        return NodeFactory.create( nodeStoreVersion, nodeVersion );
    }

    @Override
    public NodeStoreVersion getNodeVersion( final NodeVersionKey nodeVersionKey, final InternalContext context )
    {
        return this.nodeVersionService.get( nodeVersionKey, context );
    }

    @Override
    public AccessControlList getNodePermissions( final NodeVersionKey nodeVersionKey, final InternalContext context )
    {
        return this.nodeVersionService.getPermissions( nodeVersionKey, context );
    }

    @Override
    public NodeBranchEntry getNodeBranchEntry( final NodeId nodeId, final InternalContext context )
    {
        return this.branchService.get( nodeId, context );
    }

    @Override
    public boolean exists( final NodeId nodeId, final InternalContext context )
    {
        return this.branchService.exists( nodeId, context );
    }

    @Override
    public BooleanSupplier existsAsync( final NodeId nodeId, final InternalContext context )
    {
        return this.branchService.existsAsync( nodeId, context );
    }

    @Override
    public NodeBranchEntries getNodeBranchEntries( final NodeIds nodeIds, final InternalContext context )
    {
        return this.branchService.get( nodeIds, context );
    }

    @Override
    public NodeVersion getVersion( final NodeVersionId nodeVersionId, final InternalContext context )
    {
        return this.versionService.getVersion( nodeVersionId, context );
    }

    @Override
    public NodeCommitEntry getCommit( final NodeCommitId nodeCommitId, final InternalContext context )
    {
        return this.commitService.get( nodeCommitId, context );
    }

    @Override
    public NodeBranchEntry getNodeBranchEntry( final NodePath nodePath, final InternalContext context )
    {
        return this.branchService.get( nodePath, context );
    }

    @Override
    public NodeBranchEntries getNodeBranchEntriesByPaths( final NodePaths nodePaths, final InternalContext context )
    {
        return this.branchService.getByPaths( nodePaths, context );
    }

    @Override
    public void invalidate()
    {
        this.branchService.evictAllPaths();
    }

    @Override
    public void invalidatePath( NodePath nodePath, InternalContext context )
    {
        this.branchService.evictPath( nodePath, context );
    }

    private BlobKeys getBinaryBlobKeys( final AttachedBinaries attachedBinaries )
    {
        return attachedBinaries != null ? attachedBinaries.stream()
                                          .map( AttachedBinary::getBlobKey )
                                          .map( BlobKey::from )
                                          .collect( BlobKeys.collector() ) : BlobKeys.empty();
    }

    private Nodes doReturnNodes( final Stream<NodeBranchEntry> nodeBranchEntries, final InternalContext context )
    {
        return nodeBranchEntries.map(
                nodeBranchEntry -> Map.entry( nodeBranchEntry, nodeVersionService.get( nodeBranchEntry.getNodeVersionKey(), context ) ) )
            .filter( entry -> canRead( entry.getValue().permissions(), context ) )
            .map( entry -> NodeFactory.create( entry.getValue(), entry.getKey() ) )
            .collect( Nodes.collector() );
    }

    private boolean canRead( final AccessControlList permissions, final InternalContext context )
    {
        return NodePermissionsResolver.hasPermission( context.getPrincipalKeys(), Permission.READ, permissions );
    }
}
