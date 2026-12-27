package com.enonic.xp.core.node;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.core.AbstractNodeTest;
import com.enonic.xp.core.internal.orderkey.OrderKeyCodec;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.node.CreateNodeParams;
import com.enonic.xp.node.FindNodesByQueryResult;
import com.enonic.xp.node.ImportNodeParams;
import com.enonic.xp.node.MoveNodeParams;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeIds;
import com.enonic.xp.node.NodeName;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeQuery;
import com.enonic.xp.node.PatchNodeParams;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.node.SortNodeParams;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.node.SortNodeCommand;
import com.enonic.xp.repo.impl.storage.StoreNodeParams;
import com.enonic.xp.security.acl.AccessControlEntry;
import com.enonic.xp.security.acl.AccessControlList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class OrderKeySortTest
    extends AbstractNodeTest
{
    @BeforeEach
    void setUp()
    {
        this.createDefaultRootNode();
    }

    @Test
    void created_node_carries_an_order_key_through_storage()
    {
        final Node created = createNode( NodePath.ROOT, "my-node" );
        assertNotNull( created.getOrderKey() );

        final Node fetched = getNodeById( created.id() );
        assertEquals( created.getOrderKey(), fetched.getOrderKey() );
        assertThat( fetched.getOrderKey() ).endsWith( "/" + created.id() + "/" );
    }

    @Test
    void created_node_gets_an_order_key_under_a_parent_with_an_empty_child_order()
    {
        final Node parent = createNode( CreateNodeParams.create().parent( NodePath.ROOT ).name( "parent" )
                                            .childOrder( ChildOrder.create().build() ).build() );

        assertThat( createNode( parent.path(), "child" ).getOrderKey() ).isNotNull();
    }

    @Test
    void keyed_nodes_sort_newest_first_and_keyless_after_them_in_default_order()
    {
        final Node parent = createNode( NodePath.ROOT, "parent" );

        // keys minted at controlled instants, stored the way any version arrives from storage
        final Node keyedOld = storeWithKeyMintedAt( parent.path(), "keyed-old", 100_000 );
        final Node keyedNew = storeWithKeyMintedAt( parent.path(), "keyed-new", 200_000 );

        // a keyless node arrives exactly like a version pushed from a branch that predates order keys: stored directly,
        // never passing node creation
        final Node legacyOld = storeKeyless( parent.path(), "legacy-old", 1000 );
        final Node legacyNew = storeKeyless( parent.path(), "legacy-new", 2000 );

        refresh();

        final FindNodesByQueryResult result = doFindByQuery( NodeQuery.create()
                                                                 .parent( parent.path() )
                                                                 .setOrderExpressions(
                                                                     ChildOrder.orderKeyOrder().getOrderExpressions() )
                                                                 .build() );

        final List<String> order = result.getNodeIds().stream().map( NodeId::toString ).toList();

        assertThat( order ).containsExactly( keyedNew.id().toString(), keyedOld.id().toString(), legacyNew.id().toString(),
                                             legacyOld.id().toString() );
    }

    @Test
    void flipping_to_order_key_order_is_a_metadata_write_that_reorders_nothing_and_rewrites_no_child()
    {
        final Node parent = createNode( NodePath.ROOT, "parent" );
        final Node childA = createNode( parent.path(), "child-a" );
        final Node childB = createNode( parent.path(), "child-b" );
        refresh();

        SortNodeCommand.create()
            .params( SortNodeParams.create().nodeId( parent.id() ).childOrder( ChildOrder.orderKeyOrder() ).build() )
            .indexServiceInternal( this.indexServiceInternal )
            .storageService( this.storageService )
            .searchService( this.searchService )
            .build()
            .execute();
        refresh();

        assertEquals( ChildOrder.orderKeyOrder(), getNodeById( parent.id() ).getChildOrder() );
        assertEquals( childA.getNodeVersionId(), getNodeById( childA.id() ).getNodeVersionId(), "flip must not touch children" );
        assertEquals( childB.getNodeVersionId(), getNodeById( childB.id() ).getNodeVersionId(), "flip must not touch children" );

        final NodeIds children = findByParent( parent.path() ).getNodeIds();
        assertThat( children ).containsExactlyInAnyOrder( childA.id(), childB.id() );
        assertEquals( children, findByParent( parent.path() ).getNodeIds(), "order must be stable across reads" );
    }

    @Test
    void imported_node_keeps_its_supplied_key()
    {
        final NodeId importedId = NodeId.from( "imported" );
        final String orderKey = new OrderKeyCodec().initial( Instant.ofEpochSecond( 1000 ), "source-id" );
        final Node imported = this.nodeService.importNode( ImportNodeParams.create()
                                                               .importNode( Node.create()
                                                                                .id( importedId )
                                                                                .name( NodeName.from( "imported" ) )
                                                                                .parentPath( NodePath.ROOT )
                                                                                .orderKey( orderKey )
                                                                                .build() )
                                                               .build() )
            .getNode();

        assertEquals( orderKey, imported.getOrderKey() );
    }

    @Test
    void importing_without_a_key_preserves_the_keyless_snapshot()
    {
        final Node parent = createNode( CreateNodeParams.create()
                                           .parent( NodePath.ROOT )
                                           .name( "parent" )
                                           .childOrder( ChildOrder.orderKeyOrder() )
                                           .build() );
        final Node existing = createNode( parent.path(), "existing" );
        final Node imported = nodeService.importNode( ImportNodeParams.create()
                                                         .importNode( Node.create().parentPath( parent.path() ).name( "imported" ).build() )
                                                         .refresh( RefreshMode.ALL )
                                                         .build() ).getNode();

        assertNull( imported.getOrderKey() );
        assertNull( getNodeById( imported.id() ).getOrderKey() );
        assertThat( findByParent( parent.path() ).getNodeIds() ).containsExactly( existing.id(), imported.id() );
    }

    @Test
    void update_discards_an_order_key_edit_and_patch_applies_it()
    {
        final Node node = storeWithKeyMintedAt( NodePath.ROOT, "my-node", 200_000 );
        final String liftedKey = new OrderKeyCodec().initial( Instant.ofEpochSecond( 300_000 ), "source-id" );

        this.nodeService.update( UpdateNodeParams.create()
                                     .id( node.id() )
                                     .editor( toBeEdited -> toBeEdited.orderKey = liftedKey )
                                     .build() );
        assertEquals( node.getOrderKey(), getNodeById( node.id() ).getOrderKey(), "update must not move the node" );

        this.nodeService.patch( PatchNodeParams.create()
                                    .id( node.id() )
                                    .editor( toBeEdited -> toBeEdited.orderKey = liftedKey )
                                    .build() );
        final Node placed = getNodeById( node.id() );
        assertEquals( liftedKey, placed.getOrderKey() );
        assertEquals( node.getTimestamp(), placed.getTimestamp() );
    }

    @Test
    void keyless_version_stays_keyless_through_storage()
    {
        final Node legacy = storeKeyless( NodePath.ROOT, "legacy", 1234 );
        assertNull( getNodeById( legacy.id() ).getOrderKey() );
    }

    @Test
    void moving_a_subtree_assigns_a_key_to_its_root_and_keeps_descendant_keys()
    {
        final Node parent = createNode( NodePath.ROOT, "parent" );
        final Node subtree = storeKeyless( NodePath.ROOT, "legacy", 1234 );
        final Node descendant = storeWithKeyMintedAt( subtree.path(), "descendant", 200_000 );
        refresh();

        nodeService.move( MoveNodeParams.create().nodeId( subtree.id() ).newParentPath( parent.path() )
                              .refresh( RefreshMode.ALL ).build() );

        final String movedKey = getNodeById( subtree.id() ).getOrderKey();
        assertNotNull( movedKey );
        assertEquals( descendant.getOrderKey(), getNodeById( descendant.id() ).getOrderKey() );

        nodeService.move( MoveNodeParams.create().nodeId( subtree.id() ).newName( NodeName.from( "renamed" ) ).build() );

        assertEquals( movedKey, getNodeById( subtree.id() ).getOrderKey() );
        assertEquals( descendant.getOrderKey(), getNodeById( descendant.id() ).getOrderKey() );
    }

    private Node storeKeyless( final NodePath parent, final String name, final long timestampMillis )
    {
        return storeDirectly( parent, name, timestampMillis, null );
    }

    private Node storeWithKeyMintedAt( final NodePath parent, final String name, final long epochSecond )
    {
        final NodeId id = NodeId.from( name );
        final String orderKey = new OrderKeyCodec()
            .initial( Instant.ofEpochSecond( epochSecond ), id.toString() );
        return storeDirectly( parent, name, epochSecond * 1000, orderKey );
    }

    private Node storeDirectly( final NodePath parent, final String name, final long timestampMillis, final String orderKey )
    {
        final Node node = Node.create()
            .id( NodeId.from( name ) )
            .parentPath( parent )
            .name( name )
            .timestamp( Instant.ofEpochMilli( timestampMillis ) )
            .orderKey( orderKey )
            .permissions( AccessControlList.of(
                AccessControlEntry.create().principal( TEST_DEFAULT_USER.getKey() ).allowAll().build() ) )
            .build();
        return this.storageService.store( StoreNodeParams.newVersion( node ),
                                          InternalContext.from( ContextAccessor.current() ) ).node();
    }
}
