package com.enonic.xp.web.impl.serializer;

import java.io.IOException;
import java.net.Socket;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.google.common.io.CharStreams;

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

        addServlet( new HttpServlet()
        {
            @Override
            protected void service( final HttpServletRequest req, final HttpServletResponse res )
                throws IOException
            {
                final WebRequest webRequest = service.requestWithBody( req );
                res.setContentType( "text/plain" );
                res.getWriter().write( describeForm( webRequest ) + " then " + describeForm( webRequest ) + " then " +
                                           describeParams( webRequest ) + " then " + describeParams( webRequest ) );
            }
        }, "/form/*", new MultipartConfigElement( this.multipartStore.toString() ) );

        addServlet( new HttpServlet()
        {
            @Override
            protected void service( final HttpServletRequest req, final HttpServletResponse res )
                throws IOException
            {
                final WebRequest webRequest = service.requestWithBody( req );
                res.setContentType( "text/plain" );
                res.getWriter().write( webRequest.getContentType() + " has body " + describeBody( webRequest::getBody ) + " then " +
                                           describeBody( () -> webRequest.getBody( 1000 ).orElse( null ) ) + " and params " +
                                           describeParams( webRequest ) );
            }
        }, "/charset/*" );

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
                res.setCharacterEncoding( "UTF-8" );
                res.getWriter().write( describeBody( webRequest::getBody ) + " then " +
                                           describeBody( () -> webRequest.getBody( 11 ).orElse( null ) ) + " then " +
                                           describeBody( webRequest::getBody ) + " then " +
                                           describeBody( () -> webRequest.getBody( 1 ).orElse( null ) ) );
            }
        }, "/limit/*" );

        addServlet( new HttpServlet()
        {
            @Override
            protected void service( final HttpServletRequest req, final HttpServletResponse res )
                throws IOException
            {
                final WebRequest webRequest = limited.requestWithBody( req );
                res.setContentType( "text/plain" );
                res.setCharacterEncoding( "UTF-8" );
                res.getWriter().write( describeBody( () -> webRequest.getBody( 11 ).orElse( null ) ) + " then " +
                                           describeBody( webRequest::getBody ) + " then " +
                                           describeBody( () -> webRequest.getBody( 100 ).orElse( null ) ) );
            }
        }, "/raised/*" );

        addServlet( new HttpServlet()
        {
            @Override
            protected void service( final HttpServletRequest req, final HttpServletResponse res )
                throws IOException
            {
                final String body = "/reader".equals( req.getPathInfo() )
                    ? CharStreams.toString( req.getReader() )
                    : service.requestWithBody( req ).getBodyAsString();
                res.setContentType( "text/plain" );
                res.setCharacterEncoding( "UTF-8" );
                res.getWriter().write( body );
            }
        }, "/decode/*" );
    }

    private static Stream<Arguments> encodedBodies()
    {
        final String text = "H\u00e9\u20ac";
        return Stream.of( Arguments.of( "text/plain", text.getBytes( StandardCharsets.UTF_8 ) ),
                          Arguments.of( "text/plain", new byte[]{'H', (byte) 0xE9, (byte) 0x80, (byte) 0xFF} ),
                          Arguments.of( "text/plain; charset=UTF-8", text.getBytes( StandardCharsets.UTF_8 ) ),
                          Arguments.of( "text/plain; charset=\"utf-8\"", text.getBytes( StandardCharsets.UTF_8 ) ),
                          Arguments.of( "text/plain; charset=UTF-8", new byte[]{'H', (byte) 0xFF, (byte) 0xC3} ),
                          Arguments.of( "text/plain; charset=UTF-16", text.getBytes( StandardCharsets.UTF_16 ) ),
                          Arguments.of( "text/plain; charset=UTF-16LE", text.getBytes( StandardCharsets.UTF_16LE ) ),
                          Arguments.of( "text/plain; charset=windows-1252", new byte[]{'H', (byte) 0xE9, (byte) 0x80} ),
                          Arguments.of( "text/csv", text.getBytes( StandardCharsets.UTF_8 ) ),
                          Arguments.of( "text/html", text.getBytes( StandardCharsets.UTF_8 ) ),
                          Arguments.of( "text/xml", text.getBytes( StandardCharsets.UTF_8 ) ),
                          Arguments.of( "application/json", text.getBytes( StandardCharsets.UTF_8 ) ),
                          Arguments.of( "application/json; charset=ISO-8859-1", new byte[]{'H', (byte) 0xE9} ) );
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

    private static String describeForm( final WebRequest webRequest )
    {
        try
        {
            return "form of " + webRequest.getMultipartForm().getSize();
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
    void multipartFieldsAreAmongTheParamsOnceTheFormIsParsed()
        throws Exception
    {
        final HttpResponse<String> response = callRequest(
            newRequest( "/form/x?a=1" ).header( "Content-Type", "multipart/form-data; boundary=" + MULTIPART_BOUNDARY )
                .POST( HttpRequest.BodyPublishers.ofString( MULTIPART_BODY ) )
                .build() );

        assertThat( response.body() ).isEqualTo( "form of 1 then form of 1 then {a=[1], title=[Hello]} then {a=[1], title=[Hello]}" );
    }

    @Test
    void multipartFormOfARequestWithAnUnreadableQueryIsParsed()
        throws Exception
    {
        final String response = raw( "POST /form/x?a=%zz HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n" +
                                         "Content-Type: multipart/form-data; boundary=" + MULTIPART_BOUNDARY + "\r\nContent-Length: " +
                                         MULTIPART_BODY.length() + "\r\n\r\n" + MULTIPART_BODY );

        assertThat( response ).startsWith( "HTTP/1.1 200 " ).endsWith( "form of 1 then form of 1 then 400 then 400" );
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
    void bodyOfADeclaredSizeOverTheDefaultLimitIsRejectedForEveryLaterCall()
        throws Exception
    {
        assertThat( postWithDeclaredSize( "/limit/x", "Hello World" ) ).isEqualTo( "413 then 413 then 413 then 413" );
    }

    @Test
    void bodyOfAnUndeclaredSizeOverTheDefaultLimitIsRejectedForEveryLaterCall()
        throws Exception
    {
        assertThat( postWithUndeclaredSize( "/limit/x", "Hello World" ) ).isEqualTo( "413 then 413 then 413 then 413" );
    }

    @Test
    void bodyOfADeclaredSizeWithinTheLimitOfTheFirstCallIsReadForEveryLaterCall()
        throws Exception
    {
        assertThat( postWithDeclaredSize( "/raised/x", "Hello World" ) ).isEqualTo( "Hello World then Hello World then Hello World" );
    }

    @Test
    void bodyOfAnUndeclaredSizeWithinTheLimitOfTheFirstCallIsReadForEveryLaterCall()
        throws Exception
    {
        assertThat( postWithUndeclaredSize( "/raised/x", "Hello World" ) ).isEqualTo( "Hello World then Hello World then Hello World" );
    }

    @Test
    void bodyOfADeclaredSizeOverTheLimitOfTheFirstCallIsRejectedForEveryLaterCall()
        throws Exception
    {
        assertThat( postWithDeclaredSize( "/raised/x", "Hello World!" ) ).isEqualTo( "413 then 413 then 413" );
    }

    @Test
    void bodyOfAnUndeclaredSizeOverTheLimitOfTheFirstCallIsRejectedForEveryLaterCall()
        throws Exception
    {
        assertThat( postWithUndeclaredSize( "/raised/x", "Hello World!" ) ).isEqualTo( "413 then 413 then 413" );
    }

    @ParameterizedTest
    @MethodSource("encodedBodies")
    void bodyIsDecodedAsTheServletReaderDecodesIt( final String contentType, final byte[] body )
        throws Exception
    {
        final String decodedByTheServletReader = callRequest( post( "/decode/reader", contentType, body ) ).body();

        assertThat( callRequest( post( "/decode/request", contentType, body ) ).body() ).isEqualTo( decodedByTheServletReader );
    }

    @Test
    void bodyWithoutACharsetIsDecodedWithTheDefaultOfItsContentType()
        throws Exception
    {
        final byte[] utf8 = "H\u00e9".getBytes( StandardCharsets.UTF_8 );

        assertThat( callRequest( post( "/decode/request", "text/plain", utf8 ) ).body() ).isEqualTo( "H\u00c3\u00a9" );
        assertThat( callRequest( post( "/decode/request", "application/json", utf8 ) ).body() ).isEqualTo( "H\u00e9" );
    }

    @Test
    void limitCountsTheBytesOfASingleByteEncoding()
        throws Exception
    {
        final String fiveBytes = "\u00e9\u00e9\u00e9\u00e9\u00e9";

        final HttpResponse<String> response =
            callRequest( post( "/limit/x", "text/plain; charset=ISO-8859-1", fiveBytes.getBytes( StandardCharsets.ISO_8859_1 ) ) );

        assertThat( response.body() ).isEqualTo( String.join( " then ", fiveBytes, fiveBytes, fiveBytes, fiveBytes ) );
    }

    @Test
    void limitCountsTheBytesOfATwoByteEncoding()
        throws Exception
    {
        final String tenBytes = "\u0000H\u0000e\u0000l\u0000l\u0000o";

        final String response = raw( "POST /limit/x HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n" +
                                         "Content-Type: text/plain; charset=UTF-16BE\r\nTransfer-Encoding: chunked\r\n\r\na\r\n" + tenBytes +
                                         "\r\n0\r\n\r\n" );

        assertThat( response ).startsWith( "HTTP/1.1 200 " ).endsWith( "413 then 413 then 413 then 413" );
    }

    @ParameterizedTest
    @ValueSource(strings = {"nope", "!!"})
    void bodyInAnUnsupportedCharsetIsUnsupportedMediaTypeWhenItIsRead( final String charset )
        throws Exception
    {
        final String contentType = "text/plain; charset=" + charset;

        final HttpResponse<String> response = callRequest( post( "/charset/x?a=1", contentType, "Hello".getBytes( StandardCharsets.UTF_8 ) ) );

        assertThat( response.statusCode() ).isEqualTo( 200 );
        assertThat( response.body() ).isEqualTo( contentType + " has body 415 then 415 and params {a=[1]}" );
    }

    @Test
    void requestWithAnUnsupportedCharsetIsServedWhenItsBodyIsNotRead()
        throws Exception
    {
        final String contentType = "application/json; charset=nope";

        final HttpResponse<String> get = callRequest( newRequest( "/both/x?a=1" ).header( "Content-Type", contentType ).GET().build() );
        final HttpResponse<String> post = callRequest( post( "/both/x?a=1", contentType, "{}".getBytes( StandardCharsets.UTF_8 ) ) );
        final HttpResponse<String> withoutBody = callRequest( post( "/r/x?a=1", contentType, "{}".getBytes( StandardCharsets.UTF_8 ) ) );

        assertThat( get.statusCode() ).isEqualTo( 200 );
        assertThat( get.body() ).isEqualTo( "{a=[1]} then {a=[1]}" );
        assertThat( post.statusCode() ).isEqualTo( 200 );
        assertThat( post.body() ).isEqualTo( "{a=[1]} then {a=[1]}" );
        assertThat( withoutBody.statusCode() ).isEqualTo( 200 );
        assertThat( withoutBody.body() ).isEqualTo( "{a=[1]} body=null multipart=0 unread=2" );
    }

    @Test
    void formInAnUnsupportedCharsetIsBadRequestWhenTheParamsAreUsed()
        throws Exception
    {
        final String contentType = "application/x-www-form-urlencoded; charset=nope";

        final HttpResponse<String> response = callRequest( post( "/charset/x?a=1", contentType, "b=2".getBytes( StandardCharsets.UTF_8 ) ) );
        final HttpResponse<String> lenient = callRequest( post( "/r/x?a=1", contentType, "b=2".getBytes( StandardCharsets.UTF_8 ) ) );

        assertThat( response.body() ).isEqualTo( contentType + " has body null then null and params 400" );
        assertThat( lenient.statusCode() ).isEqualTo( 200 );
        assertThat( lenient.body() ).startsWith( "{a=[1]} body=null multipart=0" );
    }

    @Test
    void multipartFormInAnUnsupportedCharsetIsBadRequestWhenItIsAskedFor()
        throws Exception
    {
        final HttpResponse<String> response = callRequest(
            post( "/form/x?a=1", "multipart/form-data; boundary=" + MULTIPART_BOUNDARY + "; charset=nope",
                  MULTIPART_BODY.getBytes( StandardCharsets.UTF_8 ) ) );

        assertThat( response.statusCode() ).isEqualTo( 200 );
        assertThat( response.body() ).isEqualTo( "400 then 400 then {a=[1]} then {a=[1]}" );
    }

    private String postWithDeclaredSize( final String path, final String text )
        throws Exception
    {
        return callRequest( post( path, "text/plain", text.getBytes( StandardCharsets.ISO_8859_1 ) ) ).body();
    }

    private String postWithUndeclaredSize( final String path, final String text )
        throws Exception
    {
        final String response = raw( "POST " + path + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n" +
                                         "Content-Type: text/plain\r\nTransfer-Encoding: chunked\r\n\r\n" +
                                         Integer.toHexString( text.length() ) + "\r\n" + text + "\r\n0\r\n\r\n" );
        assertThat( response ).startsWith( "HTTP/1.1 200 " );
        return response.substring( response.indexOf( "\r\n\r\n" ) + 4 );
    }

    private HttpRequest post( final String path, final String contentType, final byte[] body )
    {
        return newRequest( path ).header( "Content-Type", contentType ).POST( HttpRequest.BodyPublishers.ofByteArray( body ) ).build();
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
