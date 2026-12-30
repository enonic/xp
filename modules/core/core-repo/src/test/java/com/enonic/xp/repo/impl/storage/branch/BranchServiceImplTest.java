package com.enonic.xp.repo.impl.storage.branch;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.blob.BlobKeys;
import com.enonic.xp.branch.Branch;
import com.enonic.xp.node.NodeAlreadyExistAtPathException;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodePaths;
import com.enonic.xp.node.NodeStorageException;
import com.enonic.xp.node.NodeVersion;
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
import com.enonic.xp.repo.impl.storage.DeleteRequests;
import com.enonic.xp.repo.impl.storage.GetByIdRequest;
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
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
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

        this.branchService.storeWithVersion( createVersion( "123", "/fisk" ), context );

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
        this.branchService.storeWithVersion( createVersion( "123", "/fisk" ), context );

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
        this.branchService.storeWithVersion( createVersion( "123", "/fisk" ), context );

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
        this.branchService.storeWithVersion( createVersion( "123", "/fisk" ), context );

        when( this.storageDao.getById( isA( GetByIdRequest.class ) ) ).thenReturn( GetResult.empty() );
        when( this.searchDao.search( isA( SearchRequest.class ) ) ).thenReturn( SearchResult.create().hits( List.of() ).build() );

        assertThat( this.branchService.get( path, context ) ).isNull();
        verify( this.storageDao ).refresh( any() );
    }

    @Test
    void version_is_stored_before_branch_entry_in_one_request()
    {
        this.branchService.storeWithVersion( createVersion( "123", "/fisk" ), createContext() );

        final ArgumentCaptor<List<StoreRequest>> captor = ArgumentCaptor.captor();
        verify( this.storageDao ).storeAll( captor.capture() );
        assertThat( captor.getValue() ).extracting( StoreRequest::getId ).containsExactly( "nodeversionid", "123_my-branch" );
        verifyNoMoreInteractions( this.storageDao );
    }

    @Test
    void nothing_is_stored_when_path_belongs_to_another_node()
    {
        final InternalContext context = createContext();
        this.branchService.storeWithVersion( createVersion( "123", "/fisk" ), context );

        assertThatThrownBy( () -> this.branchService.storeWithVersion( createVersion( "456", "/fisk" ), context ) ).isInstanceOf(
            NodeAlreadyExistAtPathException.class );
        verify( this.storageDao, times( 1 ) ).storeAll( any() );
    }

    @Test
    void path_is_not_cached_when_store_fails()
    {
        final InternalContext context = createContext();
        final NodePath path = new NodePath( "/fisk" );
        doThrow( new NodeStorageException( "failed" ) ).when( this.storageDao ).storeAll( any() );
        when( this.searchDao.search( isA( SearchRequest.class ) ) ).thenReturn( SearchResult.create().hits( List.of() ).build() );

        assertThatThrownBy( () -> this.branchService.storeWithVersion( createVersion( "123", "/fisk" ), context ) ).isInstanceOf(
            NodeStorageException.class );
        assertThat( this.branchService.get( path, context ) ).isNull();
        verify( this.storageDao, never() ).getById( any() );
    }

    @Test
    void cached_paths_are_read_in_one_request()
    {
        final InternalContext context = createContext();
        this.branchService.pushAll( List.of( createEntry( "1", "/a" ), createEntry( "2", "/b" ) ), context );
        when( this.storageDao.getByIds( any() ) ).thenReturn( List.of( createResult( "1", "/a" ), createResult( "2", "/b" ) ) );

        assertThat( this.branchService.getByPaths( NodePaths.from( "/a", "/b" ), context ).getKeys() ).containsExactly( NodeId.from( "1" ),
                                                                                                                       NodeId.from( "2" ) );
        verify( this.storageDao ).getByIds( any() );
        verify( this.searchDao, never() ).search( any() );
    }

    @Test
    void unknown_and_outdated_paths_are_searched_together()
    {
        final InternalContext context = createContext();
        this.branchService.pushAll( List.of( createEntry( "1", "/a" ) ), context );
        when( this.storageDao.getByIds( any() ) ).thenReturn( List.of( createResult( "1", "/moved" ) ) );
        when( this.searchDao.search( isA( SearchRequest.class ) ) ).thenReturn( SearchResult.create()
                                                                                    .hits( List.of( SearchHit.create()
                                                                                                        .id( "3_my-branch" )
                                                                                                        .returnValues(
                                                                                                            createValues( "3", "/a" ) )
                                                                                                        .build() ) )
                                                                                    .totalHits( 1 )
                                                                                    .build() );

        assertThat( this.branchService.getByPaths( NodePaths.from( "/a", "/b" ), context ).getKeys() ).containsExactly(
            NodeId.from( "3" ) );
        verify( this.storageDao ).refresh( any() );
        verify( this.searchDao ).search( any() );
    }

    @Test
    void no_paths()
    {
        assertThat( this.branchService.getByPaths( NodePaths.empty(), createContext() ).getSet() ).isEmpty();

        verifyNoMoreInteractions( this.storageDao, this.searchDao );
    }

    @Test
    void path_is_taken_while_entries_are_pushed()
    {
        final InternalContext context = createContext();
        doAnswer( _ -> {
            assertThatThrownBy( () -> this.branchService.storeWithVersion( createVersion( "2", "/a" ), context ) ).isInstanceOf(
                NodeAlreadyExistAtPathException.class );
            return null;
        } ).when( this.storageDao ).storeAll( any() );

        this.branchService.pushAll( List.of( createEntry( "1", "/a" ) ), context );

        verify( this.storageDao ).storeAll( any() );
    }

    @Test
    void path_is_free_after_failed_push()
    {
        final InternalContext context = createContext();
        final NodeStorageException failure = new NodeStorageException( "failed" );
        doThrow( failure ).doNothing().when( this.storageDao ).storeAll( any() );

        assertThatThrownBy( () -> this.branchService.pushAll( List.of( createEntry( "1", "/a" ) ), context ) ).isSameAs( failure );
        assertDoesNotThrow( () -> this.branchService.storeWithVersion( createVersion( "2", "/a" ), context ) );
    }

    @Test
    void ancestors_stay_when_delete_fails()
    {
        final NodeStorageException failure = new NodeStorageException( "failed" );
        doNothing().doThrow( failure ).when( this.storageDao ).delete( any() );

        assertThatThrownBy( () -> this.branchService.delete(
            List.of( createEntry( "4", "/a/c" ), createEntry( "3", "/a/b/c" ), createEntry( "2", "/a/b" ), createEntry( "1", "/a" ) ),
            createContext() ) ).isSameAs( failure );

        final ArgumentCaptor<DeleteRequests> captor = ArgumentCaptor.captor();
        verify( this.storageDao, times( 2 ) ).delete( captor.capture() );
        assertThat( captor.getAllValues() ).extracting( requests -> requests.getIds().stream().map( id -> id.routing ).toList() )
            .containsExactly( List.of( "3" ), List.of( "4", "2" ) );
    }

    @Test
    void descendants_are_not_stored_when_parent_fails()
    {
        final NodeStorageException failure = new NodeStorageException( "failed" );
        doThrow( failure ).when( this.storageDao ).storeAll( any() );

        assertThatThrownBy(
            () -> this.branchService.pushAll( List.of( createEntry( "1", "/a" ), createEntry( "2", "/a/b" ) ), createContext() ) ).isSameAs(
            failure );

        final ArgumentCaptor<List<StoreRequest>> captor = ArgumentCaptor.captor();
        verify( this.storageDao ).storeAll( captor.capture() );
        assertThat( captor.getValue() ).extracting( StoreRequest::getRouting ).containsExactly( "1" );
    }

    private static NodeBranchEntry createEntry( final String id, final String path )
    {
        return NodeBranchEntry.fromNodeVersion( createVersion( id, path ) );
    }

    private static NodeVersion createVersion( final String id, final String path )
    {
        return NodeVersion.create()
            .nodeId( NodeId.from( id ) )
            .nodePath( new NodePath( path ) )
            .nodeVersionId( NodeVersionId.from( "nodeversionid" ) )
            .nodeVersionKey( NodeVersionKey.create()
                                 .nodeBlobKey( BlobKey.from( "nodeBlobKey" ) )
                                 .indexConfigBlobKey( BlobKey.from( "indexConfigBlobKey" ) )
                                 .accessControlBlobKey( BlobKey.from( "accessControlBlobKey" ) )
                                 .build() )
            .binaryBlobKeys( BlobKeys.empty() )
            .timestamp( Instant.now() )
            .build();
    }

    private static InternalContext createContext()
    {
        return InternalContext.create()
            .branch( Branch.from( "my-branch" ) )
            .repositoryId( RepositoryId.from( "my-repo" ) )
            .principalsKeys( AuthenticationInfo.unAuthenticated().getPrincipals() )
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
