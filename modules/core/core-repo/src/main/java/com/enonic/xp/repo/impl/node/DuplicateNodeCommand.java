package com.enonic.xp.repo.impl.node;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.base.Suppliers;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.core.internal.Millis;
import com.enonic.xp.core.internal.orderkey.OrderKeyCodec;
import com.enonic.xp.data.Property;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.data.ValueTypes;
import com.enonic.xp.node.AttachedBinary;
import com.enonic.xp.node.CreateNodeParams;
import com.enonic.xp.node.DuplicateNodeListener;
import com.enonic.xp.node.DuplicateNodeParams;
import com.enonic.xp.node.DuplicateNodeResult;
import com.enonic.xp.node.InsertManualStrategy;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeAlreadyExistAtPathException;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeNotFoundException;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.OperationNotPermittedException;
import com.enonic.xp.node.PatchNodeParams;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntries;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.binary.BinaryService;
import com.enonic.xp.repo.impl.branch.storage.NodeFactory;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.acl.AccessControlList;
import com.enonic.xp.security.acl.Permission;
import com.enonic.xp.util.Reference;

import static java.util.Objects.requireNonNull;
import static java.util.Objects.requireNonNullElse;
import static java.util.stream.Collectors.groupingBy;

public final class DuplicateNodeCommand
    extends AbstractNodeCommand
{
    private static final Logger LOG = LoggerFactory.getLogger( DuplicateNodeCommand.class );

    private static final Comparator<Node> KEYLESS_ORDER =
        Comparator.comparing( Node::getTimestamp, Comparator.reverseOrder() ).thenComparing( node -> node.id().toString() );

    private final DuplicateNodeParams params;

    private final BinaryService binaryService;

    private final DuplicateNodeResult.Builder result;

    private final DuplicateNodeListener listener;

    private DuplicateNodeCommand( final Builder builder )
    {
        super( builder );
        this.params = builder.params;
        this.binaryService = builder.binaryService;
        this.result = DuplicateNodeResult.create();
        this.listener = requireNonNullElse( params.getDuplicateListener(), NoopDuplicateNodeListener.INSTANCE );
    }

    public static Builder create()
    {
        return new Builder();
    }

    public DuplicateNodeResult execute()
    {
        final Node existingNode = getExistingNode();

        listener.resolved( 1 );

        final Node duplicatedNode = doDuplicateNode( existingNode );

        result.node( duplicatedNode );
        listener.nodesDuplicated( 1 );

        final NodeReferenceUpdatesHolder.Builder builder =
            NodeReferenceUpdatesHolder.create().add( existingNode.id(), duplicatedNode.id() );

        final List<Node> createdChildren = new ArrayList<>();

        if ( params.getIncludeChildren() )
        {
            storeChildNodes( existingNode, duplicatedNode, builder, createdChildren );
        }

        final NodeReferenceUpdatesHolder nodesToBeUpdated = builder.build();

        updateNodeReferences( duplicatedNode, nodesToBeUpdated );
        for ( final Node createdChild : createdChildren )
        {
            updateNodeReferences( createdChild, nodesToBeUpdated );
        }

        refresh( params.getRefresh() );
        return result.build();
    }

    private Node getExistingNode()
    {
        final Node existingNode = doGetById( params.getNodeId() );

        if ( existingNode == null )
        {
            throw new NodeNotFoundException( "Cannot duplicate node with id [" + params.getNodeId() + "]" );
        }
        if ( existingNode.isRoot() )
        {
            throw new OperationNotPermittedException( "Not allowed to duplicate root-node" );
        }

        return existingNode;
    }

    private Node doDuplicateNode( final Node existingNode )
    {
        final CreateNodeParams.Builder paramsBuilder = CreateNodeParams.from( existingNode );
        attachBinaries( existingNode, paramsBuilder );

        if ( params.getName() != null )
        {
            paramsBuilder.name( params.getName() );
        }
        if ( params.getParent() != null )
        {
            paramsBuilder.parent( params.getParent() );
        }

        paramsBuilder.versionAttributesResolver( params.getVersionAttributesResolver() );

        if ( params.getName() != null || params.getParent() != null )
        {
            final CreateNodeParams processedParams = executeProcessors( paramsBuilder.build() );

            return CreateNodeCommand.create( this ).params( processedParams ).binaryService( binaryService ).build().execute();
        }

        return doDuplicateNode( existingNode, paramsBuilder );
    }

    private Node doDuplicateNode( final Node existingNode, final CreateNodeParams.Builder paramsBuilder )
    {
        Node duplicatedNode = null;
        String newNodeName = existingNode.name().toString();
        do
        {
            try
            {
                newNodeName = DuplicateValueResolver.name( newNodeName );
                final CreateNodeParams processedParams = executeProcessors( paramsBuilder.name( newNodeName ).build() );

                duplicatedNode =
                    CreateNodeCommand.create( this ).params( processedParams ).binaryService( binaryService ).build().execute();
            }
            catch ( NodeAlreadyExistAtPathException e )
            {
                // try again with other name
                LOG.debug( "[{}] node with [{}] parent already exist.", newNodeName, existingNode.parentPath(), e );
            }
        }
        while ( duplicatedNode == null );

        return duplicatedNode;
    }

    private CreateNodeParams executeProcessors( final CreateNodeParams originalParams )
    {
        CreateNodeParams updatedParams = originalParams;

        if ( params.getDataProcessor() != null )
        {
            updatedParams = CreateNodeParams.create( originalParams )
                .data( params.getDataProcessor().process( originalParams.getData(), null ) )
                .build();
        }

        return updatedParams;
    }

    private void storeChildNodes( final Node originalParent, final Node newParent, final NodeReferenceUpdatesHolder.Builder builder,
                                  final List<Node> createdChildren )
    {
        final InternalContext internalContext = InternalContext.from( ContextAccessor.current() );

        final NodeBranchEntries entries =
            FindNodeBranchEntriesByParentCommand.create( this ).parentPath( originalParent.path() ).build().execute();

        final List<NodeBranchEntry> toDuplicate = filterToDuplicate( entries, internalContext );

        listener.resolved( toDuplicate.size() + 1 );

        final Map<NodePath, DuplicatedParent> duplicatedParents = new HashMap<>();
        duplicatedParents.put( originalParent.path(), new DuplicatedParent( originalParent, newParent ) );
        final Supplier<Map<NodePath, List<NodeBranchEntry>>> childrenByParent = Suppliers.memoize(
            () -> toDuplicate.stream().collect( groupingBy( entry -> entry.getNodePath().getParentPath() ) ) );
        final Map<NodeId, SeededPosition> seededPositions = new HashMap<>();

        for ( final NodeBranchEntry entry : toDuplicate )
        {
            final NodePath parentPath = entry.getNodePath().getParentPath();
            final DuplicatedParent parent = requireNonNull( duplicatedParents.get( parentPath ),
                                                            () -> "Parent of [" + entry.getNodePath() + "] was not duplicated yet" );

            final Node node = loadOriginalNode( entry, internalContext );
            final CreateNodeParams.Builder paramsBuilder = CreateNodeParams.from( node ).parent( parent.copy().path() );

            decideInsertStrategy( parent.original(), node, paramsBuilder );
            String orderKey = node.getOrderKey();
            if ( orderKey == null && parent.original().getChildOrder().isOrderKeyOrder() )
            {
                if ( !seededPositions.containsKey( node.id() ) )
                {
                    seedKeylessPositions( childrenByParent.get().get( parentPath ), internalContext, seededPositions );
                }
                final SeededPosition position = seededPositions.remove( node.id() );
                paramsBuilder.setNodeId( position.copyId() );
                orderKey = position.key();
            }

            attachBinaries( node, paramsBuilder );

            paramsBuilder.versionAttributesResolver( params.getVersionAttributesResolver() );

            final CreateNodeParams originalParams = paramsBuilder.build();

            final CreateNodeParams processedParams = executeProcessors( originalParams );

            final Node newChildNode = CreateNodeCommand.create( this )
                .params( processedParams )
                .binaryService( this.binaryService )
                .knownParentNode( parent.copy() )
                .skipVerification( true )
                .presetOrderKey( orderKey )
                .preserveKeylessOrder( true )
                .build()
                .execute();

            builder.add( node.id(), newChildNode.id() );

            result.addChild( newChildNode );
            createdChildren.add( newChildNode );
            listener.nodesDuplicated( 1 );

            duplicatedParents.put( node.path(), new DuplicatedParent( node, newChildNode ) );
        }
    }

    private void seedKeylessPositions( final List<NodeBranchEntry> childEntries, final InternalContext internalContext,
                                       final Map<NodeId, SeededPosition> seededPositions )
    {
        final List<Node> children = childEntries.stream().map( entry -> loadOriginalNode( entry, internalContext ) ).toList();
        String previousKey = children.stream().map( Node::getOrderKey ).filter( Objects::nonNull ).max( String::compareTo ).orElse( null );
        final List<Node> keylessChildren = children.stream().filter( child -> child.getOrderKey() == null ).sorted( KEYLESS_ORDER ).toList();
        final OrderKeyCodec codec = new OrderKeyCodec();
        for ( final Node child : keylessChildren )
        {
            final NodeId copyId = new NodeId();
            final String copyKey = previousKey == null
                ? codec.initial( Millis.now(), copyId.toString() )
                : codec.after( previousKey, copyId.toString() );
            seededPositions.put( child.id(), new SeededPosition( copyId, copyKey ) );
            previousKey = copyKey;
        }
    }

    private Node loadOriginalNode( final NodeBranchEntry entry, final InternalContext internalContext )
    {
        return NodeFactory.create( this.nodeStorageService.getNodeVersion( entry.getNodeVersionKey(), internalContext ), entry );
    }

    @NullMarked
    private record SeededPosition(NodeId copyId, String key)
    {
    }

    private record DuplicatedParent(Node original, Node copy)
    {
    }

    private List<NodeBranchEntry> filterToDuplicate( final NodeBranchEntries entries, final InternalContext context )
    {
        if ( context.getPrincipalKeys().contains( RoleKeys.ADMIN ) )
        {
            return entries.stream().toList();
        }

        final List<NodeBranchEntry> toDuplicate = new ArrayList<>( entries.getSize() );
        String prohibitedRoot = null;
        for ( final NodeBranchEntry entry : entries )
        {
            final String path = entry.getNodePath().toString();
            if ( prohibitedRoot != null && path.startsWith( prohibitedRoot ) )
            {
                continue;
            }

            final AccessControlList permissions = this.nodeStorageService.getNodePermissions( entry.getNodeVersionKey(), context );
            if ( NodePermissionsResolver.hasPermission( context.getPrincipalKeys(), Permission.READ, permissions ) )
            {
                toDuplicate.add( entry );
            }
            else
            {
                prohibitedRoot = path + "/";
            }
        }
        return toDuplicate;
    }

    private void decideInsertStrategy( final Node originalParent, final Node node, final CreateNodeParams.Builder paramsBuilder )
    {
        if ( originalParent.getChildOrder().isManualOrder() )
        {
            paramsBuilder.manualOrderValue( node.getManualOrderValue() ).insertManualStrategy( InsertManualStrategy.MANUAL );
        }
    }

    private void attachBinaries( final Node node, final CreateNodeParams.Builder paramsBuilder )
    {
        final RepositoryId repositoryId = ContextAccessor.current().getRepositoryId();
        for ( final AttachedBinary attachedBinary : node.getAttachedBinaries() )
        {
            paramsBuilder.attachBinary( attachedBinary.getBinaryReference(), this.binaryService.get( repositoryId, attachedBinary ) );
        }
    }

    private void updateNodeReferences( final Node node, final NodeReferenceUpdatesHolder nodeReferenceUpdatesHolder )
    {
        final PropertyTree data = node.data();

        boolean changes = false;

        for ( final Property property : node.data().getProperties( ValueTypes.REFERENCE ) )
        {
            final Reference reference = property.getReference();
            if ( reference != null && nodeReferenceUpdatesHolder.mustUpdate( reference, node.id() ) )
            {
                changes = true;
                data.setReference( property.getPath(), nodeReferenceUpdatesHolder.getNewReference( reference ) );
            }
        }

        if ( changes )
        {
            PatchNodeCommand.create()
                .params( PatchNodeParams.create().id( node.id() ).editor( toBeEdited -> toBeEdited.data = data ).build() )
                .binaryService( this.binaryService )
                .indexServiceInternal( this.indexServiceInternal )
                .storageService( this.nodeStorageService )
                .searchService( this.nodeSearchService )
                .build()
                .execute();
        }

        listener.nodesReferencesUpdated( 1 );
    }

    public static class Builder
        extends AbstractNodeCommand.Builder<Builder>
    {
        private BinaryService binaryService;

        private DuplicateNodeParams params;

        Builder()
        {
            super();
        }

        public Builder params( final DuplicateNodeParams params )
        {
            this.params = params;
            return this;
        }

        public Builder binaryService( final BinaryService binaryService )
        {
            this.binaryService = binaryService;
            return this;
        }

        public DuplicateNodeCommand build()
        {
            validate();
            return new DuplicateNodeCommand( this );
        }

        @Override
        void validate()
        {
            super.validate();
            requireNonNull( this.binaryService );
            requireNonNull( params, "params cannot be null" );
        }
    }

    private enum NoopDuplicateNodeListener
        implements DuplicateNodeListener
    {
        INSTANCE;

        @Override
        public void nodesDuplicated( final int count )
        {
        }

        @Override
        public void nodesReferencesUpdated( final int count )
        {
        }
    }
}
