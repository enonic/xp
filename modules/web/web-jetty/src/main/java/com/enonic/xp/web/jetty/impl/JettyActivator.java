package com.enonic.xp.web.jetty.impl;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.util.List;

import org.eclipse.jetty.ee11.servlet.ServletContextHandler;
import org.eclipse.jetty.ee11.servlet.ServletHolder;
import org.eclipse.jetty.ee11.servlet.SessionHandler;
import org.eclipse.jetty.ee11.websocket.jakarta.server.config.JakartaWebSocketServletContainerInitializer;
import org.eclipse.jetty.server.Connector;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.handler.ContextHandlerCollection;
import org.eclipse.jetty.session.HouseKeeper;
import org.eclipse.jetty.util.thread.QueuedThreadPool;
import org.eclipse.jetty.util.thread.VirtualThreadPool;
import org.jspecify.annotations.Nullable;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;
import org.osgi.service.component.annotations.ReferencePolicyOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.binder.jetty.JettyConnectionMetrics;

import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.dispatch.DispatchServlet;
import com.enonic.xp.web.jetty.impl.configurator.ErrorHandlerConfigurator;
import com.enonic.xp.web.jetty.impl.configurator.GZipConfigurator;
import com.enonic.xp.web.jetty.impl.configurator.HttpConfigurator;
import com.enonic.xp.web.jetty.impl.configurator.MultipartConfigurator;
import com.enonic.xp.web.jetty.impl.configurator.RequestLogConfigurator;
import com.enonic.xp.web.jetty.impl.configurator.SessionConfigurator;
import com.enonic.xp.web.jetty.impl.session.JettySessionStoreConfigurator;
import com.enonic.xp.web.jetty.impl.websocket.WebSocketSessionTracker;
import com.enonic.xp.web.vhost.VirtualHostService;

@Component(immediate = true, configurationPid = "com.enonic.xp.web.jetty")
public final class JettyActivator
{
    private static final Logger LOG = LoggerFactory.getLogger( JettyActivator.class );

    private final BundleContext bundleContext;

    private final JettySessionStoreConfigurator jettySessionStoreConfigurator;

    private final List<DispatchServlet> dispatchServlets;

    private final WebSocketSessionTracker webSocketSessionTracker;

    private final JettyConfig config;

    private volatile Server server;

    private volatile ServiceRegistration<Server> serverServiceRegistration;

    @Reference(cardinality = ReferenceCardinality.OPTIONAL, policy = ReferencePolicy.DYNAMIC, policyOption = ReferencePolicyOption.GREEDY)
    private volatile @Nullable VirtualHostService virtualHostService;

    @Activate
    public JettyActivator( final JettyConfig config, final BundleContext bundleContext,
                           @Reference final JettySessionStoreConfigurator jettySessionStoreConfigurator,
                           @Reference final WebSocketSessionTracker webSocketSessionTracker,
                           @Reference final List<DispatchServlet> dispatchServlets )
    {
        this.config = config;
        this.bundleContext = bundleContext;
        this.jettySessionStoreConfigurator = jettySessionStoreConfigurator;
        this.webSocketSessionTracker = webSocketSessionTracker;
        this.dispatchServlets = dispatchServlets;
    }

    private boolean hasVirtualHosts( final String connector )
    {
        final VirtualHostService service = this.virtualHostService;
        return service != null && service.isEnabled() &&
            service.getVirtualHosts().stream().anyMatch( virtualHost -> connector.equals( virtualHost.getConnector() ) );
    }

    @Activate
    public void activate()
        throws Exception
    {
        final QueuedThreadPool threadPool =
            new QueuedThreadPool( config.threadPool_maxThreads(), config.threadPool_minThreads(), config.threadPool_idleTimeout() );
        if ( config.threadPool_virtualThreads() )
        {
            // Blocking request handling runs on virtual threads while the QueuedThreadPool keeps its
            // platform threads for the selectors/acceptors. VirtualThreadPool does not pool threads: it
            // names them (so they surface in thread dumps and the status reporter — jetty #11353) and,
            // when maxConcurrent > 0, caps concurrent virtual threads with a Semaphore so a load spike
            // cannot spawn unbounded threads and exhaust memory (Jetty threading guide). QueuedThreadPool
            // does not manage the executor it is handed, so add the pool as a managed bean to start and
            // stop it with the server.
            final VirtualThreadPool virtualThreadPool = new VirtualThreadPool();
            virtualThreadPool.setName( "xp-jetty-vt" );
            virtualThreadPool.setMaxConcurrentTasks( config.threadPool_virtualThreads_maxConcurrent() );
            threadPool.addBean( virtualThreadPool, true );
            threadPool.setVirtualThreadsExecutor( virtualThreadPool );
        }
        final Server server = new Server( threadPool );

        this.jettySessionStoreConfigurator.configure( server, sessionScavengeIntervalSeconds( config.session_timeout() ) );
        new HttpConfigurator( this::hasVirtualHosts ).configure( this.config, server );
        new RequestLogConfigurator().configure( this.config, server );
        new ErrorHandlerConfigurator().configure( server );

        final ContextHandlerCollection contexts = new ContextHandlerCollection();
        for ( DispatchServlet dispatchServlet : this.dispatchServlets )
        {
            final ServletContextHandler servletContextHandler = initServletContextHandler( dispatchServlet );
            if ( !DispatchConstants.STATISTICS_CONNECTOR.equals( dispatchServlet.getConnector() ) )
            {
                JakartaWebSocketServletContainerInitializer.configure( servletContextHandler,
                                                                       ( context, configurator ) -> configurator.setDefaultMaxSessionIdleTimeout(
                                                                           config.websocket_idleTimeout() ) );
            }
            contexts.addHandler( servletContextHandler );
        }

        server.setHandler( contexts );

        JettyConnectionMetrics.addToAllConnectors( server, Metrics.globalRegistry );

        this.server = server;

        this.server.start();

        publishWebPort( server, contexts );

        this.serverServiceRegistration = bundleContext.registerService( Server.class, this.server, null );

        LOG.info( "Started Jetty" );
        try
        {
            for ( final Connector connector : server.getConnectors() )
            {
                // report the address the server socket is actually bound to, e.g. "::" wildcard when host is not set
                if ( connector instanceof final ServerConnector serverConnector &&
                    serverConnector.getTransport() instanceof final ServerSocketChannel channel &&
                    channel.getLocalAddress() instanceof final InetSocketAddress socketAddress )
                {
                    LOG.info( "Listening on [{}:{}] ({})", socketAddress.getAddress().getHostAddress(), socketAddress.getPort(),
                              connectorLabel( serverConnector.getName() ) );
                }
            }
        }
        catch ( IOException e )
        {
            LOG.warn( "Could not report bound addresses", e );
        }
    }

    /**
     * Tells every connector's servlet context which port the web connector is bound to.
     */
    private static void publishWebPort( final Server server, final ContextHandlerCollection contexts )
    {
        for ( final Connector connector : server.getConnectors() )
        {
            if ( connector instanceof final ServerConnector serverConnector &&
                DispatchConstants.WEB_CONNECTOR.equals( serverConnector.getName() ) && serverConnector.getLocalPort() > 0 )
            {
                contexts.getHandlers()
                    .forEach( handler -> ( (ServletContextHandler) handler ).setAttribute( DispatchConstants.WEB_PORT_ATTRIBUTE,
                                                                                         serverConnector.getLocalPort() ) );
                return;
            }
        }
    }

    private static String connectorLabel( final String connectorName )
    {
        return switch ( connectorName )
        {
            case DispatchConstants.WEB_CONNECTOR -> "web";
            case DispatchConstants.MANAGEMENT_CONNECTOR -> "management";
            case DispatchConstants.STATISTICS_CONNECTOR -> "statistics";
            default -> connectorName;
        };
    }

    @Deactivate
    public void deactivate()
        throws Exception
    {
        this.serverServiceRegistration.unregister();
        // stopping the server stops the QueuedThreadPool, which stops the managed VirtualThreadPool bean
        this.server.stop();
        this.server.destroy();
        LOG.info( "Stopped Jetty" );
    }

    /**
     * Idle-expired sessions are only invalidated (firing session-end events, e.g. closing session-bound
     * WebSockets) when the session scavenger runs, so the sweep interval must stay shorter than the session
     * timeout: 1/10 of the timeout, clamped to [10 s, Jetty's default 10 min].
     */
    static int sessionScavengeIntervalSeconds( final int sessionTimeoutMinutes )
    {
        final int jettyDefaultSeconds = (int) ( HouseKeeper.DEFAULT_PERIOD_MS / 1000 );
        if ( sessionTimeoutMinutes <= 0 )
        {
            return jettyDefaultSeconds;
        }
        return Math.clamp( sessionTimeoutMinutes * 60L / 10, 10, jettyDefaultSeconds );
    }

    private ServletContextHandler initServletContextHandler( final DispatchServlet servlet )
    {
        final ServletContextHandler context = new ServletContextHandler( "/", ServletContextHandler.SESSIONS );
        final SessionHandler sessionHandler = context.getSessionHandler();

        // Close WebSocket sessions bound to an HTTP session when that session ends (logout or idle-timeout).
        context.addEventListener( this.webSocketSessionTracker );

        final ServletHolder holder = new ServletHolder( servlet );
        holder.setAsyncSupported( true );
        context.addServlet( holder, "/*" );
        context.setVirtualHosts( List.of( DispatchConstants.VIRTUAL_HOST_PREFIX + servlet.getConnector() ) );

        new SessionConfigurator().configure( config, sessionHandler );
        new GZipConfigurator().configure( config, context );
        if ( !DispatchConstants.STATISTICS_CONNECTOR.equals( servlet.getConnector() ) )
        {
            new MultipartConfigurator().configure( config, holder );
        }

        return context;
    }
}
