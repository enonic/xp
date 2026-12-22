package com.enonic.xp.web.impl.serializer;

import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.enonic.xp.web.jetty.impl.JettyTestSupport;

import static org.assertj.core.api.Assertions.assertThat;

class QueryParametersJettyTest
    extends JettyTestSupport
{
    private static final String MALFORMED = "malformed";

    private static final List<String> QUERIES =
        List.of( "", "a=1", "a=1&a=2&b=3", "b=2&a=1&b=3&b=3", "a", "a=", "=v", "=", "&", "&&a=1&&", "a=1&", "a=1=2", "a==", "a=b=c&d",
                 "a+b=c+d", "a%20b=c%2Bd", "a=%26%3D%25%23", "%E2%82%AC=%F0%9F%98%80", "a=%e2%82%ac", "a=%C3%A6&%C3%A6=a", "a;b=1;c=2",
                 "a[]=1&a[]=2", "a.b=c&A.B=C", "a=%00", "a=%7F", "a=%09%0A", "?a=1", "a=/&b=:@!$'()*,", "a=\u00e6", "\u20ac=\u00e6",
                 "a=%u00e9", "a=%", "a=%4", "a=%zz", "a=%4g", "a=%g4", "%C3=1", "a=%C3x", "a=%C3&b=1", "a=%C3=", "a=%FF", "a=%ED%A0%80",
                 "a=%C0%80", "a=%E2%82", "a=%F4%90%80%80", "a=%C3%A9%", "a=1&b=%", "a=%E2%82%ACx%E2%82", "a=1&%", "%=1", "a=%+1" );

    @Override
    protected void configure()
    {
        addServlet( new HttpServlet()
        {
            @Override
            protected void doGet( final HttpServletRequest req, final HttpServletResponse res )
                throws IOException
            {
                res.setContentType( "text/plain" );
                res.setCharacterEncoding( "UTF-8" );
                res.getWriter().write( byContainer( req ) + "\n" + byXp( req ) );
            }
        }, "/q" );
    }

    @Test
    void queryStringsAreParsedTheWayTheContainerParsesThem()
        throws Exception
    {
        final Map<String, String> byContainer = new LinkedHashMap<>();
        final Map<String, String> byXp = new LinkedHashMap<>();

        for ( final String query : QUERIES )
        {
            final String response = get( "/q?" + query );
            if ( response.startsWith( "HTTP/1.1 200" ) )
            {
                final String[] lines = response.substring( response.indexOf( "\r\n\r\n" ) + 4 ).split( "\n", 2 );
                byContainer.put( query, lines[0] );
                byXp.put( query, lines[1] );
            }
        }

        assertThat( byXp ).isEqualTo( byContainer );
        assertThat( byXp ).hasSizeGreaterThan( 40 )
            .containsEntry( "b=2&a=1&b=3&b=3", "{b=[2, 3, 3], a=[1]}" )
            .containsEntry( "a+b=c+d", "{a b=[c d]}" )
            .containsEntry( "a=1=2", "{a=[1=2]}" )
            .containsEntry( "=v", "{=[v]}" )
            .containsEntry( "a=%zz", MALFORMED )
            .containsEntry( "a=%C3x", MALFORMED )
            .containsEntry( "a=%ED%A0%80", MALFORMED );
    }

    private String get( final String target )
        throws IOException
    {
        try ( Socket socket = new Socket( "localhost", this.server.getPort() ) )
        {
            final String request = "GET " + target + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n";
            socket.getOutputStream().write( request.getBytes( StandardCharsets.UTF_8 ) );
            return new String( socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8 );
        }
    }

    private static String byContainer( final HttpServletRequest req )
    {
        try
        {
            final Map<String, List<String>> params = new LinkedHashMap<>();
            req.getParameterMap().forEach( ( name, values ) -> params.put( name, Arrays.asList( values ) ) );
            return describe( params );
        }
        catch ( RuntimeException e )
        {
            return MALFORMED;
        }
    }

    private static String byXp( final HttpServletRequest req )
    {
        try
        {
            return describe( QueryParameters.parse( req.getQueryString() ).asMap() );
        }
        catch ( IllegalArgumentException e )
        {
            return MALFORMED;
        }
    }

    private static String describe( final Map<String, ? extends Iterable<String>> params )
    {
        final StringBuilder escaped = new StringBuilder();
        params.toString().chars().forEach( c -> {
            if ( c >= ' ' && c < 0x7F && c != '\\' )
            {
                escaped.append( (char) c );
            }
            else
            {
                escaped.append( String.format( "\\u%04x", c ) );
            }
        } );
        return escaped.toString();
    }
}
