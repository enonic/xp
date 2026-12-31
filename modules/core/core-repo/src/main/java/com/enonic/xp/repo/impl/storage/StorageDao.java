package com.enonic.xp.repo.impl.storage;

import java.util.List;
import java.util.function.Supplier;

import com.enonic.xp.repo.impl.StorageName;

public interface StorageDao
{
    String store( StoreRequest request );

    void store( IndexStoreRequest request );

    void storeDocuments( List<IndexStoreRequest> requests );

    void delete( DeleteRequests request );

    GetResult getById( GetByIdRequest request );

    Supplier<GetResult> getByIdAsync( GetByIdRequest request );

    List<GetResult> getByIds( GetByIdsRequest requests );

    void refresh( StorageName storageName );
}
