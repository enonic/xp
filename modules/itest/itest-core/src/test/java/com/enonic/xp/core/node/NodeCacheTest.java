package com.enonic.xp.core.node;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.branch.Branch;
import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.core.AbstractNodeTest;
import com.enonic.xp.node.CreateNodeParams;
import com.enonic.xp.node.DeleteNodeParams;
import com.enonic.xp.node.DuplicateNodeParams;
import com.enonic.xp.node.MoveNodeParams;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeCache;
import com.enonic.xp.node.NodeIds;
import com.enonic.xp.node.NodeNotFoundException;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.PatchNodeParams;
import com.enonic.xp.node.PushNodeParams;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.repository.BranchNotFoundException;
import com.enonic.xp.repository.CreateBranchParams;
import com.enonic.xp.repository.DeleteBranchParams;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NodeCacheTest
    extends AbstractNodeTest
{
    @BeforeEach
    void setUp()
    {
        this.createDefaultRootNode();
    }

    @Test
    void update_and_patch()
    {
        cached( () -> {
            final Node node = create( NodePath.ROOT, "node" );
            read( node );

            update( node, "a", "1" );
            assertThat( read( node ).data().getString( "a" ) ).isEqualTo( "1" );

            nodeService.patch( PatchNodeParams.create().id( node.id() ).editor( edit -> edit.data.setString( "a", "2" ) ).build() );
            assertThat( read( node ).data().getString( "a" ) ).isEqualTo( "2" );
        } );
    }

    @Test
    void move_with_children()
    {
        cached( () -> {
            final Node folder = create( NodePath.ROOT, "folder" );
            final Node child = create( folder.path(), "child" );
            final Node target = create( NodePath.ROOT, "target" );
            List.of( folder, child ).forEach( this::read );
            assertThat( nodeService.getByPath( new NodePath( "/target/folder/child" ) ) ).isNull();

            nodeService.move( MoveNodeParams.create().nodeId( folder.id() ).newParentPath( target.path() ).refresh( RefreshMode.ALL ).build() );

            assertThat( read( child ).path() ).isEqualTo( new NodePath( "/target/folder/child" ) );
            assertThat( nodeService.getByPath( new NodePath( "/target/folder/child" ) ) ).isNotNull();
            assertThat( nodeService.getByPath( child.path() ) ).isNull();
        } );
    }

    @Test
    void delete_and_create_again()
    {
        cached( () -> {
            final Node node = create( NodePath.ROOT, "node" );
            read( node );

            nodeService.delete( DeleteNodeParams.create().nodeId( node.id() ).refresh( RefreshMode.ALL ).build() );
            assertThatThrownBy( () -> read( node ) ).isInstanceOf( NodeNotFoundException.class );
            assertThat( nodeService.getByPath( node.path() ) ).isNull();

            final Node createdAgain = create( NodePath.ROOT, "node" );
            assertThat( nodeService.getByPath( node.path() ).id() ).isEqualTo( createdAgain.id() );
        } );
    }

    @Test
    void push_to_branch_where_node_was_missing()
    {
        cached( () -> {
            final Node node = create( NodePath.ROOT, "node" );
            assertThat( ctxOther().<Boolean>callWith( () -> nodeService.nodeExists( node.id() ) ) ).isFalse();

            nodeService.push( PushNodeParams.create().ids( NodeIds.from( node.id() ) ).target( WS_OTHER ).build() );

            assertThat( ctxOther().<Boolean>callWith( () -> nodeService.nodeExists( node.id() ) ) ).isTrue();
            assertThat( ctxOther().<Boolean>callWith( () -> nodeService.nodeExists( node.path() ) ) ).isTrue();
        } );
    }

    @Test
    void duplicate()
    {
        cached( () -> {
            final Node node = create( NodePath.ROOT, "node" );
            create( node.path(), "child" );
            read( node );

            final Node duplicated =
                nodeService.duplicate( DuplicateNodeParams.create().nodeId( node.id() ).refresh( RefreshMode.ALL ).build() ).getNode();

            assertThat( nodeService.getByPath( new NodePath( duplicated.path().toString() + "/child" ) ) ).isNotNull();
        } );
    }

    @Test
    void change_by_other_thread()
    {
        cached( () -> {
            final Node node = create( NodePath.ROOT, "node" );
            read( node );
            assertThat( nodeService.getByPath( new NodePath( "/late" ) ) ).isNull();

            inOtherThread( () -> {
                update( node, "a", "other" );
                create( NodePath.ROOT, "late" );
            } );

            assertThat( read( node ).data().getString( "a" ) ).isNull();
            assertThat( nodeService.getByPath( new NodePath( "/late" ) ) ).isNull();
            assertThat( NodeCache.<Node>uncached( () -> read( node ) ).data().getString( "a" ) ).isEqualTo( "other" );

            update( node, "b", "mine" );
            assertThat( read( node ).data().getString( "a" ) ).isEqualTo( "other" );
            assertThat( read( node ).data().getString( "b" ) ).isEqualTo( "mine" );
            assertThat( nodeService.getByPath( new NodePath( "/late" ) ) ).isNotNull();
        } );
    }

    @Test
    void deleted_branch()
    {
        final Branch branch = Branch.from( "temporary" );
        final Context branchContext = ContextBuilder.from( ctxDefault() ).branch( branch ).build();

        cached( () -> {
            final Node node = create( NodePath.ROOT, "node" );
            ctxDefaultAdmin().callWith( () -> repositoryService.createBranch( CreateBranchParams.from( branch ) ) );
            nodeService.push( PushNodeParams.create().ids( NodeIds.from( node.id() ) ).target( branch ).build() );
            branchContext.runWith( () -> read( node ) );

            ctxDefaultAdmin().callWith( () -> repositoryService.deleteBranch( DeleteBranchParams.from( branch ) ) );

            assertThatThrownBy( () -> branchContext.runWith( () -> read( node ) ) ).isInstanceOf( BranchNotFoundException.class );
        } );
    }

    private Node read( final Node node )
    {
        return nodeService.getById( node.id() );
    }

    private Node create( final NodePath parent, final String name )
    {
        return nodeService.create( CreateNodeParams.create().parent( parent ).name( name ).refresh( RefreshMode.ALL ).build() );
    }

    private void update( final Node node, final String name, final String value )
    {
        nodeService.update( UpdateNodeParams.create().id( node.id() ).editor( edit -> edit.data.setString( name, value ) ).build() );
    }

    private void inOtherThread( final Runnable runnable )
    {
        CompletableFuture.runAsync( () -> ctxDefault().runWith( runnable::run ) ).join();
    }

    private void cached( final Runnable runnable )
    {
        NodeCache.cached( testRepoId.toString(), () -> {
            runnable.run();
            return null;
        } );
    }
}
