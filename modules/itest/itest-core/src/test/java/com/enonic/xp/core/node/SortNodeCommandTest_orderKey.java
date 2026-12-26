package com.enonic.xp.core.node;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.core.AbstractNodeTest;
import com.enonic.xp.core.internal.orderkey.OrderKeyCodec;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.node.CreateNodeParams;
import com.enonic.xp.node.MoveNodeParams;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeQuery;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.node.ReorderChildNodeParams;
import com.enonic.xp.node.SortNodeParams;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.ReturnFields;
import com.enonic.xp.repo.impl.SearchSource;
import com.enonic.xp.repo.impl.node.SortNodeCommand;
import com.enonic.xp.repo.impl.search.NodeSearchService;
import com.enonic.xp.repo.impl.storage.StoreNodeParams;
import com.enonic.xp.security.acl.AccessControlEntry;
import com.enonic.xp.security.acl.AccessControlList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class SortNodeCommandTest_orderKey
    extends AbstractNodeTest
{
    @BeforeEach
    void setUp()
    {
        this.createDefaultRootNode();
    }

    @Test
    void between_anchors_places_the_child_between_them()
    {
        final Node parent = keyOrderedParent( "parent-between" );
        final Node bottom = storeWithKeyMintedAt( parent.path(), "bottom", 100_000 );
        final Node middle = storeWithKeyMintedAt( parent.path(), "middle", 200_000 );
        final Node top = storeWithKeyMintedAt( parent.path(), "top", 300_000 );
        refresh();

        reorder( parent, ReorderChildNodeParams.create()
            .nodeId( bottom.id() )
            .afterOrderKey( top.getOrderKey() )
            .beforeOrderKey( middle.getOrderKey() )
            .build() );

        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( top.id(), bottom.id(), middle.id() );

        final String movedKey = getNodeById( bottom.id() ).getOrderKey();
        assertNotEquals( bottom.getOrderKey(), movedKey );
        assertThat( movedKey ).endsWith( "/" + bottom.id() + "/" );
    }

    @Test
    void no_anchors_means_the_top_of_the_list()
    {
        final Node parent = keyOrderedParent( "parent-first" );
        final Node bottom = storeWithKeyMintedAt( parent.path(), "bottom", 100_000 );
        final Node top = storeWithKeyMintedAt( parent.path(), "top", 200_000 );
        refresh();

        reorder( parent, ReorderChildNodeParams.create().nodeId( bottom.id() ).build() );

        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( bottom.id(), top.id() );
    }

    @Test
    void a_single_after_anchor_places_the_child_directly_below_it()
    {
        final Node parent = keyOrderedParent( "parent-after" );
        final Node bottom = storeWithKeyMintedAt( parent.path(), "bottom", 100_000 );
        final Node middle = storeWithKeyMintedAt( parent.path(), "middle", 200_000 );
        final Node top = storeWithKeyMintedAt( parent.path(), "top", 300_000 );
        refresh();

        reorder( parent, ReorderChildNodeParams.create().nodeId( top.id() ).afterOrderKey( bottom.getOrderKey() ).build() );

        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( middle.id(), bottom.id(), top.id() );
    }

    @Test
    void garbage_and_misordered_anchors_are_refused()
    {
        final Node parent = keyOrderedParent( "parent-refuse" );
        final Node childA = storeWithKeyMintedAt( parent.path(), "child-a", 100_000 );
        final Node childB = storeWithKeyMintedAt( parent.path(), "child-b", 200_000 );
        refresh();

        assertThatThrownBy( () -> reorder( parent, ReorderChildNodeParams.create()
            .nodeId( childA.id() )
            .afterOrderKey( "not a key at all" )
            .build() ) ).isInstanceOf( IllegalArgumentException.class );

        assertThatThrownBy( () -> reorder( parent, ReorderChildNodeParams.create()
            .nodeId( childA.id() )
            .afterOrderKey( childA.getOrderKey() )
            .beforeOrderKey( childB.getOrderKey() )
            .build() ) ).isInstanceOf( IllegalArgumentException.class );
    }

    @Test
    void flip_and_reorder_in_one_call()
    {
        final Node parent = createNode( NodePath.ROOT, "parent-flip" );
        final Node bottom = storeWithKeyMintedAt( parent.path(), "bottom", 100_000 );
        final Node top = storeWithKeyMintedAt( parent.path(), "top", 200_000 );
        refresh();

        SortNodeCommand.create()
            .params( SortNodeParams.create()
                         .nodeId( parent.id() )
                         .childOrder( ChildOrder.orderKeyOrder() )
                         .addManualOrder( ReorderChildNodeParams.create().nodeId( bottom.id() ).build() )
                         .build() )
            .indexServiceInternal( this.indexServiceInternal )
            .storageService( this.storageService )
            .searchService( this.searchService )
            .build()
            .execute();
        refresh();

        assertTrue( getNodeById( parent.id() ).getChildOrder().isOrderKeyOrder() );
        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( bottom.id(), top.id() );
    }

    @Test
    void flip_and_reorder_resolves_anchors_in_the_previous_display_order()
    {
        final Node parent = createNode( CreateNodeParams.create().parent( NodePath.ROOT ).name( "parent-name-order" )
                                            .childOrder( ChildOrder.name() ).build() );
        final Node alpha = storeWithKeyMintedAt( parent.path(), "alpha", 100_000 );
        final Node bravo = storeWithKeyMintedAt( parent.path(), "bravo", 200_000 );
        final Node charlie = storeWithKeyMintedAt( parent.path(), "charlie", 300_000 );
        final Node delta = storeChild( parent.path(), "delta", 400_000, null );
        refresh();

        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( alpha.id(), bravo.id(), charlie.id(), delta.id() );
        assertThat( alpha.getOrderKey().compareTo( bravo.getOrderKey() ) ).isPositive();

        reorder( parent, ReorderChildNodeParams.create()
            .nodeId( delta.id() ).afterOrderKey( alpha.getOrderKey() ).beforeOrderKey( bravo.getOrderKey() ).build() );

        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( alpha.id(), delta.id(), bravo.id(), charlie.id() );
    }

    @Test
    void flip_and_reorder_uses_a_keyless_sibling_id_in_the_previous_display_order()
    {
        final Node parent = createNode( CreateNodeParams.create().parent( NodePath.ROOT ).name( "parent-legacy-name-order" )
                                            .childOrder( ChildOrder.name() ).build() );
        final Node alpha = storeWithKeyMintedAt( parent.path(), "alpha", 100_000 );
        final Node bravo = storeChild( parent.path(), "bravo", 200_000, null );
        final Node charlie = storeWithKeyMintedAt( parent.path(), "charlie", 300_000 );
        final Node delta = storeWithKeyMintedAt( parent.path(), "delta", 400_000 );
        refresh();

        reorder( parent, ReorderChildNodeParams.create().nodeId( delta.id() ).moveAfter( bravo.id() ).build() );

        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( alpha.id(), bravo.id(), delta.id(), charlie.id() );
    }

    @Test
    void the_root_node_is_key_ordered_like_any_parent()
    {
        SortNodeCommand.create()
            .params( SortNodeParams.create().nodeId( NodeId.ROOT ).childOrder( ChildOrder.orderKeyOrder() ).build() )
            .indexServiceInternal( this.indexServiceInternal )
            .storageService( this.storageService )
            .searchService( this.searchService )
            .build()
            .execute();
        refresh();

        assertTrue( getNodeById( NodeId.ROOT ).getChildOrder().isOrderKeyOrder() );

        final Node bottom = storeWithKeyMintedAt( NodePath.ROOT, "root-bottom", 100_000 );
        final Node top = storeWithKeyMintedAt( NodePath.ROOT, "root-top", 200_000 );
        // the real create path: the birth key of its creation instant places it first
        final Node created = createNode( NodePath.ROOT, "root-created" );
        refresh();

        assertThat( created.getOrderKey() ).endsWith( "/" + created.id() + "/" );
        assertThat( findByParent( NodePath.ROOT ).getNodeIds() ).containsExactly( created.id(), top.id(), bottom.id() );

        reorder( getNodeById( NodeId.ROOT ), ReorderChildNodeParams.create()
            .nodeId( created.id() )
            .afterOrderKey( top.getOrderKey() )
            .beforeOrderKey( bottom.getOrderKey() )
            .build() );

        assertThat( findByParent( NodePath.ROOT ).getNodeIds() ).containsExactly( top.id(), created.id(), bottom.id() );
    }

    @Test
    void sibling_ids_reorder_keyless_children()
    {
        final Node parent = keyOrderedParent( "legacy-parent" );
        final Node bottom = storeChild( parent.path(), "bottom", 100_000, null );
        final Node middle = storeChild( parent.path(), "middle", 200_000, null );
        final Node top = storeWithKeyMintedAt( parent.path(), "top", 300_000 );
        refresh();

        final List<NodeId> resolvedAttributes = new ArrayList<>();
        this.nodeService.sort( SortNodeParams.create().nodeId( parent.id() ).childOrder( ChildOrder.orderKeyOrder() )
                                   .addManualOrder( ReorderChildNodeParams.create().nodeId( bottom.id() ).moveBefore( middle.id() ).build() )
                                   .versionAttributesResolver( ( updated, original, branch, attributes ) -> {
                                       resolvedAttributes.add( updated.id() );
                                       return attributes;
                                   } )
                                   .refresh( RefreshMode.ALL ).build() );

        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( top.id(), bottom.id(), middle.id() );
        assertThat( resolvedAttributes ).containsExactly( bottom.id() );
        assertThat( getNodeById( top.id() ).getNodeVersionId() ).isEqualTo( top.getNodeVersionId() );

        reorder( parent, ReorderChildNodeParams.create().nodeId( top.id() ).moveAfter( middle.id() ).build() );

        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( bottom.id(), middle.id(), top.id() );
    }

    @Test
    void keyed_sibling_reorders_query_one_neighbor_and_use_the_latest_batch_placements()
    {
        final Node parent = keyOrderedParent( "parent-bound" );
        final Node alpha = storeChild( parent.path(), "alpha", 100_000, "a-./alpha-parent-bound/" );
        final Node bravo = storeChild( parent.path(), "bravo", 100_000, "a-//bravo-parent-bound/" );
        final Node charlie = storeChild( parent.path(), "charlie", 100_000, "a-0/charlie-parent-bound/" );
        final Node delta = storeChild( parent.path(), "delta", 100_000, "a-1/delta-parent-bound/" );
        final Node keyless = storeChild( parent.path(), "keyless", 100_000, null );
        refresh();

        final NodeSearchService search = spy( this.searchService );
        final SortNodeParams params = SortNodeParams.create().nodeId( parent.id() ).childOrder( ChildOrder.orderKeyOrder() )
            .addManualOrder( ReorderChildNodeParams.create().nodeId( bravo.id() ).moveAfter( delta.id() ).build() )
            .addManualOrder( ReorderChildNodeParams.create().nodeId( charlie.id() ).moveAfter( alpha.id() ).build() )
            .addManualOrder( ReorderChildNodeParams.create().nodeId( bravo.id() ).moveAfter( alpha.id() ).build() )
            .addManualOrder( ReorderChildNodeParams.create().nodeId( delta.id() ).moveBefore( bravo.id() ).build() )
            .build();
        SortNodeCommand.create().params( params ).indexServiceInternal( this.indexServiceInternal )
            .storageService( this.storageService ).searchService( search ).build().execute();
        refresh();

        final ArgumentCaptor<NodeQuery> queries = ArgumentCaptor.forClass( NodeQuery.class );
        verify( search, times( 4 ) ).query( queries.capture(), any( ReturnFields.class ), any( SearchSource.class ) );
        assertThat( queries.getAllValues() ).extracting( NodeQuery::getSize ).containsOnly( 1 );

        final OrderKeyCodec codec = new OrderKeyCodec();
        final String charlieKey = codec.between( alpha.getOrderKey(), delta.getOrderKey(), charlie.id().toString() );
        final String bravoKey = codec.between( alpha.getOrderKey(), charlieKey, bravo.id().toString() );
        assertThat( getNodeById( charlie.id() ).getOrderKey() ).isEqualTo( charlieKey );
        assertThat( getNodeById( bravo.id() ).getOrderKey() ).isEqualTo( bravoKey );
        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( alpha.id(), delta.id(), bravo.id(), charlie.id(), keyless.id() );
        assertThat( getNodeById( keyless.id() ).getOrderKey() ).isNull();
    }

    @Test
    void rejected_batch_leaves_earlier_children_untouched()
    {
        final Node parent = keyOrderedParent( "parent-batch" );
        final Node bottom = storeWithKeyMintedAt( parent.path(), "bottom", 100_000 );
        final Node middle = storeWithKeyMintedAt( parent.path(), "middle", 200_000 );
        final Node top = storeWithKeyMintedAt( parent.path(), "top", 300_000 );
        refresh();

        assertThatThrownBy( () -> reorder( parent,
            ReorderChildNodeParams.create().nodeId( bottom.id() ).beforeOrderKey( top.getOrderKey() ).build(),
            ReorderChildNodeParams.create().nodeId( middle.id() )
                .afterOrderKey( bottom.getOrderKey() ).beforeOrderKey( top.getOrderKey() ).build() ) )
            .isInstanceOf( IllegalArgumentException.class );

        assertThat( getNodeById( bottom.id() ).getOrderKey() ).isEqualTo( bottom.getOrderKey() );
    }

    @Test
    void a_reorder_preserves_an_edit_after_an_earlier_sibling_was_seeded()
    {
        final Node parent = keyOrderedParent( "edit-during-reorder" );
        final Node bottom = storeChild( parent.path(), "bottom", 100_000, null );
        final Node middle = storeChild( parent.path(), "middle", 200_000, null );
        final Node top = storeChild( parent.path(), "top", 300_000, null );
        refresh();

        this.nodeService.sort( SortNodeParams.create().nodeId( parent.id() ).childOrder( ChildOrder.orderKeyOrder() )
                                   .addManualOrder( ReorderChildNodeParams.create().nodeId( bottom.id() ).moveBefore( middle.id() ).build() )
                                   .versionAttributesResolver( ( updated, original, branch, attributes ) -> {
                                       this.nodeService.update( UpdateNodeParams.create().id( top.id() )
                                                                    .editor( node -> node.data.setString( "value", "edited" ) ).build() );
                                       return attributes;
                                   } )
                                   .refresh( RefreshMode.ALL ).build() );

        final Node edited = getNodeById( top.id() );
        assertThat( edited.getOrderKey() ).isNotNull();
        assertThat( edited.data().getString( "value" ) ).isEqualTo( "edited" );
        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( top.id(), bottom.id(), middle.id() );
    }

    @Test
    void moves_and_creates_prepend_to_the_actual_first_sibling()
    {
        final Node parent = keyOrderedParent( "destination" );
        final Node first = storeWithKeyMintedAt( parent.path(), "first", Instant.now().plusSeconds( 60 ).getEpochSecond() );
        final Node moved = createNode( NodePath.ROOT, "moved" );
        refresh();

        this.nodeService.move( MoveNodeParams.create().nodeId( moved.id() ).newParentPath( parent.path() )
                                   .refresh( RefreshMode.ALL ).build() );
        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( moved.id(), first.id() );

        final Node created = createNode( parent.path(), "created" );
        refresh();
        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( created.id(), moved.id(), first.id() );
    }

    private Node keyOrderedParent( final String name )
    {
        final Node parent = createNode( NodePath.ROOT, name );
        SortNodeCommand.create()
            .params( SortNodeParams.create().nodeId( parent.id() ).childOrder( ChildOrder.orderKeyOrder() ).build() )
            .indexServiceInternal( this.indexServiceInternal )
            .storageService( this.storageService )
            .searchService( this.searchService )
            .build()
            .execute();
        return getNodeById( parent.id() );
    }

    private void reorder( final Node parent, final ReorderChildNodeParams... reorderParams )
    {
        final SortNodeParams.Builder params = SortNodeParams.create().nodeId( parent.id() ).childOrder( ChildOrder.orderKeyOrder() );
        Arrays.stream( reorderParams ).forEach( params::addManualOrder );
        SortNodeCommand.create()
            .params( params.build() )
            .indexServiceInternal( this.indexServiceInternal )
            .storageService( this.storageService )
            .searchService( this.searchService )
            .build()
            .execute();
        refresh();
    }

    private Node storeWithKeyMintedAt( final NodePath parent, final String name, final long epochSecond )
    {
        final NodeId id = NodeId.from( name + "-" + parent.getName() );
        return storeChild( parent, name, epochSecond, new OrderKeyCodec().initial( Instant.ofEpochSecond( epochSecond ), id.toString() ) );
    }

    private Node storeChild( final NodePath parent, final String name, final long epochSecond, final String orderKey )
    {
        final NodeId id = NodeId.from( name + "-" + parent.getName() );
        final Node node = Node.create()
            .id( id )
            .parentPath( parent )
            .name( name )
            .timestamp( Instant.ofEpochSecond( epochSecond ) )
            .orderKey( orderKey )
            .permissions( AccessControlList.of(
                AccessControlEntry.create().principal( TEST_DEFAULT_USER.getKey() ).allowAll().build() ) )
            .build();
        return this.storageService.store( StoreNodeParams.newVersion( node ),
                                          InternalContext.from( ContextAccessor.current() ) ).node();
    }
}
