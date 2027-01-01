package com.enonic.xp.repo.impl.elasticsearch.storage;

import java.io.IOException;

import org.elasticsearch.action.ActionFuture;
import org.elasticsearch.action.get.MultiGetItemResponse;
import org.elasticsearch.action.get.MultiGetRequest;
import org.elasticsearch.action.get.MultiGetResponse;
import org.elasticsearch.client.Client;
import org.elasticsearch.index.IndexNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.enonic.xp.node.NodeStorageException;
import com.enonic.xp.repo.impl.StorageSource;
import com.enonic.xp.repo.impl.storage.GetByIdRequest;
import com.enonic.xp.repo.impl.storage.GetByIdsRequest;
import com.enonic.xp.repo.impl.storage.StaticStorageType;
import com.enonic.xp.repo.impl.storage.StoreStorageName;
import com.enonic.xp.repository.RepositoryId;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StorageDaoImplTest
{
    @Mock
    private Client client;

    @Mock
    private ActionFuture<MultiGetResponse> response;

    private StorageDaoImpl storageDao;

    @BeforeEach
    void setUp()
    {
        storageDao = new StorageDaoImpl( client );
        when( client.multiGet( any( MultiGetRequest.class ) ) ).thenReturn( response );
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
}
