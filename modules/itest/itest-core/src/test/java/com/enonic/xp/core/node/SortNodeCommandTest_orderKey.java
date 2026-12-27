package com.enonic.xp.core.node;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.core.AbstractNodeTest;
import com.enonic.xp.core.internal.orderkey.OrderKeyCodec;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.node.CreateNodeParams;
import com.enonic.xp.node.InsertManualStrategy;
import com.enonic.xp.node.MoveNodeParams;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeQuery;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.node.ReorderChildNodeParams;
import com.enonic.xp.node.SortNodeParams;
import com.enonic.xp.node.SortNodeResult;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.ReturnFields;
import com.enonic.xp.repo.impl.SearchSource;
import com.enonic.xp.repo.impl.node.CreateNodeCommand;
import com.enonic.xp.repo.impl.node.MoveNodeCommand;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class SortNodeCommandTest_orderKey
    extends AbstractNodeTest
{
    @BeforeEach
    void setUp()
    {
        this.createDefaultRootNode();
    }

    @Test
    void move_after_and_before_place_the_child_between_existing_siblings()
    {
        final Node parent = keyOrderedParent( "parent-between" );
        final Node bottom = storeWithKeyMintedAt( parent.path(), "bottom", 100_000 );
        final Node middle = storeWithKeyMintedAt( parent.path(), "middle", 200_000 );
        final Node top = storeWithKeyMintedAt( parent.path(), "top", 300_000 );
        refresh();

        reorder( parent, ReorderChildNodeParams.create()
            .nodeId( bottom.id() )
            .moveAfter( top.id() )
            .moveBefore( middle.id() )
            .build() );

        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( top.id(), bottom.id(), middle.id() );

        final String movedKey = getNodeById( bottom.id() ).getOrderKey();
        assertNotEquals( bottom.getOrderKey(), movedKey );
        assertThat( movedKey ).endsWith( "/" + bottom.id() + "/" );
    }

    @Test
    void move_before_the_first_sibling_places_the_child_first()
    {
        final Node parent = keyOrderedParent( "parent-first" );
        final Node bottom = storeWithKeyMintedAt( parent.path(), "bottom", 100_000 );
        final Node middle = storeWithKeyMintedAt( parent.path(), "middle", 150_000 );
        final Node top = storeWithKeyMintedAt( parent.path(), "top", 200_000 );
        refresh();

        reorder( parent, ReorderChildNodeParams.create().nodeId( bottom.id() ).moveBefore( top.id() ).build() );

        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( bottom.id(), top.id(), middle.id() );
        assertVersionsUnchanged( parent, top, middle );
    }

    @Test
    void move_after_the_last_sibling_places_the_child_last()
    {
        final Node parent = keyOrderedParent( "parent-after" );
        final Node bottom = storeWithKeyMintedAt( parent.path(), "bottom", 100_000 );
        final Node middle = storeWithKeyMintedAt( parent.path(), "middle", 200_000 );
        final Node top = storeWithKeyMintedAt( parent.path(), "top", 300_000 );
        refresh();

        reorder( parent, ReorderChildNodeParams.create().nodeId( top.id() ).moveAfter( bottom.id() ).build() );

        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( middle.id(), bottom.id(), top.id() );
        assertVersionsUnchanged( parent, middle, bottom );
    }

    @Test
    void a_move_requires_a_sibling_id()
    {
        final Node parent = keyOrderedParent( "parent-unanchored" );
        final Node child = storeWithKeyMintedAt( parent.path(), "child", 100_000 );
        refresh();

        assertThatThrownBy( () -> reorder( parent, ReorderChildNodeParams.create().nodeId( child.id() ).build() ) )
            .isInstanceOf( IllegalArgumentException.class )
            .hasMessage( "Reordering children by order key requires moveBefore or moveAfter" );

        assertVersionsUnchanged( parent, child );
    }

    @Test
    void missing_unrelated_and_other_branch_anchors_are_rejected()
    {
        final Node parent = keyOrderedParent( "parent-refuse" );
        final Node childA = storeWithKeyMintedAt( parent.path(), "child-a", 100_000 );
        final Node unrelated = storeWithKeyMintedAt( NodePath.ROOT, "unrelated", 200_000 );
        refresh();
        pushNodes( WS_OTHER, parent.id() );
        final Node otherBranch = ctxOther().callWith( () -> storeWithKeyMintedAt( parent.path(), "other-branch", 300_000 ) );

        assertThatThrownBy( () -> reorder( parent, ReorderChildNodeParams.create()
            .nodeId( childA.id() )
            .moveAfter( NodeId.from( "missing" ) )
            .build() ) ).isInstanceOf( IllegalArgumentException.class );

        assertThatThrownBy( () -> reorder( parent, ReorderChildNodeParams.create()
            .nodeId( childA.id() )
            .moveBefore( unrelated.id() )
            .build() ) ).isInstanceOf( IllegalArgumentException.class );

        assertThatThrownBy( () -> reorder( parent, ReorderChildNodeParams.create()
            .nodeId( childA.id() )
            .moveBefore( otherBranch.id() )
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
                         .addManualOrder( ReorderChildNodeParams.create().nodeId( bottom.id() ).moveBefore( top.id() ).build() )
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
    void flip_and_reorder_reads_stored_anchors_and_only_versions_the_mover_and_parent()
    {
        final Node parent = createNode( CreateNodeParams.create().parent( NodePath.ROOT ).name( "parent-name-order" )
                                            .childOrder( ChildOrder.name() ).build() );
        final Node alpha = storeWithKeyMintedAt( parent.path(), "alpha", 100_000 );
        final Node bravo = storeWithKeyMintedAt( parent.path(), "bravo", 200_000 );
        final Node charlie = storeWithKeyMintedAt( parent.path(), "charlie", 300_000 );
        final Node delta = storeChild( parent.path(), "delta", 400_000, null );
        final Node legacy = storeChild( parent.path(), "legacy", 500_000, null );
        refresh();

        assertThat( findByParent( parent.path() ).getNodeIds() )
            .containsExactly( alpha.id(), bravo.id(), charlie.id(), delta.id(), legacy.id() );
        final NodeSearchService search = spy( this.searchService );
        final SortNodeParams params = SortNodeParams.create().nodeId( parent.id() ).childOrder( ChildOrder.orderKeyOrder() )
            .addManualOrder( ReorderChildNodeParams.create().nodeId( delta.id() ).moveAfter( charlie.id() ).moveBefore( bravo.id() ).build() )
            .build();
        final SortNodeResult result = SortNodeCommand.create().params( params ).indexServiceInternal( this.indexServiceInternal )
            .storageService( this.storageService ).searchService( search ).build().execute();
        refresh();

        verifyNoInteractions( search );

        assertThat( result.getReorderedNodes().getIds() ).containsExactly( delta.id() );
        assertThat( findByParent( parent.path() ).getNodeIds() )
            .containsExactly( charlie.id(), delta.id(), bravo.id(), alpha.id(), legacy.id() );
        assertThat( getNodeById( parent.id() ).getNodeVersionId() ).isNotEqualTo( parent.getNodeVersionId() );
        assertThat( getNodeById( delta.id() ).getNodeVersionId() ).isNotEqualTo( delta.getNodeVersionId() );
        assertVersionsUnchanged( alpha, bravo, charlie, legacy );
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void an_unplanned_keyless_anchor_rejects_the_batch_before_writing( final boolean alreadyKeyOrdered )
    {
        final Node parent = createNode( CreateNodeParams.create().parent( NodePath.ROOT ).name( "parent-legacy-name-order" )
                                            .childOrder( alreadyKeyOrdered ? ChildOrder.orderKeyOrder() : ChildOrder.name() ).build() );
        final Node alpha = storeWithKeyMintedAt( parent.path(), "alpha", 100_000 );
        final Node bravo = storeChild( parent.path(), "bravo", 200_000, null );
        final Node charlie = storeWithKeyMintedAt( parent.path(), "charlie", 300_000 );
        final Node delta = storeWithKeyMintedAt( parent.path(), "delta", 400_000 );
        refresh();

        assertThatThrownBy( () -> reorder( parent,
            ReorderChildNodeParams.create().nodeId( alpha.id() ).moveBefore( charlie.id() ).build(),
            ReorderChildNodeParams.create().nodeId( delta.id() ).moveAfter( bravo.id() ).build() ) )
            .isInstanceOf( IllegalArgumentException.class )
            .hasMessage( "The reorder anchor must have an order key" );

        assertVersionsUnchanged( parent, alpha, bravo, charlie, delta );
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
            .moveAfter( top.id() )
            .moveBefore( bottom.id() )
            .build() );

        assertThat( findByParent( NodePath.ROOT ).getNodeIds() ).containsExactly( top.id(), created.id(), bottom.id() );
    }

    @Test
    void a_keyless_sibling_moved_earlier_in_the_batch_can_be_an_anchor()
    {
        final Node parent = keyOrderedParent( "legacy-parent" );
        final Node bottom = storeChild( parent.path(), "bottom", 100_000, null );
        final Node middle = storeChild( parent.path(), "middle", 200_000, null );
        final Node untouched = storeChild( parent.path(), "untouched", 250_000, null );
        final Node top = storeWithKeyMintedAt( parent.path(), "top", 300_000 );
        refresh();

        final List<NodeId> resolvedAttributes = new ArrayList<>();
        this.nodeService.sort( SortNodeParams.create().nodeId( parent.id() ).childOrder( ChildOrder.orderKeyOrder() )
                                   .addManualOrder( ReorderChildNodeParams.create().nodeId( middle.id() ).moveAfter( top.id() ).build() )
                                   .addManualOrder( ReorderChildNodeParams.create().nodeId( bottom.id() )
                                                        .moveAfter( top.id() ).moveBefore( middle.id() ).build() )
                                   .versionAttributesResolver( ( updated, original, branch, attributes ) -> {
                                       resolvedAttributes.add( updated.id() );
                                       return attributes;
                                   } )
                                   .refresh( RefreshMode.ALL ).build() );

        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( top.id(), bottom.id(), middle.id(), untouched.id() );
        assertThat( resolvedAttributes ).containsExactly( middle.id(), bottom.id() );
        assertVersionsUnchanged( parent, top, untouched );
    }

    @Test
    void reorders_use_the_latest_batch_placements_without_a_search()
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
            .addManualOrder( ReorderChildNodeParams.create().nodeId( charlie.id() ).moveAfter( alpha.id() ).moveBefore( delta.id() ).build() )
            .addManualOrder( ReorderChildNodeParams.create().nodeId( bravo.id() ).moveAfter( alpha.id() ).moveBefore( charlie.id() ).build() )
            .addManualOrder( ReorderChildNodeParams.create().nodeId( delta.id() ).moveAfter( alpha.id() ).moveBefore( bravo.id() ).build() )
            .build();
        SortNodeCommand.create().params( params ).indexServiceInternal( this.indexServiceInternal )
            .storageService( this.storageService ).searchService( search ).build().execute();
        refresh();

        verifyNoInteractions( search );

        final OrderKeyCodec codec = new OrderKeyCodec();
        final String charlieKey = codec.between( alpha.getOrderKey(), delta.getOrderKey(), charlie.id().toString() );
        final String bravoKey = codec.between( alpha.getOrderKey(), charlieKey, bravo.id().toString() );
        final String deltaKey = codec.between( alpha.getOrderKey(), bravoKey, delta.id().toString() );
        assertThat( getNodeById( charlie.id() ).getOrderKey() ).isEqualTo( charlieKey );
        assertThat( getNodeById( bravo.id() ).getOrderKey() ).isEqualTo( bravoKey );
        assertThat( getNodeById( delta.id() ).getOrderKey() ).isEqualTo( deltaKey );
        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( alpha.id(), delta.id(), bravo.id(), charlie.id(), keyless.id() );
        assertThat( getNodeById( keyless.id() ).getOrderKey() ).isNull();
        assertVersionsUnchanged( parent, alpha, keyless );
    }

    @Test
    void a_gap_reversed_by_an_earlier_move_rejects_the_batch()
    {
        final Node parent = keyOrderedParent( "parent-batch" );
        final Node bottom = storeWithKeyMintedAt( parent.path(), "bottom", 100_000 );
        final Node middle = storeWithKeyMintedAt( parent.path(), "middle", 200_000 );
        final Node top = storeWithKeyMintedAt( parent.path(), "top", 300_000 );
        refresh();

        assertThatThrownBy( () -> reorder( parent,
            ReorderChildNodeParams.create().nodeId( bottom.id() ).moveBefore( top.id() ).build(),
            ReorderChildNodeParams.create().nodeId( middle.id() ).moveAfter( top.id() ).moveBefore( bottom.id() ).build() ) )
            .isInstanceOf( IllegalArgumentException.class )
            .hasMessage( "moveAfter must sort before moveBefore" );

        assertVersionsUnchanged( parent, bottom, middle, top );
    }

    @Test
    void a_reorder_preserves_an_edit_to_a_later_mover()
    {
        final Node parent = keyOrderedParent( "edit-during-reorder" );
        final Node bottom = storeChild( parent.path(), "bottom", 100_000, null );
        final Node middle = storeChild( parent.path(), "middle", 200_000, null );
        final Node top = storeWithKeyMintedAt( parent.path(), "top", 300_000 );
        refresh();

        this.nodeService.sort( SortNodeParams.create().nodeId( parent.id() ).childOrder( ChildOrder.orderKeyOrder() )
                                   .addManualOrder( ReorderChildNodeParams.create().nodeId( bottom.id() ).moveAfter( top.id() ).build() )
                                   .addManualOrder( ReorderChildNodeParams.create().nodeId( middle.id() ).moveAfter( bottom.id() ).build() )
                                   .versionAttributesResolver( ( updated, original, branch, attributes ) -> {
                                       if ( updated.id().equals( bottom.id() ) )
                                       {
                                           this.nodeService.update( UpdateNodeParams.create().id( middle.id() )
                                                                        .editor( node -> node.data.setString( "value", "edited" ) ).build() );
                                       }
                                       return attributes;
                                   } )
                                   .refresh( RefreshMode.ALL ).build() );

        final Node edited = getNodeById( middle.id() );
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

    @Test
    void last_appends_after_keyed_siblings_using_one_lookup_per_operation()
    {
        final Node parent = keyOrderedParent( "destination-last" );
        final Node first = storeWithKeyMintedAt( parent.path(), "first", 200_000 );
        final Node last = storeWithKeyMintedAt( parent.path(), "last", 100_000 );
        final Node keyless = storeChild( parent.path(), "legacy", 300_000, null );
        final Node source = createNode( NodePath.ROOT, "source" );
        refresh();

        final NodeSearchService createSearch = spy( this.searchService );
        final Node created = createWithStrategy( parent, InsertManualStrategy.LAST, createSearch );
        assertSingleEdgeLookup( createSearch, parent.path() );
        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( first.id(), last.id(), created.id(), keyless.id() );

        final NodeSearchService moveSearch = spy( this.searchService );
        final Node moved = moveWithStrategy( source, parent, InsertManualStrategy.LAST, moveSearch );
        assertSingleEdgeLookup( moveSearch, parent.path() );
        assertThat( findByParent( parent.path() ).getNodeIds() )
            .containsExactly( first.id(), last.id(), created.id(), moved.id(), keyless.id() );
        assertVersionsUnchanged( parent, first, last, keyless, created );
    }

    @Test
    void auto_uses_the_operation_timestamp_without_looking_up_siblings()
    {
        final Node parent = keyOrderedParent( "destination-auto" );
        final Node first = storeWithKeyMintedAt( parent.path(), "future", Instant.parse( "2100-01-01T00:00:00Z" ).getEpochSecond() );
        final Node last = storeWithKeyMintedAt( parent.path(), "past", 100_000 );
        final Node source = createNode( NodePath.ROOT, "source" );
        refresh();

        final NodeSearchService search = spy( this.searchService );
        final Node created = createWithStrategy( parent, InsertManualStrategy.AUTO, search );
        final Node moved = moveWithStrategy( source, parent, InsertManualStrategy.AUTO, search );

        verify( search, never() ).query( any( NodeQuery.class ), any( SearchSource.class ) );
        verify( search, never() ).query( any( NodeQuery.class ), any( ReturnFields.class ), any( SearchSource.class ) );
        final OrderKeyCodec codec = new OrderKeyCodec();
        assertThat( created.getOrderKey() ).isEqualTo( codec.initial( created.getTimestamp(), created.id().toString() ) );
        assertThat( moved.getOrderKey() ).isEqualTo( codec.initial( moved.getTimestamp(), moved.id().toString() ) );
        assertThat( findByParent( parent.path() ).getNodeIds() ).startsWith( first.id() ).contains( created.id(), moved.id() )
            .endsWith( last.id() );
        assertVersionsUnchanged( parent, first, last );
    }

    @Test
    void creating_before_a_sibling_uses_its_nearest_keyed_predecessor()
    {
        final Node parent = keyOrderedParent( "destination-before" );
        final Node first = storeChild( parent.path(), "first", 100_000, "a/first/" );
        final Node previous = storeChild( parent.path(), "previous", 100_000, "p/previous/" );
        final Node anchor = storeChild( parent.path(), "anchor", 100_000, "q/anchor/" );
        final Node last = storeChild( parent.path(), "last", 100_000, "z/last/" );
        refresh();

        final NodeSearchService search = spy( this.searchService );
        final Node created = executeCreate( CreateNodeParams.create().parent( parent.path() ).name( "created" ).insertBefore( anchor.id() )
                                                .refresh( RefreshMode.ALL ).build(), search );

        assertSingleEdgeLookup( search, parent.path() );
        assertThat( getNodeById( created.id() ).getOrderKey() ).isGreaterThan( previous.getOrderKey() ).isLessThan( anchor.getOrderKey() );
        assertThat( findByParent( parent.path() ).getNodeIds() )
            .containsExactly( first.id(), previous.id(), created.id(), anchor.id(), last.id() );
        assertVersionsUnchanged( parent, first, previous, anchor, last );
    }

    @Test
    void moving_after_a_sibling_uses_its_nearest_keyed_successor()
    {
        final Node parent = keyOrderedParent( "destination-after" );
        final Node first = storeChild( parent.path(), "first", 100_000, "a/first/" );
        final Node anchor = storeChild( parent.path(), "anchor", 100_000, "g/anchor/" );
        final Node next = storeChild( parent.path(), "next", 100_000, "h/next/" );
        final Node last = storeChild( parent.path(), "last", 100_000, "z/last/" );
        final Node sourceParent = createNode( NodePath.ROOT, "source-parent" );
        final Node source = createNode( sourceParent.path(), "source" );
        refresh();

        final NodeSearchService search = spy( this.searchService );
        final Node moved = executeMove( MoveNodeParams.create().nodeId( source.id() ).newParentPath( parent.path() ).insertAfter( anchor.id() )
                                            .refresh( RefreshMode.ALL ).build(), search );

        assertSingleEdgeLookup( search, parent.path() );
        assertThat( moved.id() ).isEqualTo( source.id() );
        assertThat( getNodeById( moved.id() ).getOrderKey() ).isGreaterThan( anchor.getOrderKey() ).isLessThan( next.getOrderKey() );
        assertThat( findByParent( parent.path() ).getNodeIds() )
            .containsExactly( first.id(), anchor.id(), moved.id(), next.id(), last.id() );
        assertVersionsUnchanged( parent, first, anchor, next, last, sourceParent );
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void invalid_insertion_anchors_reject_creation_and_move_before_writing( final boolean keylessAnchor )
    {
        final Node parent = keyOrderedParent( "destination-invalid-anchor" );
        final Node child = storeWithKeyMintedAt( parent.path(), "child", 100_000 );
        final Node anchor = keylessAnchor
            ? storeChild( parent.path(), "keyless", 200_000, null )
            : storeWithKeyMintedAt( NodePath.ROOT, "unrelated", 200_000 );
        final Node source = createNode( NodePath.ROOT, "source" );
        refresh();

        final NodeSearchService search = spy( this.searchService );
        final CreateNodeParams create = CreateNodeParams.create().parent( parent.path() ).name( "created" ).insertBefore( anchor.id() )
            .refresh( RefreshMode.ALL ).build();
        final MoveNodeParams move = MoveNodeParams.create().nodeId( source.id() ).newParentPath( parent.path() ).insertAfter( anchor.id() )
            .refresh( RefreshMode.ALL ).build();
        final String expectedMessage = keylessAnchor
            ? "The placement anchor must have an order key"
            : "The placement anchor must be a child of the destination parent";
        assertThatThrownBy( () -> executeCreate( create, search ) ).isInstanceOf( IllegalArgumentException.class )
            .hasMessage( expectedMessage );
        assertThatThrownBy( () -> executeMove( move, search ) ).isInstanceOf( IllegalArgumentException.class )
            .hasMessage( expectedMessage );

        verify( search, never() ).query( any( NodeQuery.class ), any( SearchSource.class ) );
        verify( search, never() ).query( any( NodeQuery.class ), any( ReturnFields.class ), any( SearchSource.class ) );
        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactlyElementsOf(
            keylessAnchor ? List.of( child.id(), anchor.id() ) : List.of( child.id() ) );
        assertVersionsUnchanged( parent, child, anchor, source );
    }

    @Test
    void legacy_numeric_order_rejects_auto_creation_and_move()
    {
        final Node parent = createNode( CreateNodeParams.create().parent( NodePath.ROOT ).name( "numeric-parent" )
                                            .childOrder( ChildOrder.manualOrder() ).build() );
        final Node source = createNode( NodePath.ROOT, "source" );
        refresh();

        assertThatThrownBy( () -> createWithStrategy( parent, InsertManualStrategy.AUTO, this.searchService ) )
            .isInstanceOf( IllegalArgumentException.class )
            .hasMessage( "AUTO requires order-key sorting in a manually ordered folder" );
        assertThatThrownBy( () -> moveWithStrategy( source, parent, InsertManualStrategy.AUTO, this.searchService ) )
            .isInstanceOf( IllegalArgumentException.class )
            .hasMessage( "AUTO requires order-key sorting in a manually ordered folder" );

        assertThat( findByParent( parent.path() ).getNodeIds() ).isEmpty();
        assertVersionsUnchanged( parent, source );
    }

    private Node createWithStrategy( final Node parent, final InsertManualStrategy strategy, final NodeSearchService search )
    {
        final CreateNodeParams params = CreateNodeParams.create().parent( parent.path() ).name( "created" )
            .insertManualStrategy( strategy ).refresh( RefreshMode.ALL ).build();
        return executeCreate( params, search );
    }

    private Node executeCreate( final CreateNodeParams params, final NodeSearchService search )
    {
        return CreateNodeCommand.create().params( params ).binaryService( this.binaryService ).indexServiceInternal( this.indexServiceInternal )
            .storageService( this.storageService ).searchService( search ).build().execute();
    }

    private Node moveWithStrategy( final Node source, final Node parent, final InsertManualStrategy strategy, final NodeSearchService search )
    {
        final MoveNodeParams params = MoveNodeParams.create().nodeId( source.id() ).newParentPath( parent.path() )
            .insertManualStrategy( strategy ).refresh( RefreshMode.ALL ).build();
        return executeMove( params, search );
    }

    private Node executeMove( final MoveNodeParams params, final NodeSearchService search )
    {
        return MoveNodeCommand.create().params( params ).indexServiceInternal( this.indexServiceInternal )
            .storageService( this.storageService ).searchService( search ).build().execute().getMovedNodes().getFirst().getNode();
    }

    private void assertSingleEdgeLookup( final NodeSearchService search, final NodePath parentPath )
    {
        final ArgumentCaptor<NodeQuery> query = ArgumentCaptor.forClass( NodeQuery.class );
        verify( search, never() ).query( any( NodeQuery.class ), any( SearchSource.class ) );
        verify( search ).query( query.capture(), any( ReturnFields.class ), any( SearchSource.class ) );
        assertThat( query.getValue().getParent() ).isEqualTo( parentPath );
        assertThat( query.getValue().getSize() ).isEqualTo( 1 );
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

    private void assertVersionsUnchanged( final Node... nodes )
    {
        for ( final Node node : nodes )
        {
            assertThat( getNodeById( node.id() ).getNodeVersionId() ).isEqualTo( node.getNodeVersionId() );
        }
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
