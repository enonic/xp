package com.enonic.xp.repo.impl.storage.branch;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.branch.Branch;
import com.enonic.xp.node.NodeAlreadyExistAtPathException;
import com.enonic.xp.node.NodeCache;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodePaths;
import com.enonic.xp.node.NodeStorageException;
import com.enonic.xp.node.NodeVersionId;
import com.enonic.xp.node.NodeVersionKey;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.ReturnValues;
import com.enonic.xp.repo.impl.SearchPreference;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
        when( this.storageDao.refresh( any() ) ).thenReturn( true );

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
    void searched_paths_are_cached()
    {
        final InternalContext context = createContext();
        final NodePaths paths = NodePaths.from( "/a", "/b" );
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 2, createHit( "1", "/a" ), createHit( "2", "/b" ) ) );
        when( this.storageDao.getByIds( any() ) ).thenReturn( List.of( createResult( "1", "/a" ), createResult( "2", "/b" ) ) );

        this.branchService.getByPaths( paths, context );

        assertThat( this.branchService.getByPaths( paths, context ).values() )
            .extracting( NodeBranchEntry::getNodeId )
            .containsExactly( NodeId.from( "1" ), NodeId.from( "2" ) );
        verify( this.searchDao ).search( any() );
        verify( this.storageDao ).refresh( any() );
    }

    @Test
    void path_that_only_index_recognizes_is_not_cached()
    {
        final InternalContext context = createContext();
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 1, createHit( "1", "/i\u0307" ) ) );

        this.branchService.getByPaths( NodePaths.from( "/\u0130", "/b" ), context );

        assertThat( this.branchService.isPathCached( new NodePath( "/\u0130" ), context ) ).isFalse();
    }

    @Test
    void newer_cached_id_is_kept_after_search()
    {
        final InternalContext context = createContext();
        final NodePath path = new NodePath( "/a" );
        final Map<String, String> storage = stubStorage();
        storage.put( "2", "/a" );
        when( this.searchDao.search( any() ) ).thenAnswer( _ -> {
            this.branchService.store( createEntry( "2", path ), context );
            return createSearchResult( 1, createHit( "1", "/a" ) );
        } );

        this.branchService.getByPaths( NodePaths.from( "/a", "/b" ), context );

        assertThat( this.branchService.get( path, context ).getNodeId() ).isEqualTo( NodeId.from( "2" ) );
        verify( this.searchDao ).search( any() );
    }

    @Test
    void root_is_read_by_id_with_cached_paths()
    {
        final InternalContext context = createContext();
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );
        when( this.storageDao.getByIds( any() ) ).thenReturn(
            List.of( createResult( NodeId.ROOT.toString(), "/" ), createResult( "1", "/a" ) ) );

        assertThat( this.branchService.getByPaths( NodePaths.from( "/", "/a" ), context ).values() )
            .extracting( NodeBranchEntry::getNodeId )
            .containsExactly( NodeId.ROOT, NodeId.from( "1" ) );
        verifyNoInteractions( this.searchDao );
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
    void path_found_by_search_is_cached()
    {
        final InternalContext context = createContext();
        final NodePath path = new NodePath( "/a" );
        stubStorage().put( "1", "/a" );
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 1, createHit( "1", "/a" ) ) );

        assertThat( this.branchService.get( path, context ).getNodeId() ).isEqualTo( NodeId.from( "1" ) );
        assertThat( this.branchService.get( path, context ).getNodeId() ).isEqualTo( NodeId.from( "1" ) );
        verify( this.searchDao, times( 1 ) ).search( any() );
    }

    @Test
    void path_is_cached_after_store()
    {
        final InternalContext context = createContext();
        final NodePath path = new NodePath( "/a" );

        assertThat( this.branchService.isPathCached( NodePath.ROOT, context ) ).isTrue();
        assertThat( this.branchService.isPathCached( path, context ) ).isFalse();
        this.branchService.store( createEntry( "1", path ), context );
        assertThat( this.branchService.isPathCached( path, context ) ).isTrue();
        verifyNoInteractions( this.searchDao );
    }

    @Test
    void store_when_other_node_is_at_path()
    {
        final InternalContext context = createContext();
        final Map<String, String> stored = stubStorage();
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );

        assertThatThrownBy( () -> this.branchService.store( createEntry( "2", new NodePath( "/a" ) ), context ) ).isInstanceOf(
            NodeAlreadyExistAtPathException.class );
        assertThat( stored ).containsOnlyKeys( "1" );
    }

    @Test
    void store_when_cached_node_was_removed()
    {
        final InternalContext context = createContext();
        final Map<String, String> stored = stubStorage();
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );
        stored.remove( "1" );

        this.branchService.store( createEntry( "2", new NodePath( "/a" ) ), context );

        assertThat( this.branchService.get( new NodePath( "/a" ), context ).getNodeId() ).isEqualTo( NodeId.from( "2" ) );
    }

    @Test
    void store_when_cached_node_was_moved()
    {
        final InternalContext context = createContext();
        final Map<String, String> stored = stubStorage();
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );
        stored.put( "1", "/moved" );

        this.branchService.store( createEntry( "2", new NodePath( "/a" ) ), context );

        assertThat( this.branchService.get( new NodePath( "/a" ), context ).getNodeId() ).isEqualTo( NodeId.from( "2" ) );
    }

    @Test
    void store_when_cached_node_was_replaced_by_other_node()
    {
        final InternalContext context = createContext();
        final Map<String, String> stored = stubStorage();
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );
        stored.remove( "1" );
        stored.put( "2", "/a" );
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 1, createHit( "2", "/a" ) ) );

        assertThatThrownBy( () -> this.branchService.store( createEntry( "3", new NodePath( "/a" ) ), context ) ).isInstanceOf(
            NodeAlreadyExistAtPathException.class );
        assertThat( stored ).containsOnlyKeys( "2" );
    }

    @Test
    void store_when_search_result_is_incomplete()
    {
        final InternalContext context = createContext();
        final Map<String, String> stored = stubStorage();
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );
        stored.remove( "1" );
        when( this.searchDao.search( any() ) ).thenReturn( SearchResult.create().hits( List.of() ).complete( false ).build() );

        assertThatThrownBy( () -> this.branchService.store( createEntry( "2", new NodePath( "/a" ) ), context ) ).isInstanceOf(
            NodeStorageException.class );
        assertThat( stored ).isEmpty();
    }

    @Test
    void store_when_refresh_did_not_succeed()
    {
        final InternalContext context = createContext();
        final Map<String, String> stored = stubStorage();
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );
        stored.remove( "1" );
        when( this.storageDao.refresh( any() ) ).thenReturn( false );
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 0 ) );

        assertThatThrownBy( () -> this.branchService.store( createEntry( "2", new NodePath( "/a" ) ), context ) ).isInstanceOf(
            NodeStorageException.class );
        assertThat( stored ).isEmpty();
    }

    @Test
    void store_of_node_that_replaced_cached_node()
    {
        final InternalContext context = createContext();
        final Map<String, String> stored = stubStorage();
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );
        stored.remove( "1" );
        stored.put( "2", "/a" );
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 1, createHit( "2", "/a" ) ) );

        assertDoesNotThrow( () -> this.branchService.store( createEntry( "2", new NodePath( "/a" ) ), context ) );
    }

    @RepeatedTest(20)
    void simultaneous_stores_at_same_path_have_one_winner()
        throws Exception
    {
        final Map<String, String> stored = stubStorage();
        final CyclicBarrier start = new CyclicBarrier( 2 );

        try (ExecutorService executor = Executors.newFixedThreadPool( 2 ))
        {
            final Future<Boolean> first = executor.submit( tryStore( "1", start ) );
            final Future<Boolean> second = executor.submit( tryStore( "2", start ) );

            assertThat( List.of( first.get(), second.get() ) ).containsExactlyInAnyOrder( true, false );
        }
        assertThat( stored ).hasSize( 1 );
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

    @Test
    void lookups_are_repeated_without_cache()
    {
        final InternalContext context = createContext();
        when( this.storageDao.getById( any() ) ).thenReturn( createResult( "1", "/a" ) );

        this.branchService.get( NodeId.from( "1" ), context );
        this.branchService.get( NodeId.from( "1" ), context );

        verify( this.storageDao, times( 2 ) ).getById( any() );
    }

    @Test
    void cached_node_is_looked_up_once()
    {
        final InternalContext context = createContext();
        when( this.storageDao.getById( any() ) ).thenReturn( createResult( "1", "/a" ) );
        this.branchService.store( createEntry( "1", new NodePath( "/a" ) ), context );

        cached( () -> {
            assertThat( this.branchService.get( NodeId.from( "1" ), context ).getNodePath() ).isEqualTo( new NodePath( "/a" ) );
            assertThat( this.branchService.get( new NodePath( "/a" ), context ).getNodeId() ).isEqualTo( NodeId.from( "1" ) );
            assertThat( this.branchService.get( List.of( NodeId.from( "1" ) ), context ).getSize() ).isEqualTo( 1 );
            assertThat( this.branchService.getByPaths( NodePaths.from( "/a" ), context ) ).hasSize( 1 );
        } );

        verify( this.storageDao ).getById( any() );
        verifyNoInteractions( this.searchDao );
    }

    @Test
    void only_unknown_nodes_are_requested_and_order_is_kept()
    {
        final InternalContext context = createContext();
        when( this.storageDao.getById( any() ) ).thenReturn( createResult( "2", "/b" ) );
        when( this.storageDao.getByIds( any() ) ).thenReturn( List.of( createResult( "1", "/a" ), createResult( "3", "/c" ) ) );

        cached( () -> {
            this.branchService.get( NodeId.from( "2" ), context );
            assertThat( this.branchService.get( List.of( NodeId.from( "1" ), NodeId.from( "2" ), NodeId.from( "3" ) ), context ) ).extracting(
                NodeBranchEntry::getNodeId ).containsExactly( NodeId.from( "1" ), NodeId.from( "2" ), NodeId.from( "3" ) );
        } );

        final ArgumentCaptor<GetByIdsRequest> captor = ArgumentCaptor.captor();
        verify( this.storageDao ).getByIds( captor.capture() );
        assertThat( captor.getValue().getRequests() ).extracting( GetByIdRequest::getRouting ).containsExactly( "1", "3" );
    }

    @Test
    void cached_branch_is_checked_once()
    {
        final InternalContext context = createContext();
        when( this.storageDao.getByIdAsync( any() ) ).thenReturn( () -> createResult( NodeId.ROOT.toString(), "/" ) );

        cached( () -> {
            assertThat( this.branchService.exists( NodeId.ROOT, context ) ).isTrue();
            assertThat( this.branchService.exists( NodeId.ROOT, context ) ).isTrue();
            verify( this.storageDao ).getByIdAsync( any() );

            this.branchService.delete( List.of( createEntry( NodeId.ROOT.toString(), NodePath.ROOT ) ), context );
            when( this.storageDao.getByIdAsync( any() ) ).thenReturn( GetResult::empty );
            assertThat( this.branchService.exists( NodeId.ROOT, context ) ).isFalse();
            assertThat( this.branchService.exists( NodeId.ROOT, context ) ).isFalse();
        } );

        verify( this.storageDao, times( 3 ) ).getByIdAsync( any() );
    }

    @Test
    void missing_node_is_looked_up_once()
    {
        final InternalContext context = createContext();
        when( this.storageDao.getById( any() ) ).thenReturn( GetResult.empty() );
        when( this.storageDao.getByIds( any() ) ).thenReturn( List.of( GetResult.empty() ) );

        cached( () -> {
            assertThat( this.branchService.get( NodeId.from( "1" ), context ) ).isNull();
            assertThat( this.branchService.get( NodeId.from( "1" ), context ) ).isNull();
            assertThat( this.branchService.get( List.of( NodeId.from( "2" ) ), context ).getSize() ).isZero();
            assertThat( this.branchService.get( NodeId.from( "2" ), context ) ).isNull();
        } );

        verify( this.storageDao ).getById( any() );
    }

    @Test
    void missing_path_is_searched_once()
    {
        final InternalContext context = createContext();
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 0 ) );

        cached( () -> {
            assertThat( this.branchService.get( new NodePath( "/a" ), context ) ).isNull();
            assertThat( this.branchService.get( new NodePath( "/a" ), context ) ).isNull();
            verify( this.searchDao ).search( any() );

            assertThat( this.branchService.getByPaths( NodePaths.from( "/a", "/b", "/c" ), context ) ).isEmpty();
            assertThat( this.branchService.getByPaths( NodePaths.from( "/a", "/b", "/c" ), context ) ).isEmpty();
        } );

        verify( this.searchDao, times( 2 ) ).search( any() );
        verify( this.storageDao, times( 2 ) ).refresh( any() );
    }

    @Test
    void path_is_not_missing_when_refresh_did_not_succeed()
    {
        when( this.storageDao.refresh( any() ) ).thenReturn( false );
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 0 ) );

        assertPathsAreSearchedAgain();
    }

    @Test
    void path_is_not_missing_when_search_is_incomplete()
    {
        when( this.searchDao.search( any() ) ).thenReturn( SearchResult.create().hits( List.of() ).complete( false ).build() );

        assertPathsAreSearchedAgain();
    }

    private void assertPathsAreSearchedAgain()
    {
        final InternalContext context = createContext();
        cached( () -> {
            this.branchService.get( new NodePath( "/a" ), context );
            this.branchService.get( new NodePath( "/a" ), context );
            this.branchService.getByPaths( NodePaths.from( "/b", "/c" ), context );
            this.branchService.getByPaths( NodePaths.from( "/b", "/c" ), context );
        } );
        verify( this.searchDao, times( 4 ) ).search( any() );
    }

    @Test
    void stored_node_is_looked_up_again()
    {
        final InternalContext context = createContext();
        when( this.storageDao.getById( any() ) ).thenReturn( createResult( "1", "/a" ), createResult( "1", "/b" ), createResult( "1", "/c" ) );

        cached( () -> {
            this.branchService.get( NodeId.from( "1" ), context );
            this.branchService.store( createEntry( "1", new NodePath( "/b" ) ), context );
            assertThat( this.branchService.get( NodeId.from( "1" ), context ).getNodePath() ).isEqualTo( new NodePath( "/b" ) );
            this.branchService.push( createEntry( "1", new NodePath( "/c" ) ), context );
            assertThat( this.branchService.get( NodeId.from( "1" ), context ).getNodePath() ).isEqualTo( new NodePath( "/c" ) );
        } );
    }

    @Test
    void node_is_looked_up_again_after_failed_store()
    {
        final InternalContext context = createContext();
        when( this.storageDao.getById( any() ) ).thenReturn( createResult( "1", "/a" ), createResult( "1", "/b" ) );
        when( this.storageDao.store( any( StoreRequest.class ) ) ).thenThrow( new NodeStorageException( "failed" ) );

        cached( () -> {
            this.branchService.get( NodeId.from( "1" ), context );
            assertThatThrownBy( () -> this.branchService.store( createEntry( "1", new NodePath( "/b" ) ), context ) ).isInstanceOf(
                NodeStorageException.class );
            assertThat( this.branchService.get( NodeId.from( "1" ), context ).getNodePath() ).isEqualTo( new NodePath( "/b" ) );
        } );
    }

    @Test
    void deleted_node_is_looked_up_again()
    {
        final InternalContext context = createContext();
        when( this.storageDao.getById( any() ) ).thenReturn( createResult( "1", "/a" ), GetResult.empty() );

        cached( () -> {
            final NodeBranchEntry entry = this.branchService.get( NodeId.from( "1" ), context );
            this.branchService.delete( List.of( entry ), context );
            assertThat( this.branchService.get( NodeId.from( "1" ), context ) ).isNull();
        } );
    }

    @Test
    void missing_path_is_searched_again_after_any_store_in_branch()
    {
        final InternalContext context = createContext();
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 0 ), createSearchResult( 1, createHit( "1", "/i\u0307" ) ) );

        cached( () -> {
            assertThat( this.branchService.get( new NodePath( "/\u0130" ), context ) ).isNull();
            this.branchService.store( createEntry( "1", new NodePath( "/i\u0307" ) ), context );
            assertThat( this.branchService.get( new NodePath( "/\u0130" ), context ).getNodeId() ).isEqualTo( NodeId.from( "1" ) );
        } );
    }

    @Test
    void branches_and_repositories_are_cached_separately()
    {
        final InternalContext context = createContext();
        when( this.storageDao.getById( any() ) ).thenReturn( createResult( "1", "/a" ) );

        NodeCache.cached( "**", () -> {
            this.branchService.get( NodeId.from( "1" ), context );
            this.branchService.get( NodeId.from( "1" ), InternalContext.create( context ).branch( Branch.from( "other" ) ).build() );
            this.branchService.get( NodeId.from( "1" ),
                                    InternalContext.create( context ).repositoryId( RepositoryId.from( "other" ) ).build() );
            return null;
        } );

        verify( this.storageDao, times( 3 ) ).getById( any() );
    }

    @Test
    void primary_lookup_reads_current_data()
    {
        final InternalContext context = createContext();
        final InternalContext primary = InternalContext.create( context ).searchPreference( SearchPreference.PRIMARY ).build();
        when( this.storageDao.getById( any() ) ).thenReturn( createResult( "1", "/a" ) );

        cached( () -> {
            this.branchService.get( NodeId.from( "1" ), primary );
            this.branchService.get( NodeId.from( "1" ), context );
            this.branchService.get( NodeId.from( "1" ), primary );
        } );

        verify( this.storageDao, times( 3 ) ).getById( any() );
    }

    @Test
    void cached_lookups_are_forgotten_when_paths_are_evicted()
    {
        final InternalContext context = createContext();
        when( this.storageDao.getById( any() ) ).thenReturn( createResult( "1", "/a" ) );

        cached( () -> {
            this.branchService.get( NodeId.from( "1" ), context );
            this.branchService.evictAllPaths();
            this.branchService.get( NodeId.from( "1" ), context );
        } );

        verify( this.storageDao, times( 2 ) ).getById( any() );
    }

    private static void cached( final Runnable runnable )
    {
        NodeCache.cached( "my-repo", () -> {
            runnable.run();
            return null;
        } );
    }

    private Callable<Boolean> tryStore( final String nodeId, final CyclicBarrier start )
    {
        return () -> {
            start.await( 10, TimeUnit.SECONDS );
            try
            {
                this.branchService.store( createEntry( nodeId, new NodePath( "/a" ) ), createContext() );
                return true;
            }
            catch ( NodeAlreadyExistAtPathException e )
            {
                return false;
            }
        };
    }

    private Map<String, String> stubStorage()
    {
        final Map<String, String> stored = new ConcurrentHashMap<>();
        when( this.searchDao.search( any() ) ).thenReturn( createSearchResult( 0 ) );
        when( this.storageDao.getById( any() ) ).thenAnswer( invocation -> {
            final String nodeId = invocation.<GetByIdRequest>getArgument( 0 ).getRouting();
            final String path = stored.get( nodeId );
            return path == null ? GetResult.empty() : createResult( nodeId, path );
        } );
        when( this.storageDao.store( any( StoreRequest.class ) ) ).thenAnswer( invocation -> {
            final StoreRequest request = invocation.getArgument( 0 );
            stored.put( request.getRouting(), "/a" );
            return request.getId();
        } );
        return stored;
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
