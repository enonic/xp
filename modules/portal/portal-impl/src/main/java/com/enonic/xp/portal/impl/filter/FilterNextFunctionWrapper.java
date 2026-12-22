package com.enonic.xp.portal.impl.filter;

import java.util.Objects;
import java.util.function.Function;

import com.enonic.xp.portal.PortalRequest;
import com.enonic.xp.portal.PortalResponse;
import com.enonic.xp.portal.impl.PortalRequestHelper;
import com.enonic.xp.portal.impl.mapper.PortalRequestMapper;
import com.enonic.xp.portal.impl.mapper.PortalResponseMapper;
import com.enonic.xp.portal.script.PortalScriptService;
import com.enonic.xp.resource.ResourceKey;
import com.enonic.xp.resource.ResourceProblemException;
import com.enonic.xp.script.ScriptValue;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.handler.WebHandlerChain;

public final class FilterNextFunctionWrapper
    implements Function<Object, Object>
{
    private static final ScopedValue<FilterNextFunctionWrapper> RUNNING = ScopedValue.newInstance();

    private final WebHandlerChain webHandlerChain;

    private final PortalRequest request;

    private final PortalRequestMapper requestMapper;

    private final WebResponse response;

    private final ResourceKey script;

    private final PortalScriptService scriptService;

    private final PortalRequestRerouter rerouter;

    private boolean functionWasCalled;

    private FilterNextFunctionWrapper outer;

    public FilterNextFunctionWrapper( WebHandlerChain webHandlerChain, PortalRequest request, PortalRequestMapper requestMapper,
                                      WebResponse response, ResourceKey script, final PortalScriptService scriptService,
                                      final PortalRequestRerouter rerouter )
    {
        this.webHandlerChain = webHandlerChain;
        this.response = response;
        this.request = request;
        this.requestMapper = requestMapper;
        this.script = script;
        this.scriptService = scriptService;
        this.rerouter = rerouter;
    }

    @Override
    public Object apply( final Object scriptRequestObject )
    {
        if ( functionWasCalled )
        {
            throw scriptError( "Filter 'next' function was called multiple times", null );
        }
        functionWasCalled = true;

        ScriptValue scriptRequestParam = scriptService.toScriptValue( this.script, scriptRequestObject );
        try
        {
            this.outer = RUNNING.isBound() ? RUNNING.get() : null;
            final PortalRequest portalRequest =
                new PortalRequestSerializer( request, scriptRequestParam, this::captureParams ).serialize();

            if ( !Objects.equals( portalRequest.getContentPath(), request.getContentPath() ) &&
                PortalRequestHelper.isSiteBase( portalRequest ) )
            {
                rerouter.reroute( portalRequest );
            }

            final WebResponse newResponse =
                ScopedValue.where( RUNNING, this ).call( () -> webHandlerChain.handle( portalRequest, response ) );
            final PortalResponseMapper response = new PortalResponseMapper( (PortalResponse) newResponse );
            return scriptService.toNativeObject( this.script, response );
        }
        catch ( ResourceProblemException | WebException e )
        {
            throw e;
        }
        catch ( Exception e )
        {
            throw scriptError( "Error executing filter script: " + script, e );
        }
    }

    private void captureParams()
    {
        for ( FilterNextFunctionWrapper wrapper = this; wrapper != null; wrapper = wrapper.outer )
        {
            wrapper.requestMapper.captureParams();
        }
    }

    private ResourceProblemException scriptError( final String message, final Throwable cause )
    {
        return ResourceProblemException.create().
            resource( script ).
            cause( cause ).
            message( message ).
            build();
    }
}
