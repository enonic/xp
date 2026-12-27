package com.enonic.xp.repo.impl.node;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.elasticsearch.index.IndexNotFoundException;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.core.internal.Millis;
import com.enonic.xp.core.internal.orderkey.OrderKeyCodec;
import com.enonic.xp.data.Property;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.data.ValueTypes;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.node.AttachedBinaries;
import com.enonic.xp.node.AttachedBinary;
import com.enonic.xp.node.Attributes;
import com.enonic.xp.node.BinaryAttachment;
import com.enonic.xp.node.CreateNodeParams;
import com.enonic.xp.node.InsertManualStrategy;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeBinaryReferenceException;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeIdExistsException;
import com.enonic.xp.node.NodeNotFoundException;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeType;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.binary.BinaryService;
import com.enonic.xp.repo.impl.storage.StoreNodeParams;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.repository.RepositoryNotFoundException;
import com.enonic.xp.security.acl.AccessControlList;
import com.enonic.xp.security.acl.Permission;

import static java.util.Objects.requireNonNull;

public final class CreateNodeCommand
    extends AbstractNodeCommand
{
    private final CreateNodeParams params;

    private final BinaryService binaryService;

    private final boolean skipVerification;

    private final Node knownParentNode;

    private final @Nullable String presetOrderKey;

    private final boolean hasPresetOrderKey;

    private CreateNodeCommand( final Builder builder )
    {
        super( builder );
        this.params = builder.params;
        this.binaryService = builder.binaryService;
        this.skipVerification = builder.skipVerification;
        this.knownParentNode = builder.knownParentNode;
        this.presetOrderKey = builder.presetOrderKey;
        this.hasPresetOrderKey = builder.hasPresetOrderKey;
    }

    public static Builder create()
    {
        return new Builder();
    }

    static Builder create( final AbstractNodeCommand source )
    {
        return new Builder( source );
    }

    public Node execute()
    {
        final Node parentNode = verifyAndResolveParent();

        NodePermissionsResolver.requireContextUserPermissionOrAdmin( Permission.CREATE, parentNode );

        final AccessControlList permissions = getAccessControlEntries( parentNode );
        final NodeId nodeId = params.getNodeId() != null ? params.getNodeId() : new NodeId();
        final Optional<String> manualKey = hasPresetOrderKey
            ? Optional.empty()
            : NodeOrderKeys.resolveManualKey( this, parentNode, nodeId, params.getInsertManualStrategy(), params.getInsertBefore(),
                                              params.getInsertAfter() );

        final Long manualOrderValue = resolvePotentialManualOrderValue( parentNode );

        final AttachedBinaries attachedBinaries = storeAndAttachBinaries();

        final Instant timestamp = Millis.now();
        final String orderKey = resolveOrderKey( parentNode, nodeId, timestamp, manualKey );

        final Node.Builder nodeBuilder = Node.create()
            .id( nodeId )
            .parentPath( params.getParent() )
            .name( params.getName() )
            .data( params.getData() )
            .indexConfigDocument( params.getIndexConfigDocument() )
            .childOrder( params.getChildOrder() != null ? params.getChildOrder() : ChildOrder.defaultOrder() )
            .manualOrderValue( manualOrderValue )
            .orderKey( orderKey )
            .permissions( permissions )
            .nodeType( params.getNodeType() != null ? params.getNodeType() : NodeType.DEFAULT_NODE_COLLECTION )
            .attachedBinaries( attachedBinaries )
            .timestamp( timestamp );

        final Node builtNode = nodeBuilder.build();
        final Attributes resolvedAttributes =
            resolveVersionAttributes( params.getVersionAttributesResolver(), null, builtNode, ContextAccessor.current().getBranch(), null );
        final Node newNode = this.nodeStorageService.store( StoreNodeParams.newVersion( builtNode, resolvedAttributes ),
                                                            InternalContext.from( ContextAccessor.current() ) ).node();

        refresh( params.getRefresh() );
        return newNode;
    }

    private @Nullable String resolveOrderKey( final Node parentNode, final NodeId nodeId, final Instant timestamp,
                                              final Optional<String> manualKey )
    {
        if ( hasPresetOrderKey )
        {
            return presetOrderKey == null ? null : OrderKeyCodec.requireValidKey( presetOrderKey );
        }
        return manualKey.orElseGet( () -> NodeOrderKeys.allocate( this, parentNode, nodeId, timestamp, params.getInsertManualStrategy() ) );
    }

    private AttachedBinaries storeAndAttachBinaries()
    {
        final PropertyTree data = params.getData();

        final AttachedBinaries.Builder builder = AttachedBinaries.create();

        final List<Property> binaryReferences = data.getProperties( ValueTypes.BINARY_REFERENCE );

        final RepositoryId repositoryId = ContextAccessor.current().getRepositoryId();
        for ( final Property binaryRef : binaryReferences )
        {
            final BinaryAttachment binaryAttachment = this.params.getBinaryAttachments().get( binaryRef.getBinaryReference() );

            if ( binaryAttachment == null )
            {
                throw new NodeBinaryReferenceException( "No binary with reference " + binaryRef + " attached in createNodeParams" );
            }

            final AttachedBinary attachedBinary = this.binaryService.store( repositoryId, binaryAttachment );
            builder.add( attachedBinary );
        }

        return builder.build();
    }

    private AccessControlList getAccessControlEntries( final Node parentNode )
    {
        if ( params.isInheritPermissions() )
        {
            return parentNode.getPermissions();
        }

        return params.getPermissions().isEmpty() ? NodeDefaultAclFactory.create( getCurrentPrincipalKey() ) : params.getPermissions();
    }

    private Node verifyAndResolveParent()
    {
        try
        {
            if ( !skipVerification )
            {
                NodeHelper.runAsAdmin( this::verifyNotExistsAlready );
            }
            return knownParentNode != null ? knownParentNode : NodeHelper.runAsAdmin( this::getParentNode );
        }
        catch ( IndexNotFoundException e )
        {
            throw new RepositoryNotFoundException( ContextAccessor.current().getRepositoryId() );
        }
    }

    private Node getParentNode()
    {
        final Node parentNode = doGetByPath( params.getParent() );

        if ( parentNode == null )
        {
            final Context context = ContextAccessor.current();
            NodeHelper.verifyBranchExists( this.nodeStorageService, context.getRepositoryId(), context.getBranch() );

            throw new NodeNotFoundException(
                "Cannot create node with name " + params.getName() + ", parent '" + params.getParent() + "' not found" );
        }
        return parentNode;
    }

    private Long resolvePotentialManualOrderValue( final Node parentNode )
    {
        final ChildOrder childOrder = parentNode.getChildOrder();
        if ( childOrder == null || !childOrder.isManualOrder() )
        {
            return null;
        }

        final InsertManualStrategy strategy = params.getInsertManualStrategy();
        if ( strategy == InsertManualStrategy.AUTO )
        {
            throw new IllegalArgumentException( "AUTO requires order-key sorting in a manually ordered folder" );
        }
        if ( parentNode.isRoot() )
        {
            return null;
        }
        if ( strategy == InsertManualStrategy.MANUAL )
        {
            return params.getManualOrderValue();
        }
        return ResolveInsertOrderValueCommand.create( this )
            .parentPath( parentNode.path() )
            .build()
            .insert( strategy == InsertManualStrategy.LAST );
    }


    private void verifyNotExistsAlready()
    {
        if ( this.params.getNodeId() != null )
        {
            final Node existingNode = doGetById( this.params.getNodeId() );

            if ( existingNode != null )
            {
                throw new NodeIdExistsException( existingNode.id(), existingNode.path(), ContextAccessor.current().getRepositoryId(),
                                                 ContextAccessor.current().getBranch() );
            }
        }

        NodePath nodePath = new NodePath( params.getParent(), params.getName() );

        CheckNodeExistsCommand.create( this ).nodePath( nodePath ).throwIfExists().build().execute();
    }

    public static class Builder
        extends AbstractNodeCommand.Builder<Builder>
    {
        private CreateNodeParams params;

        private BinaryService binaryService;

        private boolean skipVerification;

        private Node knownParentNode;

        private @Nullable String presetOrderKey;

        private boolean hasPresetOrderKey;

        private Builder()
        {
            super();
        }

        private Builder( final AbstractNodeCommand source )
        {
            super( source );
        }

        public Builder params( final CreateNodeParams params )
        {
            this.params = params;
            return this;
        }

        public Builder binaryService( final BinaryService binaryService )
        {
            this.binaryService = binaryService;
            return this;
        }

        public Builder skipVerification( boolean skipVerification )
        {
            this.skipVerification = skipVerification;
            return this;
        }

        /**
         * Parent node already known by the caller, so that it does not have to be looked up again.
         */
        public Builder knownParentNode( final Node knownParentNode )
        {
            this.knownParentNode = knownParentNode;
            return this;
        }

        Builder presetOrderKey( final @Nullable String presetOrderKey )
        {
            this.presetOrderKey = presetOrderKey;
            this.hasPresetOrderKey = true;
            return this;
        }

        @Override
        void validate()
        {
            super.validate();
            requireNonNull( params, "params cannot be null" );
            if ( knownParentNode != null && !knownParentNode.path().equals( params.getParent() ) )
            {
                throw new IllegalArgumentException(
                    "knownParentNode [" + knownParentNode.path() + "] is not the parent [" + params.getParent() + "] to create node in" );
            }
        }

        public CreateNodeCommand build()
        {
            this.validate();
            return new CreateNodeCommand( this );
        }
    }
}


