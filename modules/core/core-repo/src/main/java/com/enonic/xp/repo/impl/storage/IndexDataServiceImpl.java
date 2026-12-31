package com.enonic.xp.repo.impl.storage;

import java.util.Collection;
import java.util.stream.Collectors;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import com.enonic.xp.node.NodeId;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.ReturnFields;
import com.enonic.xp.repo.impl.ReturnValues;
import com.enonic.xp.repo.impl.StorageSource;
import com.enonic.xp.repo.impl.elasticsearch.document.IndexDocument;
import com.enonic.xp.repo.impl.repository.IndexNameResolver;
import com.enonic.xp.repo.impl.search.SearchStorageName;
import com.enonic.xp.repo.impl.search.SearchStorageType;

@Component
public class IndexDataServiceImpl
    implements IndexDataService
{
    private final StorageDao storageDao;

    @Activate
    public IndexDataServiceImpl( @Reference final StorageDao storageDao )
    {
        this.storageDao = storageDao;
    }

    @Override
    public ReturnValues get( final NodeId nodeId, final ReturnFields returnFields, final InternalContext context )
    {
        final GetResult result = storageDao.getById( createGetByIdRequest( nodeId, returnFields, context ) );

        return result.getReturnValues();
    }

    private GetByIdRequest createGetByIdRequest( final NodeId nodeId, final ReturnFields returnFields, final InternalContext context )
    {
        return GetByIdRequest.create()
            .storageSettings( StorageSource.create()
                                  .storageType( SearchStorageType.from( context.getBranch() ) )
                                  .storageName( SearchStorageName.from( context.getRepositoryId() ) )
                                  .build() )
            .searchPreference( context.getSearchPreference() )
            .returnFields( returnFields )
            .id( nodeId.toString() )
            .build();
    }

    @Override
    public void delete( final Collection<NodeId> nodeIds, final InternalContext context )
    {
        this.storageDao.delete( DeleteRequests.create()
                                    .settings( StorageSource.create()
                                                   .storageType( SearchStorageType.from( context.getBranch() ) )
                                                   .storageName( SearchStorageName.from( context.getRepositoryId() ) )
                                                   .build() )
                                    .ids( nodeIds.stream().map( NodeId::toString ).map( RoutableId::new ).collect( Collectors.toList() ) )
                                    .build() );
    }


    @Override
    public void store( final IndexDocument indexDocument, final InternalContext context )
    {
        this.storageDao.store( createStoreRequest( indexDocument, context ) );
    }

    @Override
    public void storeAll( final Collection<IndexDocument> indexDocuments, final InternalContext context )
    {
        this.storageDao.storeDocuments( indexDocuments.stream().map( document -> createStoreRequest( document, context ) ).toList() );
    }

    private static IndexStoreRequest createStoreRequest( final IndexDocument indexDocument, final InternalContext context )
    {
        return new IndexStoreRequest( indexDocument, context.getBranch().getValue(),
                                      IndexNameResolver.resolveSearchIndexName( context.getRepositoryId() ) );
    }

}
