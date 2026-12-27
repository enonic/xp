package com.enonic.xp.repo.impl.node;

import java.time.Instant;
import java.util.Optional;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.core.internal.Millis;
import com.enonic.xp.core.internal.orderkey.OrderKeyCodec;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.node.InsertManualStrategy;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeIndexPath;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeQuery;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.query.expr.CompareExpr;
import com.enonic.xp.query.expr.FieldExpr;
import com.enonic.xp.query.expr.FieldOrderExpr;
import com.enonic.xp.query.expr.OrderExpr;
import com.enonic.xp.query.expr.QueryExpr;
import com.enonic.xp.query.expr.ValueExpr;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.ReturnFields;
import com.enonic.xp.repo.impl.SingleRepoSearchSource;

@NullMarked
final class NodeOrderKeys
{
    private static final OrderKeyCodec CODEC = new OrderKeyCodec();

    private static final ReturnFields ORDER_KEY_FIELD = ReturnFields.from( NodeIndexPath.ORDER_KEY );

    private NodeOrderKeys()
    {
    }

    static String allocate( final AbstractNodeCommand command, final Node parent, final NodeId childId, final Instant timestamp,
                            final InsertManualStrategy strategy )
    {
        final String id = childId.toString();
        final ChildOrder childOrder = parent.getChildOrder();
        if ( childOrder == null || !childOrder.isOrderKeyOrder() || strategy == InsertManualStrategy.AUTO )
        {
            return CODEC.initial( timestamp, id );
        }

        final boolean last = strategy == InsertManualStrategy.LAST;
        return findKey( command, parent.path(), last ? OrderExpr.Direction.DESC : OrderExpr.Direction.ASC, null )
            .map( key -> last ? CODEC.after( key, id ) : CODEC.before( key, id ) )
            .orElseGet( () -> CODEC.initial( Millis.now(), id ) );
    }

    static Optional<String> resolveManualKey( final AbstractNodeCommand command, final Node parent, final NodeId childId,
                                              final InsertManualStrategy strategy, final Optional<NodeId> insertBefore,
                                              final Optional<NodeId> insertAfter )
    {
        final Optional<NodeId> anchorId = insertBefore.or( () -> insertAfter );
        final ChildOrder childOrder = parent.getChildOrder();
        final boolean keyOrdered = childOrder != null && childOrder.isOrderKeyOrder();
        if ( anchorId.isEmpty() )
        {
            if ( keyOrdered && strategy == InsertManualStrategy.MANUAL )
            {
                throw new IllegalArgumentException( "MANUAL requires insertBefore or insertAfter in an order-key folder" );
            }
            return Optional.empty();
        }
        if ( !keyOrdered )
        {
            throw new IllegalArgumentException( "Sibling placement requires order-key sorting" );
        }

        final Node anchor = command.doGetById( anchorId.get() );
        if ( anchor == null || !parent.path().equals( anchor.parentPath() ) )
        {
            throw new IllegalArgumentException( "The placement anchor must be a child of the destination parent" );
        }
        final String anchorKey = anchor.getOrderKey();
        if ( anchorKey == null )
        {
            throw new IllegalArgumentException( "The placement anchor must have an order key" );
        }

        final boolean before = insertBefore.isPresent();
        final FieldExpr field = FieldExpr.from( NodeIndexPath.ORDER_KEY );
        final ValueExpr bound = ValueExpr.string( anchorKey );
        final CompareExpr range = before ? CompareExpr.lt( field, bound ) : CompareExpr.gt( field, bound );
        final String id = childId.toString();
        return Optional.of( findKey( command, parent.path(), before ? OrderExpr.Direction.DESC : OrderExpr.Direction.ASC, range )
                                .map( key -> before ? CODEC.between( key, anchorKey, id ) : CODEC.between( anchorKey, key, id ) )
                                .orElseGet( () -> before ? CODEC.before( anchorKey, id ) : CODEC.after( anchorKey, id ) ) );
    }

    private static Optional<String> findKey( final AbstractNodeCommand command, final NodePath parentPath,
                                             final OrderExpr.Direction direction, final @Nullable CompareExpr range )
    {
        command.refresh( RefreshMode.SEARCH );
        final NodeQuery.Builder builder =
            NodeQuery.create().parent( parentPath ).size( 1 ).addOrderBy( FieldOrderExpr.create( NodeIndexPath.ORDER_KEY, direction ) );
        if ( range != null )
        {
            builder.query( QueryExpr.from( range ) );
        }
        final NodeQuery query = builder.build();
        return NodeHelper.runAsAdmin( () -> command.nodeSearchService.query(
                query, ORDER_KEY_FIELD, SingleRepoSearchSource.from( InternalContext.from( ContextAccessor.current() ) ) ).getHits() )
            .stream().findFirst()
            .flatMap( hit -> hit.getReturnValues().getOptional( NodeIndexPath.ORDER_KEY ) )
            .map( Object::toString );
    }
}
