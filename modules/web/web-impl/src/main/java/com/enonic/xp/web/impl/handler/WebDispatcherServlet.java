package com.enonic.xp.web.impl.handler;

import java.io.IOException;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;

import jakarta.servlet.Servlet;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.enonic.xp.annotation.Order;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.exception.ExceptionRenderer;
import com.enonic.xp.web.handler.WebHandler;
import com.enonic.xp.web.serializer.WebSerializerService;
import com.enonic.xp.web.sse.SseConfig;
import com.enonic.xp.web.websocket.WebSocketContext;
import com.enonic.xp.web.websocket.WebSocketContextFactory;

@Component(immediate = true, service = Servlet.class, property = {"connector=xp"})
@Order(100)
@WebServlet("/*")
public final class WebDispatcherServlet
    extends HttpServlet
{
    private final WebDispatcher webDispatcher;

    private final ExceptionRenderer exceptionRenderer;

    private final WebSocketContextFactory webSocketContextFactory;

    private final WebSerializerService webSerializerService;

    @Activate
    public WebDispatcherServlet( @Reference final WebDispatcher webDispatcher, @Reference final ExceptionRenderer exceptionRenderer,
                                 @Reference final WebSocketContextFactory webSocketContextFactory,
                                 @Reference final WebSerializerService webSerializerService )
    {
        this.webDispatcher = webDispatcher;
        this.exceptionRenderer = exceptionRenderer;
        this.webSocketContextFactory = webSocketContextFactory;
        this.webSerializerService = webSerializerService;
    }

    @Override
    protected void service( final HttpServletRequest req, final HttpServletResponse res )
        throws ServletException, IOException
    {
        WebRequest webRequest = null;
        WebResponse webResponse;
        try
        {
            webRequest = webSerializerService.requestWithBody( req );
            final WebSocketContext webSocketContext = this.webSocketContextFactory.newContext( req, res );
            webRequest.setWebSocketContext( webSocketContext );

            webResponse = exceptionRenderer.maybeThrow( webRequest, webDispatcher.dispatch( webRequest, WebResponse.create().build() ) );
        }
        catch ( Exception e )
        {
            if ( webRequest == null )
            {
                webRequest = new WebRequest();
                webRequest.setRawRequest( req );
            }
            webResponse = exceptionRenderer.render( webRequest, e );
        }
        finally
        {
            if ( webRequest != null )
            {
                webRequest.discardUnreadBody();
            }
        }

        if ( webRequest.getWebSocketContext() != null && webResponse.getWebSocket() != null )
        {
            return;
        }

        final SseConfig sseConfig = webResponse.getSse();
        if ( sseConfig != null )
        {
            return;
        }

        webSerializerService.response( webRequest, webResponse, res );
    }

    @Reference(cardinality = ReferenceCardinality.MULTIPLE, policy = ReferencePolicy.DYNAMIC)
    public void addWebHandler( final WebHandler webHandler )
    {
        this.webDispatcher.add( webHandler );
    }

    public void removeWebHandler( final WebHandler webHandler )
    {
        this.webDispatcher.remove( webHandler );
    }
}
