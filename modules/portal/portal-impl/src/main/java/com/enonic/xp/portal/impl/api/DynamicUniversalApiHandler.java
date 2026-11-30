package com.enonic.xp.portal.impl.api;

import java.util.Set;

import com.enonic.xp.api.ApiDescriptor;
import com.enonic.xp.web.sse.SseEvent;
import com.enonic.xp.portal.universalapi.UniversalApiHandler;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.websocket.WebSocketEvent;

public final class DynamicUniversalApiHandler
    implements UniversalApiHandler
{
    final UniversalApiHandler apiHandler;

    private final ApiDescriptor apiDescriptor;

    private final boolean requiresResourceToken;

    DynamicUniversalApiHandler( final UniversalApiHandler apiHandler, final ApiDescriptor apiDescriptor )
    {
        this( apiHandler, apiDescriptor, false );
    }

    DynamicUniversalApiHandler( final UniversalApiHandler apiHandler, final ApiDescriptor apiDescriptor,
                                final boolean requiresResourceToken )
    {
        this.apiHandler = apiHandler;
        this.apiDescriptor = apiDescriptor;
        this.requiresResourceToken = requiresResourceToken;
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
     * The scopes the API supports: the one it is registered with, or those the handler says.
     */
    @Override
    public Set<String> getSupportedScopes()
    {
        return apiDescriptor.getScope().isPresent() ? apiDescriptor.getSupportedScopes() : apiHandler.getSupportedScopes();
    }

    public boolean requiresResourceToken()
    {
        return requiresResourceToken;
    }

    public ApiDescriptor getApiDescriptor()
    {
        return apiDescriptor;
    }
}
