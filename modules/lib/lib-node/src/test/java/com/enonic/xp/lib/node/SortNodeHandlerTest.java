package com.enonic.xp.lib.node;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.ReorderChildNodeParams;
import com.enonic.xp.node.SortNodeParams;
import com.enonic.xp.node.SortNodeResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SortNodeHandlerTest
    extends BaseNodeHandlerTest
{
    @Test
    void testExample()
    {
        final ArgumentCaptor<SortNodeParams> argumentCaptor = ArgumentCaptor.forClass( SortNodeParams.class );
        final Node node = Node.create( createNode() ).childOrder( ChildOrder.from( "field DESC" ) ).build();

        when( nodeService.sort( any() ) ).thenReturn( SortNodeResult.create().node( node ).build() );
        runScript( "/lib/xp/examples/node/sort.js" );
        verify( nodeService, times( 2 ) ).sort( argumentCaptor.capture() );

        final SortNodeParams byExpression = argumentCaptor.getAllValues().get( 0 );
        assertEquals( "nodeid", byExpression.getNodeId().toString() );
        assertEquals( "field DESC", byExpression.getChildOrder().toString() );
        assertEquals( List.of(), byExpression.getReorderChildNodes() );

        final SortNodeParams manual = argumentCaptor.getAllValues().get( 1 );
        assertEquals( ChildOrder.orderKeyOrder(), manual.getChildOrder() );
        assertEquals( 1, manual.getReorderChildNodes().size() );
        final ReorderChildNodeParams entry = manual.getReorderChildNodes().get( 0 );
        assertEquals( "child-node-id", entry.getNodeId().toString() );
        assertEquals( "last-sibling-id", entry.getMoveAfter().toString() );
        assertNull( entry.getMoveBefore() );
    }

    @Test
    void reorderWithoutChildOrder()
    {
        final ArgumentCaptor<SortNodeParams> argumentCaptor = ArgumentCaptor.forClass( SortNodeParams.class );
        when( nodeService.sort( any() ) ).thenReturn( SortNodeResult.create().node( createNode() ).build() );

        runFunction( "/test/SortNodeHandlerTest.js", "reorderWithoutChildOrder" );

        verify( nodeService ).sort( argumentCaptor.capture() );
        final SortNodeParams params = argumentCaptor.getValue();
        assertEquals( ChildOrder.orderKeyOrder(), params.getChildOrder(), "reorder alone flips to manual ordering" );

        final List<ReorderChildNodeParams> reorder = params.getReorderChildNodes();
        assertEquals( 2, reorder.size() );
        assertEquals( "child-1", reorder.get( 0 ).getNodeId().toString() );
        assertEquals( "first", reorder.get( 0 ).getMoveBefore().toString() );
        assertNull( reorder.get( 0 ).getMoveAfter() );
        assertEquals( "child-2", reorder.get( 1 ).getNodeId().toString() );
        assertEquals( "below", reorder.get( 1 ).getMoveBefore().toString() );
        assertEquals( "above", reorder.get( 1 ).getMoveAfter().toString() );
    }

    @Test
    void missingSibling()
    {
        runFunction( "/test/SortNodeHandlerTest.js", "missingSibling" );

        verify( nodeService, never() ).sort( any() );
    }

    @Test
    void missingParams()
    {
        runFunction( "/test/SortNodeHandlerTest.js", "missingParams" );

        verify( nodeService, never() ).sort( any() );
    }
}
