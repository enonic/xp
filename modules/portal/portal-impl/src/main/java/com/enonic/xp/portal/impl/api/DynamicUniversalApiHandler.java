package com.enonic.xp.portal.impl.api;

import java.util.Optional;
import java.util.Set;

import com.enonic.xp.api.ApiDescriptor;
import com.enonic.xp.web.sse.SseEvent;
import com.enonic.xp.portal.universalapi.OperationScoped;
import com.enonic.xp.portal.universalapi.UniversalApiHandler;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.websocket.WebSocketEvent;

public final class DynamicUniversalApiHandler
    implements UniversalApiHandler
{
    final UniversalApiHandler apiHandler;

    private final ApiDescriptor apiDescriptor;

    DynamicUniversalApiHandler( final UniversalApiHandler apiHandler, final ApiDescriptor apiDescriptor )
    {
        this.apiHandler = apiHandler;
        this.apiDescriptor = apiDescriptor;
    }

    @Override
    public WebResponse handle( WebRequest request )
    {
        return apiHandler.handle( request );
    }

    @Override
    public void onSocketEvent( final WebSocketEvent event )
    {
        apiHandler.onSocketEvent( event );
    }

    @Override
    public void onSseEvent( final SseEvent event )
    {
        apiHandler.onSseEvent( event );
    }

    /**
     * The scopes the API takes: the one it is registered with, or those its operations take.
     */
    public Set<String> getOperationScopes()
    {
        return apiHandler instanceof OperationScoped operationScoped
            ? operationScoped.getOperationScopes()
            : apiDescriptor.getScope().map( Set::of ).orElse( Set.of() );
    }

    /**
     * The scope a token needs for the request: that of the operation it asks for, as the handler says, or the one
     * the API is registered with.
     */
    public Optional<String> getRequiredScope( final WebRequest request )
    {
        return apiHandler instanceof OperationScoped operationScoped
            ? operationScoped.getRequiredScope( request )
            : apiDescriptor.getScope();
    }

    public ApiDescriptor getApiDescriptor()
    {
        return apiDescriptor;
    }
}
