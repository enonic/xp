package com.enonic.xp.repo.impl.node;

import java.time.Instant;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;

import org.elasticsearch.index.IndexNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.node.FindNodesByParentParams;
import com.enonic.xp.node.FindNodesByParentResult;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeIds;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodePaths;
import com.enonic.xp.node.NodeQuery;
import com.enonic.xp.node.Nodes;
import com.enonic.xp.repo.impl.binary.BinaryService;
import com.enonic.xp.repo.impl.index.IndexServiceInternal;
import com.enonic.xp.repo.impl.search.NodeSearchService;
import com.enonic.xp.repo.impl.search.result.SearchResult;
import com.enonic.xp.repo.impl.storage.NodeStorageService;
import com.enonic.xp.repository.BranchNotFoundException;
import com.enonic.xp.repository.RepositoryNotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NodeServiceImplReadTest
{
    private static final Context CONTEXT = ContextBuilder.create().repositoryId( "my-repo" ).branch( "my-branch" ).build();

    private static final NodeId ID = NodeId.from( "my-node" );

    private static final Node NODE =
        Node.create().id( ID ).name( "my-node" ).parentPath( NodePath.ROOT ).childOrder( ChildOrder.path() ).timestamp( Instant.EPOCH ).build();

    private static final NodeQuery QUERY = NodeQuery.create().parent( NODE.path() ).build();

    @Mock
    private IndexServiceInternal indexServiceInternal;

    @Mock
    private NodeStorageService storageService;

    @Mock
    private NodeSearchService searchService;

    @Mock
    private EventPublisher eventPublisher;

    @Mock
    private BinaryService binaryService;

    @Mock
    private BooleanSupplier rootExists;

    private NodeServiceImpl nodeService;

    @BeforeEach
    void setUp()
    {
        nodeService = new NodeServiceImpl( indexServiceInternal, storageService, searchService, eventPublisher, binaryService );
        lenient().when( storageService.existsAsync( eq( NodeId.ROOT ), any() ) ).thenReturn( rootExists );
        lenient().when( rootExists.getAsBoolean() ).thenReturn( true );
        lenient().when( storageService.isPathCached( eq( NODE.path() ), any() ) ).thenReturn( true );
        lenient().when( searchService.query( any( NodeQuery.class ), any(), any() ) ).thenReturn( SearchResult.create().hits( List.of() ).build() );
    }

    @Test
    void search_starts_after_branch_is_verified()
    {
        findByQuery();

        final InOrder inOrder = inOrder( storageService, searchService, rootExists );
        inOrder.verify( storageService ).existsAsync( eq( NodeId.ROOT ), any() );
        inOrder.verify( storageService ).get( eq( NODE.path() ), any() );
        inOrder.verify( rootExists ).getAsBoolean();
        inOrder.verify( searchService ).query( any( NodeQuery.class ), any(), any() );
    }

    @Test
    void parent_is_read_while_branch_is_verified()
    {
        findByParentPath();

        final InOrder inOrder = inOrder( storageService, searchService, rootExists );
        inOrder.verify( storageService ).existsAsync( eq( NodeId.ROOT ), any() );
        inOrder.verify( storageService ).get( eq( NODE.path() ), any() );
        inOrder.verify( rootExists ).getAsBoolean();
        inOrder.verify( searchService ).query( any( NodeQuery.class ), any(), any() );
    }

    @Test
    void parent_left_behind_in_removed_branch()
    {
        when( rootExists.getAsBoolean() ).thenReturn( false );
        when( storageService.get( eq( NODE.path() ), any() ) ).thenReturn( NODE );
        when( storageService.get( eq( ID ), any() ) ).thenReturn( NODE );

        assertThatThrownBy( this::findByQuery ).isInstanceOf( BranchNotFoundException.class );
        assertThatThrownBy( this::findByParentPath ).isInstanceOf( BranchNotFoundException.class );
        assertThatThrownBy( this::findByParentId ).isInstanceOf( BranchNotFoundException.class );
        verifyNoInteractions( searchService );
    }

    @Test
    void uncached_parent_path_is_not_searched_when_branch_is_missing()
    {
        when( storageService.isPathCached( eq( NODE.path() ), any() ) ).thenReturn( false );
        when( storageService.exists( eq( NodeId.ROOT ), any() ) ).thenReturn( false );

        assertThatThrownBy( this::findByQuery ).isInstanceOf( BranchNotFoundException.class );
        assertThatThrownBy( this::findByParentPath ).isInstanceOf( BranchNotFoundException.class );
        verify( storageService, never() ).get( any( NodePath.class ), any() );
        verifyNoInteractions( searchService );
    }

    @Test
    void missing_repository()
    {
        final IndexNotFoundException notFound = new IndexNotFoundException( "storage-my-repo" );
        when( rootExists.getAsBoolean() ).thenThrow( notFound );
        when( storageService.get( eq( ID ), any() ) ).thenThrow( notFound );

        assertThatThrownBy( this::findByQuery ).isInstanceOf( RepositoryNotFoundException.class );
        assertThatThrownBy( this::findByParentId ).isInstanceOf( RepositoryNotFoundException.class );
        verifyNoInteractions( searchService );
    }

    @Test
    void nodes_are_not_read_when_branch_is_missing()
    {
        when( storageService.exists( eq( NodeId.ROOT ), any() ) ).thenReturn( false );

        assertThatThrownBy( () -> CONTEXT.callWith( () -> nodeService.getByIds( NodeIds.from( ID ) ) ) ).isInstanceOf(
            BranchNotFoundException.class );
        verify( storageService, never() ).get( any( NodeIds.class ), any() );
    }

    @Test
    void cached_paths_are_read_while_branch_is_verified()
    {
        when( storageService.get( any( NodePaths.class ), any() ) ).thenReturn( Nodes.from( NODE ) );

        assertThat( getByPaths( NodePaths.from( NODE.path() ) ) ).containsExactly( NODE );

        final InOrder inOrder = inOrder( storageService, rootExists );
        inOrder.verify( storageService ).existsAsync( eq( NodeId.ROOT ), any() );
        inOrder.verify( storageService ).get( any( NodePaths.class ), any() );
        inOrder.verify( rootExists ).getAsBoolean();
    }

    @Test
    void cached_paths_in_removed_branch()
    {
        when( rootExists.getAsBoolean() ).thenReturn( false );
        when( storageService.get( any( NodePaths.class ), any() ) ).thenReturn( Nodes.from( NODE ) );

        assertThatThrownBy( () -> getByPaths( NodePaths.from( NODE.path() ) ) ).isInstanceOf( BranchNotFoundException.class );
    }

    @Test
    void uncached_path_is_not_searched_when_branch_is_missing()
    {
        when( storageService.exists( eq( NodeId.ROOT ), any() ) ).thenReturn( false );

        assertThatThrownBy( () -> getByPaths( NodePaths.from( NODE.path(), new NodePath( "/uncached" ) ) ) ).isInstanceOf(
            BranchNotFoundException.class );
        verify( storageService, never() ).get( any( NodePaths.class ), any() );
    }

    @Test
    void many_paths_are_read_after_branch_is_verified()
    {
        lenient().when( storageService.isPathCached( any(), any() ) ).thenReturn( true );
        when( storageService.exists( eq( NodeId.ROOT ), any() ) ).thenReturn( false );
        final NodePaths paths = IntStream.range( 0, 17 ).mapToObj( i -> new NodePath( "/p" + i ) ).collect( NodePaths.collector() );

        assertThatThrownBy( () -> getByPaths( paths ) ).isInstanceOf( BranchNotFoundException.class );
        verify( storageService, never() ).get( any( NodePaths.class ), any() );
    }

    @Test
    void failure_in_existing_branch()
    {
        final IllegalStateException failure = new IllegalStateException( "Blob record not found" );
        when( storageService.get( eq( ID ), any() ) ).thenThrow( failure );

        assertThatThrownBy( this::findByParentId ).isSameAs( failure );
    }

    @Test
    void children_are_sorted_by_child_order_of_parent()
    {
        when( storageService.get( eq( ID ), any() ) ).thenReturn( NODE );

        findByParentId();

        final ArgumentCaptor<NodeQuery> captor = ArgumentCaptor.captor();
        verify( searchService ).query( captor.capture(), any(), any() );
        assertThat( captor.getValue().getParent() ).isEqualTo( NODE.path() );
        assertThat( captor.getValue().getOrderBys() ).containsExactlyElementsOf( ChildOrder.path().getOrderExpressions() );
        verify( storageService, never() ).get( any( NodePath.class ), any() );
    }

    @Test
    void order_is_not_inherited_when_no_children_are_requested()
    {
        when( storageService.get( eq( ID ), any() ) ).thenReturn( NODE );

        CONTEXT.callWith( () -> nodeService.findByParent( FindNodesByParentParams.create().parentId( ID ).size( 0 ).build() ) );

        final ArgumentCaptor<NodeQuery> captor = ArgumentCaptor.captor();
        verify( searchService ).query( captor.capture(), any(), any() );
        assertThat( captor.getValue().getOrderBys() ).isEmpty();
    }

    @Test
    void children_of_missing_parent()
    {
        assertThat( findByParentId().getNodeIds() ).isEmpty();

        verify( searchService, never() ).query( any( NodeQuery.class ), any(), any() );
    }

    private Object findByQuery()
    {
        return CONTEXT.callWith( () -> nodeService.findByQuery( QUERY ) );
    }

    private Object findByParentPath()
    {
        return CONTEXT.callWith( () -> nodeService.findByParent( FindNodesByParentParams.create().parentPath( NODE.path() ).build() ) );
    }

    private FindNodesByParentResult findByParentId()
    {
        return CONTEXT.callWith( () -> nodeService.findByParent( FindNodesByParentParams.create().parentId( ID ).build() ) );
    }

    private Nodes getByPaths( final NodePaths paths )
    {
        return CONTEXT.callWith( () -> nodeService.getByPaths( paths ) );
    }
}
