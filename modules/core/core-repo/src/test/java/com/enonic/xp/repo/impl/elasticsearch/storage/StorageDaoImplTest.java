package com.enonic.xp.repo.impl.elasticsearch.storage;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import org.elasticsearch.ElasticsearchTimeoutException;
import org.elasticsearch.action.ActionFuture;
import org.elasticsearch.action.admin.indices.refresh.RefreshResponse;
import org.elasticsearch.action.get.GetRequest;
import org.elasticsearch.action.get.GetResponse;
import org.elasticsearch.action.get.MultiGetItemResponse;
import org.elasticsearch.action.get.MultiGetRequest;
import org.elasticsearch.action.get.MultiGetResponse;
import org.elasticsearch.client.Client;
import org.elasticsearch.index.IndexNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.enonic.xp.node.NodeStorageException;
import com.enonic.xp.repo.impl.StorageSource;
import com.enonic.xp.repo.impl.storage.GetByIdRequest;
import com.enonic.xp.repo.impl.storage.GetByIdsRequest;
import com.enonic.xp.repo.impl.storage.StaticStorageType;
import com.enonic.xp.repo.impl.storage.StoreStorageName;
import com.enonic.xp.repository.RepositoryId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StorageDaoImplTest
{
    @Mock
    private Client client;

    @Mock
    private ActionFuture<MultiGetResponse> response;

    @Mock
    private ActionFuture<GetResponse> getFuture;

    private StorageDaoImpl storageDao;

    @BeforeEach
    void setUp()
    {
        storageDao = new StorageDaoImpl( client );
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

    @ParameterizedTest
    @CsvSource({"2, 0, true", "1, 0, true", "0, 0, false", "0, 2, false", "1, 1, false"})
    void refresh_succeeds_when_copies_are_refreshed_without_failures( final int successful, final int failed, final boolean expected )
    {
        final Client refreshingClient = mock( Client.class, RETURNS_DEEP_STUBS );
        final RefreshResponse refreshResponse = mock( RefreshResponse.class );
        lenient().when( refreshResponse.getTotalShards() ).thenReturn( 2 );
        lenient().when( refreshResponse.getSuccessfulShards() ).thenReturn( successful );
        lenient().when( refreshResponse.getFailedShards() ).thenReturn( failed );
        when( refreshingClient.admin().indices().prepareRefresh( "storage-my-repo" ).execute().actionGet() ).thenReturn( refreshResponse );

        assertThat( new StorageDaoImpl( refreshingClient ).refresh( StoreStorageName.from( RepositoryId.from( "my-repo" ) ) ) ).isEqualTo(
            expected );
    }

    @Test
    void getById_is_realtime()
    {
        when( client.get( any( GetRequest.class ) ) ).thenReturn( getFuture );
        when( getFuture.actionGet( anyLong(), any() ) ).thenReturn( mock( GetResponse.class ) );

        storageDao.getById( createGetByIdRequest() );

        final ArgumentCaptor<GetRequest> captor = ArgumentCaptor.captor();
        verify( client ).get( captor.capture() );
        assertThat( captor.getValue() ).extracting( "realtime" ).isEqualTo( true );
    }

    @Test
    void getByIds_is_realtime()
    {
        when( client.multiGet( any( MultiGetRequest.class ) ) ).thenReturn( response );
        when( response.actionGet() ).thenReturn( new MultiGetResponse( new MultiGetItemResponse[0] ) );

        storageDao.getByIds( createRequest() );

        final ArgumentCaptor<MultiGetRequest> captor = ArgumentCaptor.captor();
        verify( client ).multiGet( captor.capture() );
        assertThat( (Object) captor.getValue() ).extracting( "realtime" ).isEqualTo( true );
    }

    @Test
    void getByIds_waits_no_longer_than_timeout()
    {
        final ElasticsearchTimeoutException timeout = new ElasticsearchTimeoutException( "Timeout waiting for task." );
        when( client.multiGet( any( MultiGetRequest.class ) ) ).thenReturn( response );
        when( response.actionGet( 5, TimeUnit.SECONDS ) ).thenThrow( timeout );

        assertThatThrownBy( () -> storageDao.getByIds( addItem( new GetByIdsRequest( null, 5 ) ) ) ).isSameAs( timeout );
        verify( response, never() ).actionGet();
    }

    private void itemFailsWith( final Throwable failure )
    {
        when( client.multiGet( any( MultiGetRequest.class ) ) ).thenReturn( response );
        final MultiGetResponse.Failure itemFailure = new MultiGetResponse.Failure( "storage-my-repo", "branch", "my-id", failure );
        when( response.actionGet() ).thenReturn(
            new MultiGetResponse( new MultiGetItemResponse[]{new MultiGetItemResponse( null, itemFailure )} ) );
    }

    private static GetByIdsRequest createRequest()
    {
        return addItem( new GetByIdsRequest( null ) );
    }

    private static GetByIdsRequest addItem( final GetByIdsRequest request )
    {
        request.add( createGetByIdRequest() );
        return request;
    }

    private static GetByIdRequest createGetByIdRequest()
    {
        return GetByIdRequest.create()
            .id( "my-id" )
            .storageSettings( StorageSource.create()
                                  .storageName( StoreStorageName.from( RepositoryId.from( "my-repo" ) ) )
                                  .storageType( StaticStorageType.BRANCH )
                                  .build() )
            .build();
    }
}
