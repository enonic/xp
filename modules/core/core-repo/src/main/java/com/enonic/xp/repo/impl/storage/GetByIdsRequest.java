package com.enonic.xp.repo.impl.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

import com.enonic.xp.repo.impl.SearchPreference;

public class GetByIdsRequest
{
    private final List<GetByIdRequest> requests = new ArrayList<>();

    private final SearchPreference searchPreference;

    private final OptionalInt timeout;

    public GetByIdsRequest( final SearchPreference searchPreference )
    {
        this( searchPreference, OptionalInt.empty() );
    }

    public GetByIdsRequest( final SearchPreference searchPreference, final int timeout )
    {
        this( searchPreference, OptionalInt.of( timeout ) );
    }

    private GetByIdsRequest( final SearchPreference searchPreference, final OptionalInt timeout )
    {
        this.searchPreference = searchPreference;
        this.timeout = timeout;
    }

    public GetByIdsRequest add( final GetByIdRequest request )
    {
        this.requests.add( request );
        return this;
    }

    public List<GetByIdRequest> getRequests()
    {
        return requests;
    }

    public OptionalInt getTimeout()
    {
        return timeout;
    }

    public SearchPreference getSearchPreference()
    {
        return searchPreference;
    }
}
