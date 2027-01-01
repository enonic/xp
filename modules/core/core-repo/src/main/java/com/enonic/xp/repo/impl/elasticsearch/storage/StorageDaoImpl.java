package com.enonic.xp.repo.impl.elasticsearch.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.elasticsearch.action.ActionFuture;
import org.elasticsearch.action.admin.indices.refresh.RefreshResponse;
import org.elasticsearch.action.delete.DeleteAction;
import org.elasticsearch.action.delete.DeleteRequestBuilder;
import org.elasticsearch.action.get.GetRequest;
import org.elasticsearch.action.get.GetResponse;
import org.elasticsearch.action.get.MultiGetAction;
import org.elasticsearch.action.get.MultiGetItemResponse;
import org.elasticsearch.action.get.MultiGetRequest;
import org.elasticsearch.action.get.MultiGetRequestBuilder;
import org.elasticsearch.action.get.MultiGetResponse;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.client.Client;
import org.elasticsearch.client.Requests;
import org.elasticsearch.cluster.block.ClusterBlockException;
import org.elasticsearch.search.fetch.source.FetchSourceContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import com.google.common.base.Throwables;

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
            final IndexRequest req = Requests.indexRequest()
                .id( id )
                .index( storage.getStorageName().getName() )
                .type( storage.getStorageType().getName() )
                .source( XContentBuilderFactory.create( request ) )
                .refresh( request.isForceRefresh() )
                .routing( request.getRouting() );

            if ( request.getParent() != null )
            {
                req.parent( request.getParent() );
            }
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
    public void store( final IndexStoreRequest request )
    {
        final String id = request.doc().id();
        try
        {
            final IndexRequest req = Requests.indexRequest()
                .id( id )
                .index( request.indexName() )
                .type( request.indexTypeName() )
                .source( XContentBuilderFactory.create( request.doc() ) );
            this.client.index( req ).actionGet( DEFAULT_STORE_TIMEOUT_SECONDS, TimeUnit.SECONDS );
        }
        catch ( ClusterBlockException e )
        {
            throw new NodeStorageException( "Cannot store node " + id + ", Repository in 'READ-ONLY mode'" );
        }
        catch ( Exception e )
        {
            final String msg =
                "Failed to store document with id [" + id + "] in index [" + request.indexName() + "] branch " + request.indexTypeName();

            throw new IndexException( msg, e );
        }
    }

    @Override
    public void delete( final DeleteRequests requests )
    {
        final StorageSource settings = requests.getSettings();

        for ( final RoutableId id : requests.getIds() )
        {
            try
            {
                final org.elasticsearch.action.delete.DeleteRequest request =
                    new DeleteRequestBuilder( this.client, DeleteAction.INSTANCE ).setIndex( settings.getStorageName().getName() )
                        .setType( settings.getStorageType().getName() )
                        .setRefresh( requests.isForceRefresh() )
                        .setId( id.id )
                        .setRouting( id.routing )
                        .request();

                this.client.delete( request ).actionGet( requests.getTimeout(), TimeUnit.SECONDS );
            }
            catch ( ClusterBlockException e )
            {
                throw new NodeStorageException( "Cannot delete node " + id + ", Repository in 'READ-ONLY mode'" );
            }
            catch ( Exception e )
            {
                throw new NodeStorageException( "Cannot delete node " + id, e );
            }
        }
    }

    @Override
    public GetResult getById( final GetByIdRequest request )
    {
        return getByIdAsync( request ).get();
    }

    @Override
    public Supplier<GetResult> getByIdAsync( final GetByIdRequest request )
    {
        final StorageSource storageSource = request.getStorageSource();
        final GetRequest getRequest =
            new GetRequest( storageSource.getStorageName().getName() ).type( storageSource.getStorageType().getName() )
                .fetchSourceContext(
                    request.getReturnFields() == null ? FetchSourceContext.DO_NOT_FETCH_SOURCE : FetchSourceContext.FETCH_SOURCE )
                .preference( requireNonNullElse( request.getSearchPreference(), SearchPreference.LOCAL ).getName() )
                .realtime( true )
                .id( request.getId() )
                .routing( request.getRouting() );

        final ActionFuture<GetResponse> response = client.get( getRequest );
        return () -> GetResultFactory.create( response.actionGet( request.getTimeout(), TimeUnit.SECONDS ), request.getReturnFields() );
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
                requireNonNullElse( requests.getSearchPreference(), SearchPreference.LOCAL ).getName() ).setRealtime( true );

        for ( final GetByIdRequest request : requests.getRequests() )
        {
            final StorageSource storageSource = request.getStorageSource();

            final MultiGetRequest.Item item =
                new MultiGetRequest.Item( storageSource.getStorageName().getName(), storageSource.getStorageType().getName(),
                                          request.getId() ).routing( request.getRouting() );

            multiGetRequestBuilder.add( item );
        }

        final ActionFuture<MultiGetResponse> response = this.client.multiGet( multiGetRequestBuilder.request() );
        final OptionalInt timeout = requests.getTimeout();
        final MultiGetItemResponse[] multiGetItemResponses =
            ( timeout.isPresent() ? response.actionGet( timeout.getAsInt(), TimeUnit.SECONDS ) : response.actionGet() ).getResponses();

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
    public boolean refresh( final StorageName storageName )
    {
        final RefreshResponse response = client.admin().indices().prepareRefresh( storageName.getName() ).execute().actionGet();
        return response.getSuccessfulShards() > 0 && response.getFailedShards() == 0;
    }

    @Reference
    public void setClient( final Client client )
    {
        this.client = client;
    }
}
