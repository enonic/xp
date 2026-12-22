package com.enonic.xp.web.impl.serializer;

import java.io.IOException;
import java.net.Socket;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import jakarta.servlet.MultipartConfigElement;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.jetty.impl.JettyTestSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WebSerializerServiceImplJettyTest
    extends JettyTestSupport
{
    private static final String MULTIPART_BOUNDARY = "xpBoundary";

    private static final String MULTIPART_BODY = "--" + MULTIPART_BOUNDARY + "\r\n" +
        "Content-Disposition: form-data; name=\"title\"\r\n\r\nHello\r\n" + "--" + MULTIPART_BOUNDARY + "--\r\n";

    @TempDir
    Path multipartStore;

    @Override
    protected void configure()
    {
        final WebSerializerServiceImpl service = new WebSerializerServiceImpl();
        addServlet( new HttpServlet()
        {
            @Override
            protected void service( final HttpServletRequest req, final HttpServletResponse res )
                throws IOException
            {
                final WebRequest webRequest = service.request( req );
                final int unread = req.getInputStream().readAllBytes().length;
                res.setContentType( "text/plain" );
                res.getWriter().write( webRequest.getParams() + " body=" + webRequest.getBody() + " multipart=" +
                                           webRequest.getMultipartForm().getSize() + " unread=" + unread );
            }
        }, "/r/*", new MultipartConfigElement( this.multipartStore.toString() ) );

        addServlet( new HttpServlet()
        {
            @Override
            protected void service( final HttpServletRequest req, final HttpServletResponse res )
                throws IOException
            {
                final WebRequest withoutBody = service.request( req );
                final WebRequest withBody = service.requestWithBody( req );
                res.setContentType( "text/plain" );
                res.getWriter().write( withoutBody.getParams() + " then " + describeParams( withBody ) );
            }
        }, "/both/*" );

        final WebSerializerConfig limit = mock( WebSerializerConfig.class );
        when( limit.http_maxRequestBodySize() ).thenReturn( 5L );
        final WebSerializerServiceImpl limited = new WebSerializerServiceImpl();
        limited.activate( limit );
        addServlet( new HttpServlet()
        {
            @Override
            protected void service( final HttpServletRequest req, final HttpServletResponse res )
                throws IOException
            {
                final WebRequest webRequest = limited.requestWithBody( req );
                res.setContentType( "text/plain" );
                res.getWriter().write( describeBody( webRequest::getBody ) + " then " +
                                           describeBody( () -> webRequest.getBody( 11 ).orElse( null ) ) + " then " +
                                           describeBody( webRequest::getBody ) + " then " +
                                           describeBody( () -> webRequest.getBody( 1 ).orElse( null ) ) );
            }
        }, "/limit/*" );
    }

    private static String describeBody( final Supplier<Object> body )
    {
        try
        {
            return String.valueOf( body.get() );
        }
        catch ( WebException e )
        {
            return e.getStatus().toString();
        }
    }

    private static String describeParams( final WebRequest webRequest )
    {
        try
        {
            return webRequest.getParams().toString();
        }
        catch ( WebException e )
        {
            return e.getStatus().toString();
        }
    }

    @Test
    void requestTakesQueryParameters()
        throws Exception
    {
        final HttpResponse<String> response = callRequest( newRequest( "/r/x?a=1&a=2&b=%C3%A6" ).GET().build() );

        assertThat( response.statusCode() ).isEqualTo( 200 );
        assertThat( response.body() ).isEqualTo( "{a=[1, 2], b=[\u00e6]} body=null multipart=0 unread=0" );
    }

    @Test
    void requestTakesFormFields()
        throws Exception
    {
        final HttpResponse<String> response = callRequest( newRequest( "/r/x?a=1" ).header( "Content-Type", "application/x-www-form-urlencoded" )
                                                               .POST( HttpRequest.BodyPublishers.ofString( "a=2&b=3" ) )
                                                               .build() );

        assertThat( response.statusCode() ).isEqualTo( 200 );
        assertThat( response.body() ).isEqualTo( "{a=[1, 2], b=[3]} body=null multipart=0 unread=0" );
    }

    @Test
    void requestLeavesTextBodyUnread()
        throws Exception
    {
        final HttpResponse<String> response = callRequest(
            newRequest( "/r/x?a=1" ).header( "Content-Type", "text/plain" ).POST( HttpRequest.BodyPublishers.ofString( "Hello" ) ).build() );

        assertThat( response.statusCode() ).isEqualTo( 200 );
        assertThat( response.body() ).isEqualTo( "{a=[1]} body=null multipart=0 unread=5" );
    }

    @Test
    void requestLeavesMultipartUnparsed()
        throws Exception
    {
        final HttpResponse<String> response = callRequest(
            newRequest( "/r/x?a=1" ).header( "Content-Type", "multipart/form-data; boundary=" + MULTIPART_BOUNDARY )
                .POST( HttpRequest.BodyPublishers.ofString( MULTIPART_BODY ) )
                .build() );

        assertThat( response.statusCode() ).isEqualTo( 200 );
        assertThat( response.body() ).isEqualTo( "{a=[1]} body=null multipart=0 unread=" + MULTIPART_BODY.length() );
    }

    @Test
    void requestLeavesOutAQueryThatCanNotBeRead()
        throws Exception
    {
        final String response = raw( "GET /r/x?a=1&b=%zz HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n" );

        assertThat( response ).startsWith( "HTTP/1.1 200 " ).endsWith( "{} body=null multipart=0 unread=0" );
    }

    @Test
    void requestLeavesOutAFormThatCanNotBeRead()
        throws Exception
    {
        final String response = raw( "POST /r/x?q=1 HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n" +
                                         "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: 5\r\n\r\na=%zz" );

        assertThat( response ).startsWith( "HTTP/1.1 200 " ).contains( "{q=[1]} body=null multipart=0" );
    }

    @Test
    void requestWithBodyReportsAFormThatARequestWithoutBodyCouldNotRead()
        throws Exception
    {
        final String response = raw( "POST /both/x?q=1 HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n" +
                                         "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: 5\r\n\r\na=%zz" );

        assertThat( response ).startsWith( "HTTP/1.1 200 " ).endsWith( "{q=[1]} then 400" );
    }

    @Test
    void requestWithBodyReportsAQueryThatARequestWithoutBodyLeftOut()
        throws Exception
    {
        final String response = raw( "GET /both/x?a=%zz HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n" );

        assertThat( response ).startsWith( "HTTP/1.1 200 " ).endsWith( "{} then 400" );
    }

    @Test
    void requestsOfOneServletRequestTakeTheSameFormFields()
        throws Exception
    {
        final HttpResponse<String> response = callRequest(
            newRequest( "/both/x?a=1" ).header( "Content-Type", "application/x-www-form-urlencoded" )
                .POST( HttpRequest.BodyPublishers.ofString( "a=2&b=3" ) )
                .build() );

        assertThat( response.body() ).isEqualTo( "{a=[1, 2], b=[3]} then {a=[1, 2], b=[3]}" );
    }

    @Test
    void bodyWithinTheDefaultLimitIsRead()
        throws Exception
    {
        final HttpResponse<String> response = callRequest(
            newRequest( "/limit/x" ).header( "Content-Type", "text/plain" ).POST( HttpRequest.BodyPublishers.ofString( "Hello" ) ).build() );

        assertThat( response.body() ).isEqualTo( "Hello then Hello then Hello then Hello" );
    }

    @Test
    void bodyOfADeclaredSizeOverTheDefaultLimitIsReadWithALargerLimit()
        throws Exception
    {
        final HttpResponse<String> response = callRequest( newRequest( "/limit/x" ).header( "Content-Type", "text/plain" )
                                                               .POST( HttpRequest.BodyPublishers.ofString( "Hello World" ) )
                                                               .build() );

        assertThat( response.body() ).isEqualTo( "413 then Hello World then Hello World then Hello World" );
    }

    @Test
    void bodyOfAnUndeclaredSizeOverTheDefaultLimitIsGone()
        throws Exception
    {
        final String response = raw( "POST /limit/x HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n" +
                                         "Content-Type: text/plain\r\nTransfer-Encoding: chunked\r\n\r\nb\r\nHello World\r\n0\r\n\r\n" );

        assertThat( response ).startsWith( "HTTP/1.1 200 " ).endsWith( "413 then 413 then 413 then 413" );
    }

    @Test
    void bodyOverTheLimitOfTheCallIsRejected()
        throws Exception
    {
        final HttpResponse<String> response = callRequest( newRequest( "/limit/x" ).header( "Content-Type", "text/plain" )
                                                               .POST( HttpRequest.BodyPublishers.ofString( "Hello World!" ) )
                                                               .build() );

        assertThat( response.body() ).isEqualTo( "413 then 413 then 413 then 413" );
    }

    private String raw( final String request )
        throws IOException
    {
        try ( Socket socket = new Socket( "localhost", this.server.getPort() ) )
        {
            socket.getOutputStream().write( request.getBytes( StandardCharsets.UTF_8 ) );
            return new String( socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8 );
        }
    }
}
