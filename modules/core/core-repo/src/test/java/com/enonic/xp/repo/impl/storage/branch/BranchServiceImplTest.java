package com.enonic.xp.repo.impl.storage.branch;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.branch.Branch;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodePaths;
import com.enonic.xp.node.NodeVersionId;
import com.enonic.xp.node.NodeVersionKey;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.ReturnValues;
import com.enonic.xp.repo.impl.branch.storage.BranchIndexPath;
import com.enonic.xp.repo.impl.branch.storage.BranchServiceImpl;
import com.enonic.xp.repo.impl.search.SearchDao;
import com.enonic.xp.repo.impl.search.SearchRequest;
import com.enonic.xp.repo.impl.search.result.SearchHit;
import com.enonic.xp.repo.impl.search.result.SearchResult;
import com.enonic.xp.repo.impl.storage.GetByIdRequest;
import com.enonic.xp.repo.impl.storage.GetByIdsRequest;
import com.enonic.xp.repo.impl.storage.GetResult;
import com.enonic.xp.repo.impl.storage.StorageDao;
import com.enonic.xp.repo.impl.storage.StoreRequest;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BranchServiceImplTest
{
    private BranchServiceImpl branchService;

    private StorageDao storageDao;

    private SearchDao searchDao;

    @BeforeEach
    void setup()
    {
        this.storageDao = mock( StorageDao.class );
        this.searchDao = mock( SearchDao.class );

        this.branchService = new BranchServiceImpl( storageDao, searchDao );
    }

    @Test
    void path_fetched_from_cache_after_stored()
    {
        final InternalContext context = InternalContext.create()
            .branch( Branch.from( "my-branch" ) )
            .repositoryId( RepositoryId.from( "my-repo" ) )
            .principalsKeys( AuthenticationInfo.unAuthenticated().getPrincipals() )
            .build();

        final NodePath path = new NodePath( "/fisk" );

        when( this.storageDao.store( isA( StoreRequest.class ) ) ).thenReturn( "123_my-branch" );

        this.branchService.store( NodeBranchEntry.create()
                                      .nodeId( NodeId.from( "123" ) )
                                      .nodePath( path )
                                      .nodeVersionId( NodeVersionId.from( "nodeversionid" ) )
                                      .nodeVersionKey( NodeVersionKey.create()
                                                           .nodeBlobKey( BlobKey.from( "nodeBlobKey" ) )
                                                           .indexConfigBlobKey( BlobKey.from( "indexConfigBlobKey" ) )
                                                           .accessControlBlobKey( BlobKey.from( "accessControlBlobKey" ) )
                                                           .build() )
                                      .timestamp( Instant.now() )
                                      .build(), context );

        when( this.storageDao.getById( isA( GetByIdRequest.class ) ) )
            .thenReturn( GetResult.create()
                             .id( "123_my-branch" )
                             .resultFieldValues( ReturnValues.create()
                                                     .add( BranchIndexPath.PATH.getPath(), "/fisk" )
                                                     .add( BranchIndexPath.STATE.getPath(), "default" )
                                                     .add( BranchIndexPath.VERSION_ID.getPath(), "nodeversionid" )
                                                     .add( BranchIndexPath.NODE_BLOB_KEY.getPath(), "nodeBlobKey" )
                                                     .add( BranchIndexPath.INDEX_CONFIG_BLOB_KEY.getPath(), "indexConfigBlobKey" )
                                                     .add( BranchIndexPath.ACCESS_CONTROL_BLOB_KEY.getPath(), "accessControlBlobKey" )
                                                     .add( BranchIndexPath.NODE_ID.getPath(), "123" )
                                                     .add( BranchIndexPath.TIMESTAMP.getPath(), Instant.now().toString() )
                                                     .build() )
                             .build() );

        when( this.searchDao.search( isA( SearchRequest.class ) ) ).thenReturn( SearchResult.create().hits( List.of() ).build() );

        final NodeBranchEntry fetchEntry = this.branchService.get( path, context );

        assertNotNull( fetchEntry );
    }

    @Test
    void same_path_is_read_concurrently()
        throws Exception
    {
        final InternalContext context = createContext();
        final NodePath path = new NodePath( "/fisk" );
        this.branchService.store( createEntry( "123", path ), context );

        final CyclicBarrier bothReading = new CyclicBarrier( 2 );
        when( this.storageDao.getById( isA( GetByIdRequest.class ) ) ).thenAnswer( invocation -> {
            bothReading.await( 10, TimeUnit.SECONDS );
            return createResult( "123", "/fisk" );
        } );

        try (ExecutorService executor = Executors.newFixedThreadPool( 2 ))
        {
            final Future<NodeBranchEntry> first = executor.submit( () -> this.branchService.get( path, context ) );
            final Future<NodeBranchEntry> second = executor.submit( () -> this.branchService.get( path, context ) );

            assertThat( first.get().getNodeId() ).isEqualTo( NodeId.from( "123" ) );
            assertThat( second.get().getNodeId() ).isEqualTo( NodeId.from( "123" ) );
        }
    }

    @Test
    void cached_path_of_moved_node_is_searched_again()
    {
        final InternalContext context = createContext();
        final NodePath path = new NodePath( "/fisk" );
        this.branchService.store( createEntry( "123", path ), context );

        when( this.storageDao.getById( isA( GetByIdRequest.class ) ) ).thenReturn( createResult( "123", "/moved" ) );
        when( this.searchDao.search( isA( SearchRequest.class ) ) ).thenReturn( SearchResult.create()
                                                                                    .hits( List.of( SearchHit.create()
                                                                                                        .id( "456_my-branch" )
                                                                                                        .returnValues( createValues( "456",
                                                                                                                                     "/fisk" ) )
                                                                                                        .build() ) )
                                                                                    .totalHits( 1 )
                                                                                    .build() );

        assertThat( this.branchService.get( path, context ).getNodeId() ).isEqualTo( NodeId.from( "456" ) );
    }

    @Test
    void cached_path_of_deleted_node_is_not_found()
    {
        final InternalContext context = createContext();
        final NodePath path = new NodePath( "/fisk" );
        this.branchService.store( createEntry( "123", path ), context );

        when( this.storageDao.getById( isA( GetByIdRequest.class ) ) ).thenReturn( GetResult.empty() );
        when( this.searchDao.search( isA( SearchRequest.class ) ) ).thenReturn( SearchResult.create().hits( List.of() ).build() );

        assertThat( this.branchService.get( path, context ) ).isNull();
        verify( this.storageDao ).refresh( any() );
    }

    @Test
    void cached_paths_are_read_in_one_request()
    {
        final InternalContext context = createContext();
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );
        this.branchService.store( createEntry( "2", new NodePath( "/b" ) ), context );
        when( this.storageDao.getByIds( any() ) ).thenReturn( List.of( createResult( "1", "/a" ), createResult( "2", "/b" ) ) );

        assertThat( this.branchService.getByPaths( NodePaths.from( "/a", "/b" ), context ).values() )
            .extracting( NodeBranchEntry::getNodeId )
            .containsExactly( NodeId.from( "1" ), NodeId.from( "2" ) );
        verify( this.storageDao ).getByIds( any() );
        verifyNoInteractions( this.searchDao );
    }

    @Test
    void wait_for_cached_path_is_limited()
    {
        final InternalContext context = createContext();
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );
        when( this.storageDao.getByIds( any() ) ).thenReturn( List.of( createResult( "1", "/a" ) ) );

        this.branchService.getByPaths( NodePaths.from( "/a" ), context );

        final ArgumentCaptor<GetByIdsRequest> captor = ArgumentCaptor.captor();
        verify( this.storageDao ).getByIds( captor.capture() );
        assertThat( captor.getValue().getTimeout() ).hasValue( 5 );
    }

    @Test
    void many_cached_paths_are_read_in_batches()
    {
        final InternalContext context = createContext();
        final List<String> ids = IntStream.range( 0, 1001 ).mapToObj( String::valueOf ).toList();
        ids.forEach( id -> this.branchService.store( createEntry( id, new NodePath( "/" + id ) ), context ) );
        when( this.storageDao.getByIds( any() ) ).thenAnswer( invocation -> invocation.<GetByIdsRequest>getArgument( 0 )
            .getRequests()
            .stream()
            .map( GetByIdRequest::getRouting )
            .map( id -> createResult( id, "/" + id ) )
            .toList() );

        final NodePaths paths = ids.stream().map( id -> new NodePath( "/" + id ) ).collect( NodePaths.collector() );
        assertThat( this.branchService.getByPaths( paths, context ).keySet() ).containsExactlyElementsOf( paths );

        final ArgumentCaptor<GetByIdsRequest> captor = ArgumentCaptor.captor();
        verify( this.storageDao, times( 2 ) ).getByIds( captor.capture() );
        assertThat( captor.getAllValues() ).extracting( request -> request.getRequests().size() ).containsExactly( 1000, 1 );
        verifyNoInteractions( this.searchDao );
    }

    @Test
    void unknown_paths_are_searched_together()
    {
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 1, createHit( "1", "/a" ) ) );

        assertThat( this.branchService.getByPaths( NodePaths.from( "/a", "/b" ), createContext() ).values() )
            .extracting( NodeBranchEntry::getNodeId )
            .containsExactly( NodeId.from( "1" ) );
        verify( this.storageDao ).refresh( any() );

        final ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.captor();
        verify( this.searchDao ).search( captor.capture() );
        assertThat( captor.getValue().getQuery().getSize() ).isEqualTo( 2 );
    }

    @Test
    void all_entries_are_read_when_nodes_share_path()
    {
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 3, createHit( "1", "/a" ), createHit( "2", "/a" ) ),
                                                           createSearchResult( 3, createHit( "1", "/a" ), createHit( "2", "/a" ),
                                                                               createHit( "3", "/b" ) ) );

        assertThat( this.branchService.getByPaths( NodePaths.from( "/a", "/b" ), createContext() ).values() )
            .extracting( NodeBranchEntry::getNodeId )
            .contains( NodeId.from( "3" ) );
    }

    @Test
    void entry_belongs_to_path_that_index_matched()
    {
        when( this.searchDao.search( any() ) ).thenReturn(
            createSearchResult( 2, createHit( "1", "/\u0130" ), createHit( "2", "/B" ) ) );

        final Map<NodePath, NodeBranchEntry> entries =
            this.branchService.getByPaths( NodePaths.from( "/i", "/b", "/c" ), createContext() );

        assertThat( entries ).hasSize( 2 );
        assertThat( entries.get( new NodePath( "/i" ) ).getNodeId() ).isEqualTo( NodeId.from( "1" ) );
        assertThat( entries.get( new NodePath( "/b" ) ).getNodeId() ).isEqualTo( NodeId.from( "2" ) );
    }

    @Test
    void outdated_cached_path_is_replaced()
    {
        final InternalContext context = createContext();
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );
        when( this.storageDao.getByIds( any() ) ).thenReturn( List.of( createResult( "1", "/moved" ) ) );
        when( this.storageDao.getById( any() ) ).thenReturn( createResult( "1", "/moved" ) );
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 1, createHit( "2", "/a" ) ),
                                                           createSearchResult( 0 ) );

        assertThat( this.branchService.getByPaths( NodePaths.from( "/a", "/b", "/c" ), context ).values() )
            .extracting( NodeBranchEntry::getNodeId )
            .containsExactly( NodeId.from( "2" ) );
        assertDoesNotThrow( () -> this.branchService.store( createEntry( "2", new NodePath( "/a" ) ), context ) );
    }

    @Test
    void cached_paths_of_swapped_nodes_are_replaced()
    {
        final InternalContext context = createContext();
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );
        this.branchService.store( createEntry( "2", new NodePath( "/b" ) ), context );
        when( this.storageDao.getByIds( any() ) ).thenReturn( List.of( createResult( "1", "/b" ), createResult( "2", "/a" ) ) );
        when( this.storageDao.getById( any() ) ).thenReturn( createResult( "1", "/b" ), createResult( "1", "/b" ),
                                                             createResult( "2", "/a" ), createResult( "2", "/a" ) );
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 1, createHit( "2", "/a" ) ),
                                                           createSearchResult( 1, createHit( "1", "/b" ) ) );

        assertThat( this.branchService.getByPaths( NodePaths.from( "/a", "/b" ), context ).values() )
            .extracting( NodeBranchEntry::getNodeId )
            .containsExactly( NodeId.from( "2" ), NodeId.from( "1" ) );
        assertDoesNotThrow( () -> this.branchService.store( createEntry( "2", new NodePath( "/a" ) ), context ) );
        assertDoesNotThrow( () -> this.branchService.store( createEntry( "1", new NodePath( "/b" ) ), context ) );
    }

    @Test
    void no_paths()
    {
        assertThat( this.branchService.getByPaths( NodePaths.empty(), createContext() ) ).isEmpty();

        verifyNoInteractions( this.storageDao, this.searchDao );
    }

    @Test
    void paths_being_stored_are_found()
        throws Exception
    {
        final InternalContext context = createContext();
        final NodePaths paths = NodePaths.from( "/a", "/b" );
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 0 ) );
        when( this.storageDao.getByIds( any() ) ).thenReturn( List.of( createResult( "1", "/a" ) ) );

        final FutureTask<Map<NodePath, NodeBranchEntry>> lookup = new FutureTask<>( () -> this.branchService.getByPaths( paths, context ) );
        final Thread lookupThread = new Thread( lookup );
        when( this.storageDao.store( any( StoreRequest.class ) ) ).thenAnswer( _ -> {
            lookupThread.start();
            while ( lookupThread.getState() != Thread.State.BLOCKED && lookupThread.isAlive() )
            {
                Thread.onSpinWait();
            }
            return "1_my-branch";
        } );

        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );

        assertThat( lookup.get( 10, TimeUnit.SECONDS ).values() )
            .extracting( NodeBranchEntry::getNodeId )
            .containsExactly( NodeId.from( "1" ) );
    }

    private static SearchResult createSearchResult( final long totalHits, final SearchHit... hits )
    {
        return SearchResult.create().hits( List.of( hits ) ).totalHits( totalHits ).build();
    }

    private static SearchHit createHit( final String id, final String path )
    {
        return SearchHit.create().id( id + "_my-branch" ).returnValues( createValues( id, path ) ).build();
    }

    private static InternalContext createContext()
    {
        return InternalContext.create()
            .branch( Branch.from( "my-branch" ) )
            .repositoryId( RepositoryId.from( "my-repo" ) )
            .principalsKeys( AuthenticationInfo.unAuthenticated().getPrincipals() )
            .build();
    }

    private static NodeBranchEntry createEntry( final String id, final NodePath path )
    {
        return NodeBranchEntry.create()
            .nodeId( NodeId.from( id ) )
            .nodePath( path )
            .nodeVersionId( NodeVersionId.from( "nodeversionid" ) )
            .nodeVersionKey( NodeVersionKey.create()
                                 .nodeBlobKey( BlobKey.from( "nodeBlobKey" ) )
                                 .indexConfigBlobKey( BlobKey.from( "indexConfigBlobKey" ) )
                                 .accessControlBlobKey( BlobKey.from( "accessControlBlobKey" ) )
                                 .build() )
            .timestamp( Instant.now() )
            .build();
    }

    private static GetResult createResult( final String id, final String path )
    {
        return GetResult.create().id( id + "_my-branch" ).resultFieldValues( createValues( id, path ) ).build();
    }

    private static ReturnValues createValues( final String id, final String path )
    {
        return ReturnValues.create()
            .add( BranchIndexPath.PATH.getPath(), path )
            .add( BranchIndexPath.VERSION_ID.getPath(), "nodeversionid" )
            .add( BranchIndexPath.NODE_BLOB_KEY.getPath(), "nodeBlobKey" )
            .add( BranchIndexPath.INDEX_CONFIG_BLOB_KEY.getPath(), "indexConfigBlobKey" )
            .add( BranchIndexPath.ACCESS_CONTROL_BLOB_KEY.getPath(), "accessControlBlobKey" )
            .add( BranchIndexPath.NODE_ID.getPath(), id )
            .add( BranchIndexPath.TIMESTAMP.getPath(), Instant.now().toString() )
            .build();
    }
}
