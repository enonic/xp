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
import org.mockito.Mockito;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.branch.Branch;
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
import com.enonic.xp.repo.impl.search.SearchRequest;
import com.enonic.xp.repo.impl.search.result.SearchHit;
import com.enonic.xp.repo.impl.search.result.SearchResult;
import com.enonic.xp.repo.impl.storage.GetByIdRequest;
import com.enonic.xp.repo.impl.storage.GetResult;
import com.enonic.xp.repo.impl.storage.StorageDao;
import com.enonic.xp.repo.impl.storage.StoreRequest;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BranchServiceImplTest
{
    private BranchServiceImpl branchService;

    private StorageDao storageDao;

    private SearchDao searchDao;

    @BeforeEach
    void setup()
    {
        this.storageDao = Mockito.mock( StorageDao.class );
        this.searchDao = Mockito.mock( SearchDao.class );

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

        Mockito.when( this.storageDao.store( Mockito.isA( StoreRequest.class ) ) ).thenReturn( "123_my-branch" );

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

        Mockito.when( this.storageDao.getById( Mockito.isA( GetByIdRequest.class ) ) )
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

        Mockito.when( this.searchDao.search( Mockito.isA( SearchRequest.class ) ) ).thenReturn( SearchResult.create().hits( List.of() ).build() );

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
