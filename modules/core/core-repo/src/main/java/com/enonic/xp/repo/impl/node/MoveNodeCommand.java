package com.enonic.xp.repo.impl.node;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.core.internal.Millis;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.node.Attributes;
import com.enonic.xp.node.InsertManualStrategy;
import com.enonic.xp.node.MoveNodeException;
import com.enonic.xp.node.MoveNodeListener;
import com.enonic.xp.node.MoveNodeParams;
import com.enonic.xp.node.MoveNodeResult;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeAlreadyExistAtPathException;
import com.enonic.xp.node.NodeName;
import com.enonic.xp.node.NodeNotFoundException;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.OperationNotPermittedException;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntries;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.branch.storage.NodeFactory;
import com.enonic.xp.repo.impl.storage.StoreNodeParams;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.acl.Permission;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static java.util.Objects.requireNonNull;
import static java.util.Objects.requireNonNullElse;
import static java.util.Objects.requireNonNullElseGet;

public class MoveNodeCommand
    extends AbstractNodeCommand
{
    private final MoveNodeParams params;

    private final MoveNodeListener moveListener;

    private final MoveNodeResult.Builder result;

    private MoveNodeCommand( final Builder builder )
    {
        super( builder );
        this.params = builder.params;
        this.moveListener = requireNonNullElse( builder.params.getMoveListener(), count -> {
        } );
        this.result = MoveNodeResult.create();
    }

    public static Builder create()
    {
        return new Builder();
    }

    public MoveNodeResult execute()
    {
        final Node existingNode = doGetById( params.getNodeId() );

        if ( existingNode == null )
        {
            throw new NodeNotFoundException( "cannot rename/move node with id [" + params.getNodeId() + "]" );
        }

        if ( existingNode.isRoot() )
        {
            throw new OperationNotPermittedException( "Not allowed to rename/move root-node" );
        }

        final NodeName newNodeName = resolveNodeName( existingNode );

        final NodePath newParentPath = requireNonNullElseGet( params.getNewParentPath(), existingNode::parentPath );

        final Context context = ContextAccessor.current();

        if ( noChanges( existingNode, newParentPath, newNodeName ) )
        {
            throw new NodeAlreadyExistAtPathException( new NodePath( newParentPath, newNodeName ), context.getRepositoryId(),
                                                       context.getBranch() );
        }

        checkNotMovedToSelfOrChild( existingNode, newParentPath, newNodeName );

        NodePermissionsResolver.requireContextUserPermissionOrAdmin( Permission.MODIFY, existingNode );

        final Node newParentNode = requireWritableParent( newParentPath );
        final boolean movingToDifferentParent = !newParentPath.equals( existingNode.parentPath() );
        final InsertManualStrategy strategy = params.getInsertManualStrategy();
        final ChildOrder childOrder = newParentNode.getChildOrder();
        if ( movingToDifferentParent && strategy == InsertManualStrategy.AUTO && childOrder != null && childOrder.isManualOrder() )
        {
            throw new IllegalArgumentException( "AUTO requires order-key sorting in a manually ordered folder" );
        }
        if ( !movingToDifferentParent && strategy == InsertManualStrategy.MANUAL )
        {
            throw new IllegalArgumentException( "Sibling placement requires moving to a different parent" );
        }

        verifyNoExistingAtNewPath( newParentPath, newNodeName );

        final MovePlacement placement = movingToDifferentParent
            ? new MovePlacement( newParentNode,
                                 NodeOrderKeys.resolveManualKey( this, newParentNode, existingNode.id(), strategy, params.getInsertBefore(),
                                                                 params.getInsertAfter() ) )
            : null;
        final Context adminContext = ContextBuilder.from( context )
            .authInfo( AuthenticationInfo.copyOf( context.getAuthInfo() ).principals( RoleKeys.ADMIN ).build() )
            .build();

        adminContext.runWith( () -> doMoveNodeTree( existingNode, newParentPath, newNodeName, placement ) );

        refresh( params.getRefresh() );

        return result.build();
    }

    private Node requireWritableParent( final NodePath newParentPath )
    {
        final Node newParentNode = doGetByPath( newParentPath );

        if ( newParentNode == null )
        {
            throw new NodeNotFoundException( "Cannot move node to parent with path '" + newParentPath + "', does not exist" );
        }

        NodePermissionsResolver.requireContextUserPermissionOrAdmin( Permission.CREATE, newParentNode );
        return newParentNode;
    }

    private NodeName resolveNodeName( final Node existingNode )
    {
        return params.getNewNodeName() == null ? existingNode.name() : params.getNewNodeName();
    }

    private void checkNotMovedToSelfOrChild( final Node existingNode, final NodePath newParentPath, final NodeName newNodeName )
    {
        if ( newParentPath.equals( existingNode.path() ) || newParentPath.getParentPaths().contains( existingNode.path() ) )
        {
            throw new MoveNodeException( "Not allowed to move content to itself (" + newParentPath + ")",
                                         new NodePath( newParentPath, newNodeName ) );
        }
    }

    private boolean noChanges( final Node existingNode, final NodePath newParentPath, final NodeName newNodeName )
    {
        return existingNode.parentPath().equals( newParentPath ) && existingNode.name().equals( newNodeName );
    }

    private void doMoveNodeTree( final Node existingNode, final NodePath newParentPath, final NodeName newNodeName,
                                 final @Nullable MovePlacement placement )
    {
        final InternalContext internalContext = InternalContext.from( ContextAccessor.current() );

        final NodeBranchEntries subTree =
            FindNodeBranchEntriesByParentCommand.create( this ).parentPath( existingNode.path() ).build().execute();

        moveListener.resolved( subTree.getSize() + 1 );

        doMoveNode( newParentPath, newNodeName, this.nodeStorageService.getNodeBranchEntry( params.getNodeId(), internalContext ), placement );

        final Map<NodePath, NodePath> newPaths = new HashMap<>();
        newPaths.put( existingNode.path(), new NodePath( newParentPath, newNodeName ) );

        for ( final NodeBranchEntry entry : subTree )
        {
            final NodePath newChildParentPath = requireNonNull( newPaths.get( entry.getNodePath().getParentPath() ),
                                                                () -> "Parent of [" + entry.getNodePath() + "] was not moved yet" );
            final NodeName childName = NodeName.from( entry.getNodePath().getName() );

            newPaths.put( entry.getNodePath(), new NodePath( newChildParentPath, childName ) );

            doMoveNode( newChildParentPath, childName, entry, null );
        }
    }

    private void doMoveNode( final NodePath newParentPath, final NodeName newNodeName, final NodeBranchEntry entry,
                             final @Nullable MovePlacement placement )
    {
        final InternalContext internalContext = InternalContext.from( ContextAccessor.current() );

        final Node persistedNode =
            NodeFactory.create( this.nodeStorageService.getNodeVersion( entry.getNodeVersionKey(), internalContext ), entry );
        final Instant timestamp = Millis.now();

        final Node.Builder nodeToMoveBuilder = Node.create( persistedNode )
            .name( newNodeName )
            .data(
                params.getProcessor().process( persistedNode.data(), NodePath.create( newParentPath ).addElement( newNodeName ).build() ) )
            .parentPath( newParentPath )
            .indexConfigDocument( persistedNode.getIndexConfigDocument() )
            .timestamp( timestamp );

        if ( placement != null && !newParentPath.equals( persistedNode.parentPath() ) )
        {
            final Node placementParent = placement.parent();
            final ChildOrder childOrder = placementParent.getChildOrder();
            final InsertManualStrategy strategy = params.getInsertManualStrategy();
            if ( childOrder != null && childOrder.isManualOrder() )
            {
                final long newOrderValue = ResolveInsertOrderValueCommand.create( this )
                    .parentPath( newParentPath )
                    .build()
                    .insert( strategy == InsertManualStrategy.LAST );
                nodeToMoveBuilder.manualOrderValue( newOrderValue );
            }
            nodeToMoveBuilder.orderKey( placement.manualKey()
                                            .orElseGet( () -> NodeOrderKeys.allocate( this, placementParent, persistedNode.id(), timestamp,
                                                                                      strategy ) ) );
        }

        final Node builtNode = nodeToMoveBuilder.build();

        final Attributes resolvedAttributes = params.getVersionAttributesResolver() == null
            ? null
            : resolveVersionAttributes( params.getVersionAttributesResolver(), persistedNode, builtNode,
                                        ContextAccessor.current().getBranch(),
                                        this.nodeStorageService.getVersion( entry.getVersionId(), internalContext ).getAttributes() );
        final Node movedNode =
            this.nodeStorageService.store( StoreNodeParams.newVersion( builtNode, resolvedAttributes ), internalContext ).node();
        this.nodeStorageService.invalidatePath( persistedNode.path(), internalContext );

        this.result.addMovedNode( MoveNodeResult.MovedNode.create().previousPath( persistedNode.path() ).node( movedNode ).build() );

        moveListener.nodesMoved( 1 );
    }

    private void verifyNoExistingAtNewPath( final NodePath newParentPath, final NodeName newNodeName )
    {
        CheckNodeExistsCommand.create( this ).nodePath( new NodePath( newParentPath, newNodeName ) ).throwIfExists().build().execute();
    }

    private record MovePlacement(Node parent, Optional<String> manualKey)
    {
    }

    public static class Builder
        extends AbstractNodeCommand.Builder<Builder>
    {
        private MoveNodeParams params;

        private Builder()
        {
            super();
        }

        public Builder params( final MoveNodeParams params )
        {
            this.params = params;
            return this;
        }

        public MoveNodeCommand build()
        {
            validate();
            return new MoveNodeCommand( this );
        }

        @Override
        void validate()
        {
            super.validate();
            requireNonNull( params, "params cannot be null" );
        }
    }

}
