package com.enonic.xp.repo.impl.elasticsearch.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;

import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.bulk.BulkRequest;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.action.delete.DeleteRequest;
import org.elasticsearch.action.get.GetRequest;
import org.elasticsearch.action.get.GetResponse;
import org.elasticsearch.action.get.MultiGetAction;
import org.elasticsearch.action.get.MultiGetItemResponse;
import org.elasticsearch.action.get.MultiGetRequest;
import org.elasticsearch.action.get.MultiGetRequestBuilder;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.client.Client;
import org.elasticsearch.client.Requests;
import org.elasticsearch.cluster.block.ClusterBlockException;
import org.elasticsearch.search.fetch.source.FetchSourceContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import com.google.common.base.Throwables;
import com.google.common.collect.Lists;

import com.enonic.xp.node.NodeStorageException;
import com.enonic.xp.repo.impl.SearchPreference;
import com.enonic.xp.repo.impl.StorageName;
import com.enonic.xp.repo.impl.StorageSource;
import com.enonic.xp.repo.impl.elasticsearch.result.GetResultFactory;
import com.enonic.xp.repo.impl.storage.DeleteRequests;
import com.enonic.xp.repo.impl.storage.GetByIdRequest;
import com.enonic.xp.repo.impl.storage.GetByIdsRequest;
import com.enonic.xp.repo.impl.storage.GetResult;
import com.enonic.xp.repo.impl.storage.IndexStoreRequest;
import com.enonic.xp.repo.impl.storage.RoutableId;
import com.enonic.xp.repo.impl.storage.StorageDao;
import com.enonic.xp.repo.impl.storage.StoreRequest;
import com.enonic.xp.repository.IndexException;

import static java.util.Objects.requireNonNullElse;

@Component
public class StorageDaoImpl
    implements StorageDao
{
    private static final long DEFAULT_STORE_TIMEOUT_SECONDS = 10;

    private static final int DELETE_BATCH_SIZE = 1_000;

    private Client client;

    @Activate
    public StorageDaoImpl( @Reference final Client client )
    {
        this.client = client;
    }

    @Override
    public String store( final StoreRequest request )
    {
        final StorageSource storage = request.getStorage();
        final String id = request.getId();
        try
        {
            final IndexRequest req = createIndexRequest( request ).refresh( request.isForceRefresh() );
            return this.client.index( req ).actionGet( request.getTimeout(), TimeUnit.SECONDS ).getId();
        }
        catch ( ClusterBlockException e )
        {
            throw new NodeStorageException( "Cannot store node " + id + ", Repository in 'READ-ONLY mode'" );
        }
        catch ( Exception e )
        {
            throw new NodeStorageException( "Cannot store node " + id + " in " + storage, e );
        }
    }

    @Override
    public void storeAll( final List<StoreRequest> requests )
    {
        if ( requests.isEmpty() )
        {
            return;
        }

        executeBulk( () -> {
            final BulkRequest bulkRequest = new BulkRequest().refresh( requests.stream().anyMatch( StoreRequest::isForceRefresh ) );
            for ( final StoreRequest request : requests )
            {
                bulkRequest.add( createIndexRequest( request ) );
            }
            return bulkRequest;
        }, requests.stream().mapToInt( StoreRequest::getTimeout ).max().orElseThrow(), ( i, e ) -> storeFailure( requests.get( i ), e ) );
    }

    private void executeBulk( final Callable<BulkRequest> bulkRequest, final long timeoutSeconds,
                              final BiFunction<Integer, Throwable, RuntimeException> failure )
    {
        final BulkResponse response;
        try
        {
            response = this.client.bulk( bulkRequest.call() ).actionGet( timeoutSeconds, TimeUnit.SECONDS );
        }
        catch ( Exception e )
        {
            throw failure.apply( 0, e );
        }

        for ( final BulkItemResponse item : response )
        {
            if ( item.isFailed() )
            {
                throw failure.apply( item.getItemId(), item.getFailure().getCause() );
            }
        }
    }

    private static IndexRequest createIndexRequest( final StoreRequest request )
        throws Exception
    {
        final StorageSource storage = request.getStorage();
        final IndexRequest indexRequest = Requests.indexRequest()
            .id( request.getId() )
            .index( storage.getStorageName().getName() )
            .type( storage.getStorageType().getName() )
            .source( XContentBuilderFactory.create( request ) )
            .routing( request.getRouting() );

        if ( request.getParent() != null )
        {
            indexRequest.parent( request.getParent() );
        }
        return indexRequest;
    }

    private static NodeStorageException storeFailure( final StoreRequest request, final Throwable cause )
    {
        return cause instanceof ClusterBlockException
            ? new NodeStorageException( "Cannot store node " + request.getId() + ", Repository in 'READ-ONLY mode'" )
            : new NodeStorageException( "Cannot store node " + request.getId() + " in " + request.getStorage(), cause );
    }

    @Override
    public void store( final IndexStoreRequest request )
    {
        try
        {
            this.client.index( createIndexRequest( request ) ).actionGet( DEFAULT_STORE_TIMEOUT_SECONDS, TimeUnit.SECONDS );
        }
        catch ( Exception e )
        {
            throw indexFailure( request, e );
        }
    }

    @Override
    public void storeDocuments( final List<IndexStoreRequest> requests )
    {
        if ( requests.isEmpty() )
        {
            return;
        }

        executeBulk( () -> {
            final BulkRequest bulkRequest = new BulkRequest();
            for ( final IndexStoreRequest request : requests )
            {
                bulkRequest.add( createIndexRequest( request ) );
            }
            return bulkRequest;
        }, DEFAULT_STORE_TIMEOUT_SECONDS, ( i, e ) -> indexFailure( requests.get( i ), e ) );
    }

    private static IndexRequest createIndexRequest( final IndexStoreRequest request )
        throws Exception
    {
        return Requests.indexRequest()
            .id( request.doc().id() )
            .index( request.indexName() )
            .type( request.indexTypeName() )
            .source( XContentBuilderFactory.create( request.doc() ) );
    }

    private static RuntimeException indexFailure( final IndexStoreRequest request, final Throwable cause )
    {
        final String id = request.doc().id();
        return cause instanceof ClusterBlockException
            ? new NodeStorageException( "Cannot store node " + id + ", Repository in 'READ-ONLY mode'" )
            : (IndexException) new IndexException(
                "Failed to store document with id [" + id + "] in index [" + request.indexName() + "] branch " +
                    request.indexTypeName() ).initCause( cause );
    }

    @Override
    public void delete( final DeleteRequests requests )
    {
        final String index = requests.getSettings().getStorageName().getName();
        final String type = requests.getSettings().getStorageType().getName();

        for ( final List<RoutableId> ids : Lists.partition( requests.getIds(), DELETE_BATCH_SIZE ) )
        {
            executeBulk( () -> {
                final BulkRequest bulkRequest = new BulkRequest().refresh( requests.isForceRefresh() );
                ids.forEach( id -> bulkRequest.add( new DeleteRequest( index, type, id.id ).routing( id.routing ) ) );
                return bulkRequest;
            }, requests.getTimeout(), ( i, e ) -> deleteFailure( ids.get( i ), e ) );
        }
    }

    private static NodeStorageException deleteFailure( final RoutableId id, final Throwable cause )
    {
        return cause instanceof ClusterBlockException
            ? new NodeStorageException( "Cannot delete node " + id + ", Repository in 'READ-ONLY mode'" )
            : new NodeStorageException( "Cannot delete node " + id, cause );
    }

    @Override
    public GetResult getById( final GetByIdRequest request )
    {
        final StorageSource storageSource = request.getStorageSource();
        final GetRequest getRequest =
            new GetRequest( storageSource.getStorageName().getName() ).type( storageSource.getStorageType().getName() )
                .fetchSourceContext(
                    request.getReturnFields() == null ? FetchSourceContext.DO_NOT_FETCH_SOURCE : FetchSourceContext.FETCH_SOURCE )
                .preference( requireNonNullElse( request.getSearchPreference(), SearchPreference.LOCAL ).getName() )
                .id( request.getId() )
                .routing( request.getRouting() );

        final GetResponse getResponse = client.get( getRequest ).actionGet( request.getTimeout(), TimeUnit.SECONDS );

        return GetResultFactory.create( getResponse, request.getReturnFields() );
    }

    @Override
    public List<GetResult> getByIds( final GetByIdsRequest requests )
    {
        if ( requests.getRequests().isEmpty() )
        {
            return List.of();
        }

        final MultiGetRequestBuilder multiGetRequestBuilder =
            new MultiGetRequestBuilder( this.client, MultiGetAction.INSTANCE ).setPreference(
                requireNonNullElse( requests.getSearchPreference(), SearchPreference.LOCAL ).getName() );

        for ( final GetByIdRequest request : requests.getRequests() )
        {
            final StorageSource storageSource = request.getStorageSource();

            final MultiGetRequest.Item item =
                new MultiGetRequest.Item( storageSource.getStorageName().getName(), storageSource.getStorageType().getName(),
                                          request.getId() ).routing( request.getRouting() );

            multiGetRequestBuilder.add( item );
        }

        final MultiGetItemResponse[] multiGetItemResponses =
            this.client.multiGet( multiGetRequestBuilder.request() ).actionGet().getResponses();

        final List<GetResult> result = new ArrayList<>();
        for ( int i = 0; i < multiGetItemResponses.length; i++ )
        {
            MultiGetItemResponse multiGetItemResponse = multiGetItemResponses[i];
            if ( multiGetItemResponse.isFailed() )
            {
                final Throwable failure = multiGetItemResponse.getFailure().getFailure();
                Throwables.throwIfUnchecked( failure );
                throw new NodeStorageException( "Cannot get node " + multiGetItemResponse.getId(), failure );
            }
            result.add( GetResultFactory.create( multiGetItemResponse.getResponse(), requests.getRequests().get( i ).getReturnFields() ) );
        }
        return result;
    }

    @Override
    public void refresh( final StorageName storageName )
    {
        client.admin().indices().prepareRefresh( storageName.getName() ).execute().actionGet();
    }

    @Reference
    public void setClient( final Client client )
    {
        this.client = client;
    }
}
