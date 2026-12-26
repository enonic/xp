package com.enonic.xp.repo.impl.node;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.base.Suppliers;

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
            reorderByOrderKeys( node, params.getReorderChildNodes(), result );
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

    private void reorderByOrderKeys( final Node parent, final List<ReorderChildNodeParams> reorders, final SortNodeResult.Builder result )
    {
        if ( reorders.isEmpty() )
        {
            return;
        }

        final Map<NodeId, String> plannedKeys = new LinkedHashMap<>();
        final Set<NodeId> moved = new HashSet<>();
        final ChildOrder currentOrder = requireNonNullElse( parent.getChildOrder(), ChildOrder.defaultOrder() );
        if ( currentOrder.isOrderKeyOrder() )
        {
            planOrderKeys( parent.path(), reorders, plannedKeys, moved );
        }
        else
        {
            planInitialOrderKeys( parent.path(), currentOrder, reorders, plannedKeys, moved );
        }
        applyOrderKeys( parent.path(), plannedKeys, moved, result );
    }

    private void planOrderKeys( final NodePath parentPath, final List<ReorderChildNodeParams> reorders,
                                final Map<NodeId, String> plannedKeys, final Set<NodeId> moved )
    {
        final NodeOrderKeys orderKeys = new NodeOrderKeys( this, parentPath );
        final Supplier<Optional<String>> firstKey = Suppliers.memoize( orderKeys::firstKey );

        for ( final ReorderChildNodeParams reorder : reorders )
        {
            final Node node = doGetById( reorder.getNodeId() );
            if ( node == null || !parentPath.equals( node.parentPath() ) )
            {
                LOG.debug( "Node [{}] to reorder is not a child of [{}]", reorder.getNodeId(), parentPath );
                continue;
            }

            final String key = reorder.getMoveBefore() != null || reorder.getMoveAfter() != null
                ? placeBySibling( parentPath, reorder, orderKeys, plannedKeys, moved )
                : placeByKeys( node.id(), reorder, firstKey, plannedKeys );

            plannedKeys.put( node.id(), key );
            moved.add( node.id() );
        }
    }

    private void planInitialOrderKeys( final NodePath parentPath, final ChildOrder currentOrder, final List<ReorderChildNodeParams> reorders,
                                       final Map<NodeId, String> plannedKeys, final Set<NodeId> moved )
    {
        final List<NodeOrderKeys.Sibling> siblings = new NodeOrderKeys( this, parentPath ).siblings( currentOrder );
        final List<NodeId> displayOrder = new ArrayList<>( siblings.size() );
        final Map<String, NodeId> idsByKey = new HashMap<>();
        for ( final NodeOrderKeys.Sibling sibling : siblings )
        {
            displayOrder.add( sibling.id() );
            sibling.orderKey().ifPresent( key -> idsByKey.put( key, sibling.id() ) );
        }

        for ( final ReorderChildNodeParams reorder : reorders )
        {
            final Node child = doGetById( reorder.getNodeId() );
            if ( child == null || !parentPath.equals( child.parentPath() ) || !displayOrder.remove( child.id() ) )
            {
                LOG.debug( "Node [{}] to reorder is not a child of [{}]", reorder.getNodeId(), parentPath );
                continue;
            }

            final Optional<NodeId> after = resolveInitialAnchor( parentPath, reorder.getMoveAfter(), reorder.getAfterOrderKey(), idsByKey );
            final Optional<NodeId> before = resolveInitialAnchor( parentPath, reorder.getMoveBefore(), reorder.getBeforeOrderKey(), idsByKey );
            final int lower = after.map( displayOrder::indexOf ).orElse( -1 );
            final int upper = before.map( displayOrder::indexOf ).orElse( displayOrder.size() );
            if ( ( after.isPresent() && lower < 0 ) || upper < 0 || lower >= upper )
            {
                throw new IllegalArgumentException( "Reorder anchors must follow the current display order" );
            }
            displayOrder.add( before.isPresent() ? upper : lower + 1, child.id() );
            moved.add( child.id() );
        }

        if ( !moved.isEmpty() )
        {
            String previous = null;
            for ( final NodeId id : displayOrder )
            {
                previous = nextOrderKey( previous, id );
                plannedKeys.put( id, previous );
            }
        }
    }

    private Optional<NodeId> resolveInitialAnchor( final NodePath parentPath, final NodeId siblingId, final String orderKey,
                                                   final Map<String, NodeId> idsByKey )
    {
        if ( siblingId == null && orderKey == null )
        {
            return Optional.empty();
        }
        final NodeId anchorId = orderKey == null ? siblingId : idsByKey.get( OrderKeyCodec.requireValidKey( orderKey ) );
        return Optional.of( requireSibling( parentPath, anchorId ).id() );
    }

    private void applyOrderKeys( final NodePath parentPath, final Map<NodeId, String> plannedKeys, final Set<NodeId> moved,
                                 final SortNodeResult.Builder result )
    {
        final InternalContext context = InternalContext.from( ContextAccessor.current() );
        for ( final Map.Entry<NodeId, String> entry : plannedKeys.entrySet() )
        {
            final boolean repositioned = moved.contains( entry.getKey() );
            final NodeVersionData childData = repositioned
                ? this.nodeStorageService.getNodeVersionData( entry.getKey(), context )
                : NodeHelper.runAsAdmin( () -> this.nodeStorageService.getNodeVersionData(
                    entry.getKey(), InternalContext.from( ContextAccessor.current() ) ) );
            if ( childData == null || !parentPath.equals( childData.node().parentPath() ) )
            {
                continue;
            }
            final Node child = childData.node();
            if ( !repositioned && entry.getValue().equals( child.getOrderKey() ) )
            {
                continue;
            }
            final Node.Builder edited = Node.create( child ).orderKey( entry.getValue() );
            if ( repositioned )
            {
                edited.data( params.getChildProcessor().process( child.data(), child.path() ) ).timestamp( Millis.now() );
            }
            final Node updated = edited.build();
            final Attributes originalAttributes = childData.version().getAttributes();
            final Attributes attributes = repositioned
                ? resolveVersionAttributes( params.getVersionAttributesResolver(), child, updated, context.getBranch(), originalAttributes )
                : originalAttributes;
            final Node stored = this.nodeStorageService.store( StoreNodeParams.newVersion( updated, attributes ), context ).node();
            if ( repositioned )
            {
                result.addReorderedNode( stored );
            }
            else
            {
                result.addOrderKeyUpdatedNode( stored );
            }
        }
    }

    private static String placeByKeys( final NodeId id, final ReorderChildNodeParams reorder,
                                       final Supplier<Optional<String>> firstKey, final Map<NodeId, String> plannedKeys )
    {
        final String after = reorder.getAfterOrderKey();
        final String before = reorder.getBeforeOrderKey();
        if ( after != null && before != null )
        {
            return ORDER_KEY_CODEC.between( after, before, id.toString() );
        }
        if ( after != null )
        {
            return ORDER_KEY_CODEC.after( after, id.toString() );
        }
        if ( before != null )
        {
            return ORDER_KEY_CODEC.before( before, id.toString() );
        }
        return NodeOrderKeys.prepend( id, Stream.concat( firstKey.get().stream(), plannedKeys.values().stream() ).min( String::compareTo ) );
    }

    private String placeBySibling( final NodePath parentPath, final ReorderChildNodeParams reorder,
                                   final NodeOrderKeys orderKeys, final Map<NodeId, String> plannedKeys, final Set<NodeId> moved )
    {
        final boolean insertBefore = reorder.getMoveBefore() != null;
        final Node anchor = requireSibling( parentPath, insertBefore ? reorder.getMoveBefore() : reorder.getMoveAfter() );

        if ( anchor.getOrderKey() == null && !plannedKeys.containsKey( anchor.id() ) )
        {
            seedKeylessSiblings( orderKeys, plannedKeys, moved );
        }

        final String position = plannedKeys.getOrDefault( anchor.id(), anchor.getOrderKey() );
        if ( position == null )
        {
            throw new IllegalArgumentException( "The reorder anchor has no position" );
        }
        final NodeId moving = reorder.getNodeId();
        final Stream<String> plannedNeighbors = plannedKeys.entrySet().stream()
            .filter( entry -> !entry.getKey().equals( moving ) )
            .map( Map.Entry::getValue );
        final Optional<String> indexedNeighbor = orderKeys.neighbor( position, insertBefore, moving, moved );
        final Stream<String> neighbors = Stream.concat( indexedNeighbor.stream(), plannedNeighbors );
        final String id = moving.toString();
        if ( insertBefore )
        {
            return neighbors.filter( key -> key.compareTo( position ) < 0 ).max( String::compareTo )
                .map( key -> ORDER_KEY_CODEC.between( key, position, id ) )
                .orElseGet( () -> ORDER_KEY_CODEC.before( position, id ) );
        }
        return neighbors.filter( key -> key.compareTo( position ) > 0 ).min( String::compareTo )
            .map( key -> ORDER_KEY_CODEC.between( position, key, id ) )
            .orElseGet( () -> ORDER_KEY_CODEC.after( position, id ) );
    }

    private Node requireSibling( final NodePath parentPath, final NodeId id )
    {
        final Node anchor = id == null ? null : doGetById( id );
        if ( anchor == null || !parentPath.equals( anchor.parentPath() ) )
        {
            throw new IllegalArgumentException( "The reorder anchor must be a child of the parent" );
        }
        return anchor;
    }

    private static void seedKeylessSiblings( final NodeOrderKeys orderKeys, final Map<NodeId, String> plannedKeys,
                                             final Set<NodeId> moved )
    {
        String last = Stream.concat( orderKeys.lastKey( moved ).stream(), plannedKeys.values().stream() )
            .max( String::compareTo ).orElse( null );
        for ( final NodeId sibling : orderKeys.keylessSiblings() )
        {
            if ( !plannedKeys.containsKey( sibling ) )
            {
                last = nextOrderKey( last, sibling );
                plannedKeys.put( sibling, last );
            }
        }
    }

    private static String nextOrderKey( final String previous, final NodeId id )
    {
        return previous == null ? ORDER_KEY_CODEC.initial( Millis.now(), id.toString() ) : ORDER_KEY_CODEC.after( previous, id.toString() );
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
