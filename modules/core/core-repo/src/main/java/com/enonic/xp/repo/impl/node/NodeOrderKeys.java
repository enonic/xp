package com.enonic.xp.repo.impl.node;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.core.internal.Millis;
import com.enonic.xp.core.internal.orderkey.OrderKeyCodec;
import com.enonic.xp.index.ChildOrder;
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
import com.enonic.xp.query.filter.BooleanFilter;
import com.enonic.xp.query.filter.ExistsFilter;
import com.enonic.xp.query.filter.IdFilter;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.ReturnFields;
import com.enonic.xp.repo.impl.SingleRepoSearchSource;
import com.enonic.xp.repo.impl.search.NodeSearchService;
import com.enonic.xp.repo.impl.search.result.SearchHit;

@NullMarked
final class NodeOrderKeys
{
    private static final OrderKeyCodec CODEC = new OrderKeyCodec();

    private static final int BATCH_SIZE = 10_000;

    private static final ReturnFields ORDER_KEY_FIELD = ReturnFields.from( NodeIndexPath.ORDER_KEY );

    private final AbstractNodeCommand command;

    private final NodePath parentPath;

    private boolean refreshed;

    NodeOrderKeys( final AbstractNodeCommand command, final NodePath parentPath )
    {
        this.command = command;
        this.parentPath = parentPath;
    }

    static String prepend( final AbstractNodeCommand command, final NodePath parentPath, final NodeId childId )
    {
        return prepend( childId, new NodeOrderKeys( command, parentPath ).firstKey() );
    }

    static String prepend( final NodeId childId, final Optional<String> firstKey )
    {
        return firstKey.map( key -> CODEC.before( key, childId.toString() ) )
            .orElseGet( () -> CODEC.initial( Millis.now(), childId.toString() ) );
    }

    Optional<String> firstKey()
    {
        return firstKey( NodeQuery.create().setOrderExpressions( ChildOrder.orderKeyOrder().getOrderExpressions() ) );
    }

    Optional<String> neighbor( final String position, final boolean before, final NodeId moving, final Set<NodeId> planned )
    {
        final FieldExpr field = FieldExpr.from( NodeIndexPath.ORDER_KEY );
        final ValueExpr bound = ValueExpr.string( position );
        final CompareExpr range = before ? CompareExpr.lt( field, bound ) : CompareExpr.gt( field, bound );
        final IdFilter previousPositions = IdFilter.create().values( planned ).value( moving.toString() ).build();
        return firstKey( NodeQuery.create().query( QueryExpr.from( range ) )
                             .addOrderBy( FieldOrderExpr.create( NodeIndexPath.ORDER_KEY,
                                                                before ? OrderExpr.Direction.DESC : OrderExpr.Direction.ASC ) )
                             .addQueryFilter( BooleanFilter.create().mustNot( previousPositions ).build() ) );
    }

    List<NodeId> keylessSiblings()
    {
        final NodeQuery.Builder query = NodeQuery.create()
            .setOrderExpressions( ChildOrder.orderKeyOrder().getOrderExpressions() )
            .addQueryFilter( BooleanFilter.create().mustNot( hasOrderKey() ).build() );
        return query( allResults( query ), ReturnFields.empty() ).stream().map( SearchHit::getId ).map( NodeId::from ).toList();
    }

    Optional<String> lastKey( final Set<NodeId> planned )
    {
        final NodeQuery.Builder query = NodeQuery.create()
            .addOrderBy( FieldOrderExpr.create( NodeIndexPath.ORDER_KEY, OrderExpr.Direction.DESC ) )
            .addQueryFilter( hasOrderKey() );
        if ( !planned.isEmpty() )
        {
            query.addQueryFilter( BooleanFilter.create().mustNot( IdFilter.create().values( planned ).build() ).build() );
        }
        return firstKey( query );
    }

    List<Sibling> siblings( final ChildOrder childOrder )
    {
        final NodeQuery.Builder query = NodeQuery.create().setOrderExpressions( childOrder.getOrderExpressions() );
        return query( allResults( query ), ORDER_KEY_FIELD ).stream()
            .map( hit -> new Sibling( NodeId.from( hit.getId() ), orderKey( hit ) ) )
            .toList();
    }

    private static ExistsFilter hasOrderKey()
    {
        return ExistsFilter.create().fieldName( NodeIndexPath.ORDER_KEY.getPath() ).build();
    }

    private static NodeQuery.Builder allResults( final NodeQuery.Builder query )
    {
        return query.size( NodeSearchService.GET_ALL_SIZE_FLAG ).batchSize( BATCH_SIZE );
    }

    private Optional<String> firstKey( final NodeQuery.Builder query )
    {
        return query( query.size( 1 ), ORDER_KEY_FIELD ).stream().findFirst().flatMap( NodeOrderKeys::orderKey );
    }

    private static Optional<String> orderKey( final SearchHit hit )
    {
        return hit.getReturnValues().getOptional( NodeIndexPath.ORDER_KEY ).map( Object::toString );
    }

    private List<SearchHit> query( final NodeQuery.Builder builder, final ReturnFields returnFields )
    {
        if ( !refreshed )
        {
            command.refresh( RefreshMode.SEARCH );
            refreshed = true;
        }
        final NodeQuery query = builder.parent( parentPath ).build();
        return NodeHelper.runAsAdmin( () -> command.nodeSearchService.query(
            query, returnFields,
            SingleRepoSearchSource.from( InternalContext.from( ContextAccessor.current() ) ) ).getHits() );
    }

    record Sibling(NodeId id, Optional<String> orderKey)
    {
    }
}
