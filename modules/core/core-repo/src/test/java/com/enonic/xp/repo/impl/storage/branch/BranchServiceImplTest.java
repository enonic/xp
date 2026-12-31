package com.enonic.xp.repo.impl.storage.branch;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.branch.Branch;
import com.enonic.xp.node.NodeAlreadyExistAtPathException;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeVersionId;
import com.enonic.xp.node.NodeVersionKey;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.ReturnValues;
import com.enonic.xp.repo.impl.branch.storage.BranchIndexPath;
import com.enonic.xp.repo.impl.branch.storage.BranchServiceImpl;
import com.enonic.xp.repo.impl.search.SearchDao;
import com.enonic.xp.repo.impl.search.result.SearchHit;
import com.enonic.xp.repo.impl.search.result.SearchResult;
import com.enonic.xp.repo.impl.storage.GetByIdRequest;
import com.enonic.xp.repo.impl.storage.GetResult;
import com.enonic.xp.repo.impl.storage.StorageDao;
import com.enonic.xp.repo.impl.storage.StoreRequest;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BranchServiceImplTest
{
    private static final NodePath PATH = new NodePath( "/fisk" );

    private static final NodePath OTHER_PATH = new NodePath( "/other" );

    private static final InternalContext CONTEXT = InternalContext.create()
        .branch( Branch.from( "my-branch" ) )
        .repositoryId( RepositoryId.from( "my-repo" ) )
        .principalsKeys( AuthenticationInfo.unAuthenticated().getPrincipals() )
        .build();

    private final Map<String, NodePath> stored = new ConcurrentHashMap<>();

    private BranchServiceImpl branchService;

    private StorageDao storageDao;

    private SearchDao searchDao;

    @BeforeEach
    void setup()
    {
        this.storageDao = mock( StorageDao.class );
        this.searchDao = mock( SearchDao.class );

        when( this.storageDao.getById( any( GetByIdRequest.class ) ) ).thenAnswer( invocation -> getStored( invocation.getArgument( 0 ) ) );
        when( this.storageDao.store( any( StoreRequest.class ) ) ).thenAnswer( invocation -> {
            final StoreRequest request = invocation.getArgument( 0 );
            this.stored.put( request.getRouting(), PATH );
            return request.getId();
        } );
        when( this.searchDao.search( any() ) ).thenReturn( SearchResult.create().hits( List.of() ).build() );

        this.branchService = new BranchServiceImpl( storageDao, searchDao );
    }

    @Test
    void path_fetched_from_cache_after_stored()
    {
        store( "123" );

        assertThat( this.branchService.get( PATH, CONTEXT ).getNodeId() ).isEqualTo( NodeId.from( "123" ) );
        verify( this.searchDao, never() ).search( any() );
    }

    @Test
    void path_found_by_search_is_cached()
    {
        this.stored.put( "123", PATH );
        when( this.searchDao.search( any() ) ).thenReturn( searchResult( "123", PATH ) );

        assertThat( this.branchService.get( PATH, CONTEXT ).getNodeId() ).isEqualTo( NodeId.from( "123" ) );
        assertThat( this.branchService.get( PATH, CONTEXT ).getNodeId() ).isEqualTo( NodeId.from( "123" ) );
        verify( this.searchDao, times( 1 ) ).search( any() );
    }

    @Test
    void path_of_moved_node_is_searched_again()
    {
        store( "123" );
        this.stored.put( "123", OTHER_PATH );
        this.stored.put( "456", PATH );
        when( this.searchDao.search( any() ) ).thenReturn( searchResult( "456", PATH ) );

        assertThat( this.branchService.get( PATH, CONTEXT ).getNodeId() ).isEqualTo( NodeId.from( "456" ) );
    }

    @Test
    void path_of_removed_node_is_not_found()
    {
        store( "123" );
        this.stored.remove( "123" );

        assertThat( this.branchService.get( PATH, CONTEXT ) ).isNull();
    }

    @Test
    void store_when_other_node_is_at_path()
    {
        store( "123" );

        assertThatThrownBy( () -> store( "456" ) ).isInstanceOf( NodeAlreadyExistAtPathException.class );
        assertThat( this.stored ).containsOnlyKeys( "123" );
    }

    @Test
    void store_when_cached_node_was_removed()
    {
        store( "123" );
        this.stored.remove( "123" );

        store( "456" );

        assertThat( this.branchService.get( PATH, CONTEXT ).getNodeId() ).isEqualTo( NodeId.from( "456" ) );
    }

    @Test
    void store_when_cached_node_was_moved()
    {
        store( "123" );
        this.stored.put( "123", OTHER_PATH );

        store( "456" );

        assertThat( this.branchService.get( PATH, CONTEXT ).getNodeId() ).isEqualTo( NodeId.from( "456" ) );
    }

    @RepeatedTest(20)
    void simultaneous_stores_at_same_path_have_one_winner()
        throws Exception
    {
        final CyclicBarrier start = new CyclicBarrier( 2 );

        final List<Boolean> results = runInParallel( tryStore( "123", start ), tryStore( "456", start ) );

        assertThat( results ).containsExactlyInAnyOrder( true, false );
        assertThat( this.stored ).hasSize( 1 );
    }

    @Test
    void parallel_reads_of_same_path_do_not_wait_for_each_other()
        throws Exception
    {
        store( "123" );

        final CountDownLatch bothReading = new CountDownLatch( 2 );
        when( this.storageDao.getById( any( GetByIdRequest.class ) ) ).thenAnswer( invocation -> {
            bothReading.countDown();
            assertThat( bothReading.await( 10, TimeUnit.SECONDS ) ).isTrue();
            return getStored( invocation.getArgument( 0 ) );
        } );

        final Callable<NodeBranchEntry> read = () -> this.branchService.get( PATH, CONTEXT );

        assertThat( runInParallel( read, read ) ).extracting( NodeBranchEntry::getNodeId ).containsOnly( NodeId.from( "123" ) );
    }

    private Callable<Boolean> tryStore( final String nodeId, final CyclicBarrier start )
    {
        return () -> {
            start.await( 10, TimeUnit.SECONDS );
            try
            {
                store( nodeId );
                return true;
            }
            catch ( NodeAlreadyExistAtPathException e )
            {
                return false;
            }
        };
    }

    private static <T> List<T> runInParallel( final Callable<T> first, final Callable<T> second )
        throws Exception
    {
        try (ExecutorService executor = Executors.newFixedThreadPool( 2 ))
        {
            final Future<T> firstResult = executor.submit( first );
            final Future<T> secondResult = executor.submit( second );
            return List.of( firstResult.get(), secondResult.get() );
        }
    }

    private void store( final String nodeId )
    {
        this.branchService.store( NodeBranchEntry.create()
                                      .nodeId( NodeId.from( nodeId ) )
                                      .nodePath( PATH )
                                      .nodeVersionId( NodeVersionId.from( "nodeversionid" ) )
                                      .nodeVersionKey( NodeVersionKey.create()
                                                           .nodeBlobKey( BlobKey.from( "nodeBlobKey" ) )
                                                           .indexConfigBlobKey( BlobKey.from( "indexConfigBlobKey" ) )
                                                           .accessControlBlobKey( BlobKey.from( "accessControlBlobKey" ) )
                                                           .build() )
                                      .timestamp( Instant.now() )
                                      .build(), CONTEXT );
    }

    private GetResult getStored( final GetByIdRequest request )
    {
        final String nodeId = request.getRouting();
        final NodePath path = this.stored.get( nodeId );
        return path == null
            ? GetResult.empty()
            : GetResult.create().id( request.getId() ).resultFieldValues( returnValues( nodeId, path ) ).build();
    }

    private static SearchResult searchResult( final String nodeId, final NodePath path )
    {
        return SearchResult.create().hits( List.of( SearchHit.create().returnValues( returnValues( nodeId, path ) ).build() ) ).build();
    }

    private static ReturnValues returnValues( final String nodeId, final NodePath path )
    {
        return ReturnValues.create()
            .add( BranchIndexPath.PATH.getPath(), path.toString() )
            .add( BranchIndexPath.VERSION_ID.getPath(), "nodeversionid" )
            .add( BranchIndexPath.NODE_BLOB_KEY.getPath(), "nodeBlobKey" )
            .add( BranchIndexPath.INDEX_CONFIG_BLOB_KEY.getPath(), "indexConfigBlobKey" )
            .add( BranchIndexPath.ACCESS_CONTROL_BLOB_KEY.getPath(), "accessControlBlobKey" )
            .add( BranchIndexPath.NODE_ID.getPath(), nodeId )
            .add( BranchIndexPath.TIMESTAMP.getPath(), Instant.now().toString() )
            .build();
    }
}
