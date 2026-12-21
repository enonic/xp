package com.enonic.xp.portal.impl.api;

import java.util.Optional;
import java.util.Set;

import org.osgi.service.component.ComponentServiceObjects;

import com.enonic.xp.api.ApiDescriptor;
import com.enonic.xp.portal.universalapi.UniversalApiHandler;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.sse.SseEvent;
import com.enonic.xp.web.websocket.WebSocketEvent;

/**
 * An API handler registered as a service, described by the properties of its registration. The handler itself is taken from the
 * service registry on first use and given back on {@link #release()}.
 */
public final class DynamicUniversalApiHandler
    implements UniversalApiHandler
{
    private final ComponentServiceObjects<UniversalApiHandler> serviceObjects;

    private final ApiDescriptor apiDescriptor;

    private UniversalApiHandler apiHandler;

    private boolean released;

    DynamicUniversalApiHandler( final ComponentServiceObjects<UniversalApiHandler> serviceObjects, final ApiDescriptor apiDescriptor )
    {
        this.serviceObjects = serviceObjects;
        this.apiDescriptor = apiDescriptor;
    }

    @Override
    public WebResponse handle( WebRequest request )
    {
        return apiHandler().handle( request );
    }

    @Override
    public void onSocketEvent( final WebSocketEvent event )
    {
        apiHandler().onSocketEvent( event );
    }

    @Override
    public void onSseEvent( final SseEvent event )
    {
        apiHandler().onSseEvent( event );
    }

    /**
     * The scopes the API supports: the one it is registered with, or those the handler says, none when the handler is not
     * available.
     */
    @Override
    public Set<String> getSupportedScopes()
    {
        if ( apiDescriptor.getScope().isPresent() )
        {
            return apiDescriptor.getSupportedScopes();
        }
        return takeApiHandler().map( UniversalApiHandler::getSupportedScopes ).orElse( Set.of() );
    }

    public ApiDescriptor getApiDescriptor()
    {
        return apiDescriptor;
    }

    boolean isRegisteredAs( final ComponentServiceObjects<UniversalApiHandler> serviceObjects )
    {
        return this.serviceObjects.getServiceReference().equals( serviceObjects.getServiceReference() );
    }

    /**
     * Gives the handler back to the service registry, when it was taken. A released handler is never taken again.
     */
    void release()
    {
        final UniversalApiHandler handler;
        synchronized ( this )
        {
            released = true;
            handler = apiHandler;
            apiHandler = null;
        }
        if ( handler != null )
        {
            serviceObjects.ungetService( handler );
        }
    }

    private UniversalApiHandler apiHandler()
    {
        return takeApiHandler().orElseThrow(
            () -> new IllegalStateException( "API handler " + apiDescriptor.getKey() + " is not available" ) );
    }

    private Optional<UniversalApiHandler> takeApiHandler()
    {
        synchronized ( this )
        {
            if ( apiHandler != null )
            {
                return Optional.of( apiHandler );
            }
            if ( released )
            {
                return Optional.empty();
            }
        }
        final UniversalApiHandler taken = serviceObjects.getService();
        if ( taken == null )
        {
            return Optional.empty();
        }
        final boolean kept;
        final UniversalApiHandler current;
        synchronized ( this )
        {
            kept = apiHandler == null && !released;
            if ( kept )
            {
                apiHandler = taken;
            }
            current = apiHandler;
        }
        if ( !kept )
        {
            serviceObjects.ungetService( taken );
        }
        return Optional.ofNullable( current );
    }
}
