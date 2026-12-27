package com.enonic.xp.repo.impl.node;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.core.internal.Millis;
import com.enonic.xp.core.internal.orderkey.OrderKeyCodec;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.node.Attributes;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeQuery;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.node.ReorderChildNodeParams;
import com.enonic.xp.node.SortNodeParams;
import com.enonic.xp.node.SortNodeResult;
import com.enonic.xp.query.expr.QueryExpr;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.SingleRepoSearchSource;
import com.enonic.xp.repo.impl.search.NodeSearchService;
import com.enonic.xp.repo.impl.storage.NodeVersionData;
import com.enonic.xp.repo.impl.storage.StoreNodeParams;
import com.enonic.xp.security.acl.Permission;

import static java.util.Objects.requireNonNull;
import static java.util.Objects.requireNonNullElse;

public class SortNodeCommand
    extends AbstractNodeCommand
{
    private static final Logger LOG = LoggerFactory.getLogger( SortNodeCommand.class );

    private static final int BATCH_SIZE = 10_000;

    private static final OrderKeyCodec ORDER_KEY_CODEC = new OrderKeyCodec();

    private final SortNodeParams params;

    private SortNodeCommand( final Builder builder )
    {
        super( builder );
        this.params = builder.params;
    }

    public static Builder create()
    {
        return new Builder();
    }

    public SortNodeResult execute()
    {
        final InternalContext internalContext = InternalContext.from( ContextAccessor.current() );
        final NodeVersionData nodeData = this.nodeStorageService.getNodeVersionData( params.getNodeId(), internalContext );
        final Node node = nodeData.node();

        checkContextUserPermissionOrAdmin( node );

        final SortNodeResult.Builder result = SortNodeResult.create();

        if ( params.getChildOrder().isOrderKeyOrder() )
        {
            reorderByOrderKeys( node.path(), params.getReorderChildNodes(), result );
        }
        else if ( params.getChildOrder().isManualOrder() )
        {
            if ( node.getChildOrder() == null || !node.getChildOrder().isManualOrder() )
            {
                orderChildNodes( node.path(), requireNonNullElse( params.getManualOrderSeed(), node.getChildOrder() ),
                                 params.getReorderChildNodes(), result );
            }
            else
            {
                reorderChildNodes( node.path(), params.getReorderChildNodes(), result );
            }
        }

        final PropertyTree processedData = params.getProcessor().process( node.data(), node.path() );

        if ( !processedData.equals( node.data() ) || !Objects.equals( params.getChildOrder(), node.getChildOrder() ) )
        {
            final Node editedNode =
                Node.create( node ).childOrder( params.getChildOrder() ).data( processedData ).timestamp( Millis.now() ).build();
            final Attributes resolvedAttributes =
                resolveVersionAttributes( params.getVersionAttributesResolver(), node, editedNode, ContextAccessor.current().getBranch(),
                                          nodeData.version().getAttributes() );
            Node updatedNode =
                this.nodeStorageService.store( StoreNodeParams.newVersion( editedNode, resolvedAttributes ), internalContext ).node();
            result.node( updatedNode );
        }
        else
        {
            result.node( node );
        }
        refresh( params.getRefresh() );
        return result.build();
    }

    private void checkContextUserPermissionOrAdmin( final Node parentNode )
    {
        NodePermissionsResolver.requireContextUserPermissionOrAdmin( Permission.CREATE, parentNode );
    }

    private void reorderByOrderKeys( final NodePath parentPath, final List<ReorderChildNodeParams> reorders,
                                     final SortNodeResult.Builder result )
    {
        if ( reorders.isEmpty() )
        {
            return;
        }

        final Map<NodeId, String> plannedKeys = new LinkedHashMap<>();

        for ( final ReorderChildNodeParams reorder : reorders )
        {
            final NodeId moving = reorder.getNodeId();
            final Node node = doGetById( moving );
            if ( node == null || !parentPath.equals( node.parentPath() ) )
            {
                throw new IllegalArgumentException( "The node to reorder must be a child of the parent" );
            }

            plannedKeys.put( moving, placeBySiblings( parentPath, reorder, plannedKeys ) );
        }

        applyOrderKeys( parentPath, plannedKeys, result );
    }

    private void applyOrderKeys( final NodePath parentPath, final Map<NodeId, String> plannedKeys, final SortNodeResult.Builder result )
    {
        final InternalContext context = InternalContext.from( ContextAccessor.current() );
        for ( final Map.Entry<NodeId, String> entry : plannedKeys.entrySet() )
        {
            final NodeVersionData childData = this.nodeStorageService.getNodeVersionData( entry.getKey(), context );
            if ( childData == null || !parentPath.equals( childData.node().parentPath() ) )
            {
                continue;
            }
            final Node child = childData.node();
            final Node updated = Node.create( child ).orderKey( entry.getValue() )
                .data( params.getChildProcessor().process( child.data(), child.path() ) ).timestamp( Millis.now() ).build();
            final Attributes attributes = resolveVersionAttributes( params.getVersionAttributesResolver(), child, updated,
                                                                     context.getBranch(), childData.version().getAttributes() );
            final Node stored = this.nodeStorageService.store( StoreNodeParams.newVersion( updated, attributes ), context ).node();
            result.addReorderedNode( stored );
        }
    }

    private String placeBySiblings( final NodePath parentPath, final ReorderChildNodeParams reorder, final Map<NodeId, String> plannedKeys )
    {
        final NodeId afterId = reorder.getMoveAfter();
        final NodeId beforeId = reorder.getMoveBefore();
        final String afterKey = afterId == null ? null : requireSiblingOrderKey( parentPath, afterId, plannedKeys );
        final String beforeKey = beforeId == null ? null : requireSiblingOrderKey( parentPath, beforeId, plannedKeys );
        final String id = reorder.getNodeId().toString();
        if ( afterKey == null )
        {
            return ORDER_KEY_CODEC.before( requireNonNull( beforeKey ), id );
        }
        if ( beforeKey == null )
        {
            return ORDER_KEY_CODEC.after( afterKey, id );
        }
        if ( afterKey.compareTo( beforeKey ) >= 0 )
        {
            throw new IllegalArgumentException( "moveAfter must sort before moveBefore" );
        }
        return ORDER_KEY_CODEC.between( afterKey, beforeKey, id );
    }

    private String requireSiblingOrderKey( final NodePath parentPath, final NodeId id, final Map<NodeId, String> plannedKeys )
    {
        final String plannedKey = plannedKeys.get( id );
        if ( plannedKey != null )
        {
            return plannedKey;
        }

        final Node anchor = doGetById( id );
        if ( anchor == null || !parentPath.equals( anchor.parentPath() ) )
        {
            throw new IllegalArgumentException( "The reorder anchor must be a child of the parent" );
        }
        final String key = anchor.getOrderKey();
        if ( key == null )
        {
            throw new IllegalArgumentException( "The reorder anchor must have an order key" );
        }
        return key;
    }

    private void orderChildNodes( final NodePath parentNodePath, ChildOrder baseOrder, final List<ReorderChildNodeParams> reorderChildNodes,
                                  final SortNodeResult.Builder result )
    {
        refresh( RefreshMode.SEARCH );
        final NodeQuery query = NodeQuery.create()
            .parent( parentNodePath )
            .query( new QueryExpr( baseOrder.getOrderExpressions() ) )
            .size( NodeSearchService.GET_ALL_SIZE_FLAG )
            .batchSize( BATCH_SIZE )
            .build();

        final List<NodeId> childNodeIds =
            nodeSearchService.query( query, SingleRepoSearchSource.from( InternalContext.from( ContextAccessor.current() ) ) )
                .getIds()
                .stream()
                .distinct()
                .map( NodeId::from )
                .collect( Collectors.toCollection( ArrayList::new ) );

        for ( ReorderChildNodeParams param : reorderChildNodes )
        {
            final NodeId moveBefore = param.getMoveBefore();
            final NodeId nodeId = param.getNodeId();
            if ( moveBefore != null )
            {
                final int moveBeforeIndex = childNodeIds.indexOf( moveBefore );
                if ( moveBeforeIndex >= 0 )
                {
                    final int indexOf = childNodeIds.indexOf( nodeId );
                    if ( indexOf >= 0 )
                    {
                        childNodeIds.remove( indexOf );
                        childNodeIds.add( moveBeforeIndex, nodeId );
                    }
                }
            }
            else
            {
                final int indexOf = childNodeIds.indexOf( nodeId );
                if ( indexOf >= 0 )
                {
                    childNodeIds.remove( indexOf );
                    childNodeIds.add( nodeId );
                }
            }
        }

        final NodeManualOrderValueResolver resolver = new NodeManualOrderValueResolver();
        final InternalContext internalContext = InternalContext.from( ContextAccessor.current() );
        for ( final NodeId nodeId : childNodeIds )
        {
            final NodeVersionData childData = this.nodeStorageService.getNodeVersionData( nodeId, internalContext );
            final Node node = childData.node();
            final PropertyTree processedChildData = params.getChildProcessor().process( node.data(), node.path() );
            final Node updatedNode =
                Node.create( node ).data( processedChildData ).manualOrderValue( resolver.getAsLong() ).timestamp( Millis.now() ).build();
            final Attributes childResolvedAttributes =
                resolveVersionAttributes( params.getVersionAttributesResolver(), node, updatedNode, ContextAccessor.current().getBranch(),
                                          childData.version().getAttributes() );
            final Node storedNode =
                this.nodeStorageService.store( StoreNodeParams.newVersion( updatedNode, childResolvedAttributes ), internalContext ).node();
            result.addReorderedNode( storedNode );
        }
    }

    private void reorderChildNodes( final NodePath parentPath, final List<ReorderChildNodeParams> reorderChildNodes,
                                    final SortNodeResult.Builder result )
    {
        final InternalContext internalContext = InternalContext.from( ContextAccessor.current() );

        final LinkedHashMap<NodeId, Node> visitedNodes = new LinkedHashMap<>();

        for ( final ReorderChildNodeParams reorderChildNodeParams : reorderChildNodes )
        {
            final Long toMoveBeforeValue;
            if ( reorderChildNodeParams.getMoveBefore() == null )
            {
                toMoveBeforeValue = null;
            }
            else
            {
                final Node toMoveBefore = memoNode( reorderChildNodeParams.getMoveBefore(), parentPath, visitedNodes );
                if ( toMoveBefore == null )
                {
                    continue;
                }
                toMoveBeforeValue = toMoveBefore.getManualOrderValue();
                if ( toMoveBeforeValue == null )
                {
                    LOG.debug( "Node [{}] to move before does not have manualOrderValue", reorderChildNodeParams.getMoveBefore() );
                    continue;
                }
            }

            final Node node = memoNode( reorderChildNodeParams.getNodeId(), parentPath, visitedNodes );
            if ( node == null )
            {
                continue;
            }
            final Long currentValue = node.getManualOrderValue();

            final long newOrderValue =
                ResolveInsertOrderValueCommand.create( this ).parentPath( parentPath ).build().reorder( toMoveBeforeValue, currentValue );

            if ( currentValue != null && newOrderValue == currentValue )
            {
                LOG.debug( "manualOrderValue not changed {}", node.id() );
                continue;
            }
            final PropertyTree processedChildData = params.getChildProcessor().process( node.data(), node.path() );
            final Node updatedNode =
                Node.create( node ).data( processedChildData ).timestamp( Millis.now() ).manualOrderValue( newOrderValue ).build();
            final Attributes originalAttributes =
                this.nodeStorageService.getVersion( node.getNodeVersionId(), internalContext ).getAttributes();
            final Attributes childResolvedAttributes =
                resolveVersionAttributes( params.getVersionAttributesResolver(), node, updatedNode, ContextAccessor.current().getBranch(),
                                          originalAttributes );
            final Node storedNode =
                this.nodeStorageService.store( StoreNodeParams.newVersion( updatedNode, childResolvedAttributes ), internalContext ).node();
            visitedNodes.put( storedNode.id(), storedNode );

            result.addReorderedNode( storedNode );
        }
    }

    private Node memoNode( NodeId nodeId, NodePath parentPath, LinkedHashMap<NodeId, Node> storage )
    {
        final Node inMemory = storage.get( nodeId );
        if ( inMemory != null )
        {
            return inMemory;
        }

        final Node node = doGetById( nodeId );
        if ( node == null )
        {
            LOG.debug( "Reorder node [{}] not found", nodeId );
            storage.put( nodeId, null );
            return null;
        }
        if ( !parentPath.equals( node.parentPath() ) )
        {
            LOG.debug( "Reordered nodes must have parent path [{}]. Node [{}] has parent path [{}]", parentPath, node.id(),
                       node.parentPath() );
            storage.put( node.id(), null );
            return null;
        }
        storage.put( node.id(), node );
        return node;
    }

    public static final class Builder
        extends AbstractNodeCommand.Builder<Builder>
    {
        private SortNodeParams params;

        private Builder()
        {
        }

        public Builder params( SortNodeParams params )
        {
            this.params = params;
            return this;
        }

        @Override
        void validate()
        {
            super.validate();
            requireNonNull( params, "params cannot be null" );
        }

        public SortNodeCommand build()
        {
            validate();
            return new SortNodeCommand( this );
        }
    }
}
