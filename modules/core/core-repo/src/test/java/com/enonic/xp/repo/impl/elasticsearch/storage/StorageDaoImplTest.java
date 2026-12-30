package com.enonic.xp.repo.impl.elasticsearch.storage;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import org.elasticsearch.action.ActionFuture;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.bulk.BulkRequest;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.action.delete.DeleteRequest;
import org.elasticsearch.action.get.MultiGetItemResponse;
import org.elasticsearch.action.get.MultiGetRequest;
import org.elasticsearch.action.get.MultiGetResponse;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.client.Client;
import org.elasticsearch.cluster.block.ClusterBlockException;
import org.elasticsearch.cluster.metadata.IndexMetaData;
import org.elasticsearch.index.IndexNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.google.common.collect.ImmutableSet;

import com.enonic.xp.node.NodeStorageException;
import com.enonic.xp.repo.impl.StorageSource;
import com.enonic.xp.repo.impl.elasticsearch.document.IndexDocument;
import com.enonic.xp.repo.impl.elasticsearch.document.indexitem.IndexItems;
import com.enonic.xp.repo.impl.storage.DeleteRequests;
import com.enonic.xp.repo.impl.storage.GetByIdRequest;
import com.enonic.xp.repo.impl.storage.GetByIdsRequest;
import com.enonic.xp.repo.impl.storage.IndexStoreRequest;
import com.enonic.xp.repo.impl.storage.RoutableId;
import com.enonic.xp.repo.impl.storage.StaticStorageType;
import com.enonic.xp.repo.impl.storage.StorageData;
import com.enonic.xp.repo.impl.storage.StoreRequest;
import com.enonic.xp.repo.impl.storage.StoreStorageName;
import com.enonic.xp.repo.impl.version.VersionIndexPath;
import com.enonic.xp.repository.IndexException;
import com.enonic.xp.repository.RepositoryId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StorageDaoImplTest
{
    @Mock
    private Client client;

    @Mock
    private ActionFuture<MultiGetResponse> response;

    @Mock
    private ActionFuture<BulkResponse> bulkResponse;

    private StorageDaoImpl storageDao;

    @BeforeEach
    void setUp()
    {
        storageDao = new StorageDaoImpl( client );
        lenient().when( client.multiGet( any( MultiGetRequest.class ) ) ).thenReturn( response );
        lenient().when( client.bulk( any( BulkRequest.class ) ) ).thenReturn( bulkResponse );
    }

    @Test
    void getByIds_throws_failure_of_item()
    {
        final IndexNotFoundException failure = new IndexNotFoundException( "storage-my-repo" );
        itemFailsWith( failure );

        assertThatThrownBy( () -> storageDao.getByIds( createRequest() ) ).isSameAs( failure );
    }

    @Test
    void getByIds_wraps_checked_failure_of_item()
    {
        final IOException failure = new IOException( "disk error" );
        itemFailsWith( failure );

        assertThatThrownBy( () -> storageDao.getByIds( createRequest() ) ).isInstanceOf( NodeStorageException.class )
            .hasMessageContaining( "my-id" )
            .hasCause( failure );
    }

    @Test
    void storeAll_sends_requests_in_order()
    {
        bulkReturns( succeeded( 0 ), succeeded( 1 ) );

        storageDao.storeAll( List.of( createStoreRequest( "first" ), createStoreRequest( "second" ) ) );

        final ArgumentCaptor<BulkRequest> captor = ArgumentCaptor.captor();
        verify( client ).bulk( captor.capture() );
        assertThat( captor.getValue().requests() ).extracting( request -> ( (IndexRequest) request ).id() )
            .containsExactly( "first", "second" );
    }

    @Test
    void storeAll_nothing()
    {
        storageDao.storeAll( List.of() );

        verifyNoInteractions( client );
    }

    @Test
    void storeAll_throws_failure_of_item()
    {
        final IllegalArgumentException failure = new IllegalArgumentException( "immense term" );
        bulkReturns( succeeded( 0 ), failed( 1, failure ) );

        assertThatThrownBy( () -> storageDao.storeAll( List.of( createStoreRequest( "first" ), createStoreRequest( "second" ) ) ) )
            .isInstanceOf( NodeStorageException.class )
            .hasMessageStartingWith( "Cannot store node second in " )
            .hasCause( failure );
    }

    @Test
    void delete_sends_ids_in_order()
    {
        bulkReturns( succeeded( 0 ), succeeded( 1 ) );

        storageDao.delete( createDeleteRequests( "child", "parent" ) );

        final ArgumentCaptor<BulkRequest> captor = ArgumentCaptor.captor();
        verify( client ).bulk( captor.capture() );
        assertThat( captor.getValue().requests() ).extracting( request -> ( (DeleteRequest) request ).id() )
            .containsExactly( "child", "parent" );
        assertThat( captor.getValue().requests() ).extracting( request -> ( (DeleteRequest) request ).routing() )
            .containsExactly( "child-routing", "parent-routing" );
    }

    @Test
    void delete_limits_size_of_bulk()
    {
        bulkReturns( succeeded( 0 ) );

        storageDao.delete( createDeleteRequests( IntStream.range( 0, 1_001 ).mapToObj( i -> "id" + i ).toArray( String[]::new ) ) );

        final ArgumentCaptor<BulkRequest> captor = ArgumentCaptor.captor();
        verify( client, times( 2 ) ).bulk( captor.capture() );
        assertThat( captor.getAllValues() ).extracting( BulkRequest::numberOfActions ).containsExactly( 1_000, 1 );
    }

    @Test
    void delete_nothing()
    {
        storageDao.delete( createDeleteRequests() );

        verifyNoInteractions( client );
    }

    @Test
    void delete_throws_failure_of_item()
    {
        final IllegalStateException failure = new IllegalStateException( "shard failed" );
        bulkReturns( succeeded( 0 ), failed( 1, failure ) );

        assertThatThrownBy( () -> storageDao.delete( createDeleteRequests( "child", "parent" ) ) ).isInstanceOf(
            NodeStorageException.class ).hasMessageStartingWith( "Cannot delete node " ).hasCause( failure );
    }

    @Test
    void delete_reports_read_only_repository()
    {
        bulkReturns( failed( 0, new ClusterBlockException( ImmutableSet.of( IndexMetaData.INDEX_WRITE_BLOCK ) ) ) );

        assertThatThrownBy( () -> storageDao.delete( createDeleteRequests( "child" ) ) ).isInstanceOf( NodeStorageException.class )
            .hasMessageEndingWith( "Repository in 'READ-ONLY mode'" );
    }

    @Test
    void storeDocuments_throws_failure_of_item()
    {
        final IllegalArgumentException failure = new IllegalArgumentException( "mapping" );
        bulkReturns( succeeded( 0 ), failed( 1, failure ) );

        assertThatThrownBy( () -> storageDao.storeDocuments( List.of( createDocument( "first" ), createDocument( "second" ) ) ) )
            .isInstanceOf( IndexException.class )
            .hasMessage( "Failed to store document with id [second] in index [search-my-repo] branch my-branch" )
            .hasCause( failure );
    }

    @Test
    void storeDocuments_nothing()
    {
        storageDao.storeDocuments( List.of() );

        verifyNoInteractions( client );
    }

    @Test
    void storeAll_reports_read_only_repository()
    {
        bulkReturns( failed( 0, new ClusterBlockException( ImmutableSet.of( IndexMetaData.INDEX_WRITE_BLOCK ) ) ) );

        assertThatThrownBy( () -> storageDao.storeAll( List.of( createStoreRequest( "first" ) ) ) ).isInstanceOf(
            NodeStorageException.class ).hasMessage( "Cannot store node first, Repository in 'READ-ONLY mode'" );
    }

    @Test
    void storeAll_wraps_failure_of_request()
    {
        final IndexNotFoundException failure = new IndexNotFoundException( "storage-my-repo" );
        when( bulkResponse.actionGet( anyLong(), any() ) ).thenThrow( failure );

        assertThatThrownBy( () -> storageDao.storeAll( List.of( createStoreRequest( "first" ) ) ) ).isInstanceOf(
            NodeStorageException.class ).hasCause( failure );
    }

    private void bulkReturns( final BulkItemResponse... items )
    {
        when( bulkResponse.actionGet( anyLong(), any() ) ).thenReturn( new BulkResponse( items, 1 ) );
    }

    private static BulkItemResponse succeeded( final int index )
    {
        return new BulkItemResponse( index, "index", new IndexResponse() );
    }

    private static BulkItemResponse failed( final int index, final Throwable failure )
    {
        return new BulkItemResponse( index, "index", new BulkItemResponse.Failure( "storage-my-repo", "branch", "my-id", failure ) );
    }

    private static StoreRequest createStoreRequest( final String id )
    {
        return StoreRequest.create()
            .id( id )
            .storage( StorageSource.create()
                          .storageName( StoreStorageName.from( RepositoryId.from( "my-repo" ) ) )
                          .storageType( StaticStorageType.VERSION )
                          .build() )
            .data( StorageData.create().add( VersionIndexPath.NODE_ID, id ).build() )
            .build();
    }

    private void itemFailsWith( final Throwable failure )
    {
        final MultiGetResponse.Failure itemFailure = new MultiGetResponse.Failure( "storage-my-repo", "branch", "my-id", failure );
        when( response.actionGet() ).thenReturn(
            new MultiGetResponse( new MultiGetItemResponse[]{new MultiGetItemResponse( null, itemFailure )} ) );
    }

    private static GetByIdsRequest createRequest()
    {
        final GetByIdsRequest request = new GetByIdsRequest( null );
        request.add( GetByIdRequest.create()
                         .id( "my-id" )
                         .storageSettings( StorageSource.create()
                                               .storageName( StoreStorageName.from( RepositoryId.from( "my-repo" ) ) )
                                               .storageType( StaticStorageType.BRANCH )
                                               .build() )
                         .build() );
        return request;
    }

    private static DeleteRequests createDeleteRequests( final String... ids )
    {
        return DeleteRequests.create()
            .settings( StorageSource.create()
                           .storageName( StoreStorageName.from( RepositoryId.from( "my-repo" ) ) )
                           .storageType( StaticStorageType.BRANCH )
                           .build() )
            .ids( Arrays.stream( ids ).map( id -> new RoutableId( id, id + "-routing" ) ).toList() )
            .build();
    }

    private static IndexStoreRequest createDocument( final String id )
    {
        return new IndexStoreRequest( new IndexDocument( id, IndexItems.create().build(), null ), "my-branch",
                                      "search-my-repo" );
    }
}
