package com.enonic.xp.web.jetty.impl.configurator;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;

import org.eclipse.jetty.ee11.servlet.ServletContextHandler;
import org.eclipse.jetty.ee11.servlet.ServletHolder;
import org.eclipse.jetty.server.Connector;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.jetty.impl.JettyConfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ForwardedHeadersIntegrationTest
{
    private Server server;

    @AfterEach
    void stop()
        throws Exception
    {
        server.stop();
    }

    @Test
    void forwardedHeadersAreAppliedOnTheWebConnector()
        throws Exception
    {
        start( "", false, true, Set.of() );

        assertThat( get( DispatchConstants.WEB_CONNECTOR, "X-Forwarded-Host: www.example.com", "X-Forwarded-Proto: https",
                         "X-Forwarded-For: 192.0.2.7" ) ).isEqualTo( "https://www.example.com 192.0.2.7 forwarded=true" );
    }

    @Test
    void requestWithoutForwardedHeadersIsNotForwarded()
        throws Exception
    {
        start( "", false, true, Set.of() );

        assertThat( get( DispatchConstants.WEB_CONNECTOR ) ).isEqualTo( "http://direct.example 127.0.0.1 forwarded=null" );
    }

    @Test
    void headersNoProxyIsExpectedToSendAreNotRead()
        throws Exception
    {
        start( "", false, true, Set.of() );

        assertThat( get( DispatchConstants.WEB_CONNECTOR, "X-Forwarded-Server: other.example", "X-Proxied-Https: on", "Proxy-ssl-id: 1",
                         "Proxy-auth-cert: 2" ) ).isEqualTo( "http://direct.example 127.0.0.1 forwarded=null" );
    }

    @Test
    void forwardedHeaderIsNotReadByDefault()
        throws Exception
    {
        start( "", false, true, Set.of() );

        assertThat( get( DispatchConstants.WEB_CONNECTOR, "Forwarded: for=192.0.2.7;host=www.example.com;proto=https" ) ).isEqualTo(
            "http://direct.example 127.0.0.1 forwarded=null" );
    }

    @Test
    void forwardedHeaderReplacesXForwardedHeadersWhenSelected()
        throws Exception
    {
        start( "", true, true, Set.of() );

        assertThat( get( DispatchConstants.WEB_CONNECTOR, "Forwarded: for=192.0.2.7;host=www.example.com;proto=https" ) ).isEqualTo(
            "https://www.example.com 192.0.2.7 forwarded=true" );
        assertThat( get( DispatchConstants.WEB_CONNECTOR, "X-Forwarded-Host: www.example.com", "X-Proxied-Https: on" ) ).isEqualTo(
            "http://direct.example 127.0.0.1 forwarded=null" );
    }

    @Test
    void hostAndPortAreNotReadFromForwardedHeadersWhenSwitchedOff()
        throws Exception
    {
        start( "", false, false, Set.of() );

        assertThat( get( DispatchConstants.WEB_CONNECTOR, "X-Forwarded-Host: other.example", "X-Forwarded-Port: 4848",
                         "X-Forwarded-Proto: https", "X-Forwarded-For: 192.0.2.7" ) ).isEqualTo(
            "https://direct.example 192.0.2.7 forwarded=true" );
        assertThat( port( DispatchConstants.WEB_CONNECTOR, "X-Forwarded-Host: other.example", "X-Forwarded-Port: 4848",
                          "X-Forwarded-Proto: https" ) ).isEqualTo( "443" );
        assertThat( get( DispatchConstants.WEB_CONNECTOR, "X-Forwarded-Host: other.example", "X-Forwarded-Port: 4848" ) ).isEqualTo(
            "http://direct.example 127.0.0.1 forwarded=null" );
    }

    @Test
    void connectorWithoutVirtualHostsDoesNotReadForwardedHeaders()
        throws Exception
    {
        start( "", false, true, Set.of( DispatchConstants.STATISTICS_CONNECTOR ) );

        assertThat( get( DispatchConstants.MANAGEMENT_CONNECTOR, "X-Forwarded-Host: www.example.com" ) ).isEqualTo(
            "http://direct.example 127.0.0.1 forwarded=null" );
        assertThat( get( DispatchConstants.STATISTICS_CONNECTOR, "X-Forwarded-Host: www.example.com" ) ).isEqualTo(
            "http://www.example.com 127.0.0.1 forwarded=true" );
    }

    @Test
    void forwardedHeadersFromAnUntrustedPeerAreNotRead()
        throws Exception
    {
        start( "10.0.0.0/8", false, true, Set.of() );

        assertThat( get( DispatchConstants.WEB_CONNECTOR, "X-Forwarded-Host: www.example.com" ) ).isEqualTo(
            "http://direct.example 127.0.0.1 forwarded=null" );
    }

    @Test
    void forwardedHeadersFromATrustedPeerAreRead()
        throws Exception
    {
        start( "127.0.0.1", false, true, Set.of() );

        assertThat( get( DispatchConstants.WEB_CONNECTOR, "X-Forwarded-Host: www.example.com" ) ).isEqualTo(
            "http://www.example.com 127.0.0.1 forwarded=true" );
    }

    private void start( final String trustedProxies, final boolean rfc7239, final boolean host,
                        final Set<String> connectorsWithVirtualHosts )
        throws Exception
    {
        final JettyConfig config = mock( JettyConfig.class );
        when( config.http_enabled() ).thenReturn( true );
        when( config.host() ).thenReturn( "127.0.0.1" );
        when( config.http_web_port() ).thenReturn( 0 );
        when( config.http_management_port() ).thenReturn( 0 );
        when( config.http_statistics_port() ).thenReturn( 0 );
        when( config.timeout() ).thenReturn( 60000 );
        when( config.http_requestHeaderSize() ).thenReturn( 32 * 1024 );
        when( config.http_responseHeaderSize() ).thenReturn( 32 * 1024 );
        when( config.http_forwarded_trustedProxies() ).thenReturn( trustedProxies );
        when( config.http_forwarded_rfc7239() ).thenReturn( rfc7239 );
        when( config.http_forwarded_host() ).thenReturn( host );

        server = new Server();
        new HttpConfigurator( connectorsWithVirtualHosts::contains ).configure( config, server );

        final ServletContextHandler context = new ServletContextHandler();
        context.addServlet( new ServletHolder( new EchoServlet() ), "/*" );
        server.setHandler( context );
        server.start();
    }

    private String port( final String connectorName, final String... headers )
        throws IOException
    {
        final String[] withPort = Arrays.copyOf( headers, headers.length + 1 );
        withPort[headers.length] = "X-Echo: port";
        return get( connectorName, withPort );
    }

    private String get( final String connectorName, final String... headers )
        throws IOException
    {
        int port = -1;
        for ( final Connector connector : server.getConnectors() )
        {
            if ( connectorName.equals( connector.getName() ) )
            {
                port = ( (ServerConnector) connector ).getLocalPort();
            }
        }
        try (Socket socket = new Socket( "127.0.0.1", port ))
        {
            final StringBuilder request = new StringBuilder( "GET / HTTP/1.1\r\nHost: direct.example\r\nConnection: close\r\n" );
            for ( final String header : headers )
            {
                request.append( header ).append( "\r\n" );
            }
            final OutputStream out = socket.getOutputStream();
            out.write( request.append( "\r\n" ).toString().getBytes( StandardCharsets.ISO_8859_1 ) );
            out.flush();
            final String response = new String( socket.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1 );
            return response.substring( response.indexOf( "\r\n\r\n" ) + 4 );
        }
    }

    private static final class EchoServlet
        extends HttpServlet
    {
        @Override
        protected void doGet( final HttpServletRequest req, final HttpServletResponse res )
            throws IOException
        {
            if ( "port".equals( req.getHeader( "X-Echo" ) ) )
            {
                res.getWriter().print( req.getServerPort() );
                return;
            }
            res.getWriter()
                .print( req.getScheme() + "://" + req.getServerName() + " " + req.getRemoteAddr() + " forwarded=" +
                            req.getAttribute( DispatchConstants.FORWARDED_ATTRIBUTE ) );
        }
    }
}
