package com.enonic.xp.web.impl.handler;

import java.io.IOException;
import java.net.Socket;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.common.collect.ImmutableListMultimap;
import com.google.common.collect.Multimap;
import com.google.common.net.MediaType;

import jakarta.servlet.MultipartConfigElement;
import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.web.HttpMethod;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.exception.ExceptionRenderer;
import com.enonic.xp.web.impl.multipart.MultipartServiceImpl;
import com.enonic.xp.web.impl.serializer.WebSerializerConfig;
import com.enonic.xp.web.impl.serializer.WebSerializerServiceImpl;
import com.enonic.xp.web.jetty.impl.JettyTestSupport;
import com.enonic.xp.web.multipart.MultipartForm;
import com.enonic.xp.web.sse.SseConfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebDispatcherServletTest
    extends JettyTestSupport
{
    private static final String MULTIPART_BOUNDARY = "xp-test-boundary";

    private static final String MULTIPART_BODY = "--" + MULTIPART_BOUNDARY + "\r\n" +
        "Content-Disposition: form-data; name=\"title\"\r\n\r\n" +
        "Hello\r\n" +
        "--" + MULTIPART_BOUNDARY + "\r\n" +
        "Content-Disposition: form-data; name=\"file\"; filename=\"a.txt\"\r\n" +
        "Content-Type: text/plain\r\n\r\n" +
        "file content\r\n" +
        "--" + MULTIPART_BOUNDARY + "--\r\n";

    @TempDir
    Path multipartStore;

    private WebDispatcherServlet servlet;

    private TestWebHandler handler;

    private WebSerializerServiceImpl webSerializerService;

    private final AtomicReference<Multimap<String, String>> paramsOfFilter = new AtomicReference<>();

    private volatile boolean filterTakesParams;

    final ExceptionRenderer exceptionRenderer = mock();

    @Override
    protected void configure()
    {
        this.handler = new TestWebHandler();

        when( exceptionRenderer.maybeThrow( any(), any() ) ).thenAnswer( invocation -> invocation.getArgument( 1 ) );
        when( exceptionRenderer.render( any(), any() ) ).thenAnswer( invocation -> {
            final Exception e = invocation.getArgument( 1 );
            final HttpStatus status = e instanceof WebException webException ? webException.getStatus() : HttpStatus.INTERNAL_SERVER_ERROR;
            return WebResponse.create().status( status ).build();
        } );

        this.webSerializerService = new WebSerializerServiceImpl();
        this.servlet = new WebDispatcherServlet( new WebDispatcherImpl(), exceptionRenderer, mock(), this.webSerializerService );
        this.servlet.addWebHandler( this.handler );

        this.handler.response = WebResponse.create().status( HttpStatus.OK ).build();

        addServlet( this.servlet, "/site/*", new MultipartConfigElement( this.multipartStore.toString() ) );
        addFilter( ( req, res, chain ) -> {
            if ( this.filterTakesParams )
            {
                final WebRequest withoutBody = this.webSerializerService.request( (HttpServletRequest) req );
                this.paramsOfFilter.set( ImmutableListMultimap.copyOf( withoutBody.getParams() ) );
            }
            chain.doFilter( req, res );
        }, "/site/*" );
    }

    @Test
    void testSimpleGet()
        throws Exception
    {
        this.handler.response =
            WebResponse.create().status( HttpStatus.OK ).contentType( MediaType.PLAIN_TEXT_UTF_8 ).body( "Hello World" ).build();

        final HttpRequest request = newRequest( "/site/master/a/b" ).GET().build();

        this.handler.verifier = req -> {
            assertEquals( this.server.getPort(), req.getPort() );
            assertEquals( "localhost", req.getHost() );
            assertEquals( "/site/master/a/b", req.getPath() );
            assertEquals( "http", req.getScheme() );
            assertEquals( "http://localhost:" + this.server.getPort() + "/site/master/a/b", req.getUrl() );
            assertEquals( HttpMethod.GET, req.getMethod() );
        };

        final HttpResponse<String> response = callRequest( request );

        assertEquals( 200, response.statusCode() );
        assertEquals( List.of( "text/plain;charset=utf-8" ), response.headers().allValues( "content-type" ) );
        assertEquals( "Hello World", response.body().toString() );
        assertEquals( List.of( "11" ), response.headers().allValues( "content-length" ) );
    }

    @Test
    void testResponseHeaders()
        throws Exception
    {
        this.handler.response = WebResponse.create().status( HttpStatus.OK ).header( "X-Header", "Value" ).build();

        final HttpRequest request = newRequest( "/site/master/a/b" ).GET().build();

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
        assertEquals( List.of( "Value" ), response.headers().allValues( "X-Header" ) );
    }

    @Test
    void testRequestHeaders()
        throws Exception
    {
        final HttpRequest request = newRequest( "/site/master/a/b" ).GET().header( "X-Header", "Value" ).build();

        this.handler.verifier = req -> assertEquals( "Value", req.getHeaders().get( "X-Header" ) );

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testReadCookies()
        throws Exception
    {
        final HttpRequest request = newRequest( "/site/master/a/b" ).GET().header( "Cookie", "theme=light; sessionToken=abc123" ).build();

        this.handler.verifier = req -> {
            assertEquals( "light", req.getCookies().get( "theme" ) );
            assertEquals( "abc123", req.getCookies().get( "sessionToken" ) );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testParameters()
        throws Exception
    {
        final HttpRequest request = newRequest( "/site/master/a/b?a=1&b=2&b=3&b=3" ).GET().build();

        this.handler.verifier = req -> assertAll( () -> assertThat( req.getParams().get( "a" ) ).containsExactly( "1" ),
                                                  () -> assertThat( req.getParams().get( "b" ) ).containsExactly( "2", "3", "3" ) );

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testPost_formEncoded()
        throws Exception
    {
        HttpRequest.BodyPublisher formBody = HttpRequest.BodyPublishers.ofString( Map.of( "search", "Jurassic Park", "expand", "true" )
                                                                                      .entrySet()
                                                                                      .stream()
                                                                                      .map( e -> e.getKey() + "=" + e.getValue() )
                                                                                      .collect( Collectors.joining( "&" ) ) );
        final HttpRequest request =
            newRequest( "/site/master/a/b" ).header( "Content-Type", "application/x-www-form-urlencoded" ).POST( formBody ).build();

        this.handler.verifier = req -> {
            assertEquals( HttpMethod.POST, req.getMethod() );
            assertEquals( "application/x-www-form-urlencoded", req.getContentType() );
            assertEquals( "Jurassic Park", String.join( ",", req.getParams().get( "search" ) ) );
            assertEquals( "true", String.join( ",", req.getParams().get( "expand" ) ) );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testPost_plainText()
        throws Exception
    {
        HttpRequest.BodyPublisher formBody = HttpRequest.BodyPublishers.ofString( "Hello World" );

        final HttpRequest request =
            newRequest( "/site/master/a/b" ).header( "content-type", "text/plain; charset=utf-8" ).POST( formBody ).build();

        this.handler.verifier = req -> {
            assertEquals( HttpMethod.POST, req.getMethod() );
            assertEquals( "text/plain; charset=utf-8", req.getContentType() );
            assertEquals( "Hello World", req.getBodyAsString() );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testPost_json()
        throws Exception
    {
        HttpRequest.BodyPublisher formBody = HttpRequest.BodyPublishers.ofString( "{}" );

        final HttpRequest request =
            newRequest( "/site/master/a/b" ).header( "content-type", "application/json; charset=utf-8" ).POST( formBody ).build();

        this.handler.verifier = req -> {
            assertEquals( HttpMethod.POST, req.getMethod() );
            assertEquals( "application/json; charset=utf-8", req.getContentType().toLowerCase() );
            assertEquals( "{}", req.getBodyAsString() );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testPost_bodyTooLarge()
        throws Exception
    {
        final WebSerializerConfig config = mock( WebSerializerConfig.class, invocation -> invocation.getMethod().getDefaultValue() );
        when( config.http_maxRequestBodySize() ).thenReturn( 8L );
        this.webSerializerService.activate( config );

        final HttpRequest request = newRequest( "/site/master/a/b" ).header( "content-type", "text/plain; charset=utf-8" )
            .POST( HttpRequest.BodyPublishers.ofString( "Hello World" ) )
            .build();

        this.handler.verifier = WebRequest::getBody;

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 413, response.statusCode() );
    }

    @Test
    void testPost_bodyTooLarge_neverRead()
        throws Exception
    {
        final WebSerializerConfig config = mock( WebSerializerConfig.class, invocation -> invocation.getMethod().getDefaultValue() );
        when( config.http_maxRequestBodySize() ).thenReturn( 8L );
        this.webSerializerService.activate( config );

        final HttpRequest request = newRequest( "/site/master/a/b?a=1" ).header( "content-type", "text/plain; charset=utf-8" )
            .POST( HttpRequest.BodyPublishers.ofString( "Hello World" ) )
            .build();

        this.handler.verifier = req -> assertThat( req.getParams().get( "a" ) ).containsExactly( "1" );

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testPost_bodyIsLeftUnreadUntilAsked()
        throws Exception
    {
        final HttpRequest request = newRequest( "/site/master/a/b?a=1" ).header( "content-type", "application/json" )
            .POST( HttpRequest.BodyPublishers.ofString( "{\"b\":2}" ) )
            .build();

        this.handler.verifier = req -> {
            assertThat( req.getParams().get( "a" ) ).containsExactly( "1" );
            assertEquals( "{\"b\":2}", new String( req.getRawRequest().getInputStream().readAllBytes(), StandardCharsets.UTF_8 ) );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testPost_formIsLeftUnreadUntilParamsAreUsed()
        throws Exception
    {
        final HttpRequest request = newRequest( "/site/master/a/b?a=1" ).header( "Content-Type", "application/x-www-form-urlencoded" )
            .POST( HttpRequest.BodyPublishers.ofString( "b=2&a=3" ) )
            .build();

        this.handler.verifier = req -> {
            assertNull( req.getBody() );
            assertEquals( "b=2&a=3", new String( req.getRawRequest().getInputStream().readAllBytes(), StandardCharsets.UTF_8 ) );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testPost_formFieldsFollowQueryParameters()
        throws Exception
    {
        final HttpRequest request = newRequest( "/site/master/a/b?a=1" ).header( "Content-Type", "application/x-www-form-urlencoded" )
            .POST( HttpRequest.BodyPublishers.ofString( "b=2&a=3" ) )
            .build();

        this.handler.verifier = req -> {
            assertThat( req.getParams().get( "a" ) ).containsExactly( "1", "3" );
            assertThat( req.getParams().get( "b" ) ).containsExactly( "2" );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testPost_malformedForm()
        throws Exception
    {
        final HttpRequest request = newRequest( "/site/master/a/b" ).header( "Content-Type", "application/x-www-form-urlencoded" )
            .POST( HttpRequest.BodyPublishers.ofString( "a=%zz" ) )
            .build();

        this.handler.verifier = req -> req.getParams().get( "a" );

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 400, response.statusCode() );
    }

    @Test
    void testPost_multipartIsLeftUnreadUntilTheFormIsAsked()
        throws Exception
    {
        final HttpRequest request = newMultipartRequest( "/site/master/a/b?a=1&title=fromQuery" );

        this.handler.verifier = req -> {
            assertNull( req.getBody() );
            assertThat( req.getParams().asMap() ).containsOnlyKeys( "a", "title" );
            assertThat( req.getParams().get( "title" ) ).containsExactly( "fromQuery" );
            assertEquals( MULTIPART_BODY, new String( req.getRawRequest().getInputStream().readAllBytes(), StandardCharsets.UTF_8 ) );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testPost_multipartFieldsJoinUsedParams()
        throws Exception
    {
        final HttpRequest request = newMultipartRequest( "/site/master/a/b?a=1&title=fromQuery" );

        this.handler.verifier = req -> {
            assertThat( req.getParams().get( "title" ) ).containsExactly( "fromQuery" );

            final MultipartForm form = req.getMultipartForm();
            assertEquals( 2, form.getSize() );
            assertEquals( "Hello", form.getAsString( "title" ) );
            assertEquals( "a.txt", form.get( "file" ).getFileName() );
            assertEquals( "file content", form.getAsString( "file" ) );

            assertThat( req.getParams().asMap() ).containsOnlyKeys( "a", "title" );
            assertThat( req.getParams().get( "a" ) ).containsExactly( "1" );
            assertThat( req.getParams().get( "title" ) ).containsExactly( "fromQuery", "Hello" );
            assertThat( new WebRequest( req ).getMultipartForm() ).isSameAs( form );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testPost_multipartFieldsAreInParamsUsedAfterTheForm()
        throws Exception
    {
        final HttpRequest request = newMultipartRequest( "/site/master/a/b?a=1&title=fromQuery" );

        this.handler.verifier = req -> {
            assertEquals( 2, req.getMultipartForm().getSize() );

            assertThat( req.getParams().asMap() ).containsOnlyKeys( "a", "title" );
            assertThat( req.getParams().get( "a" ) ).containsExactly( "1" );
            assertThat( req.getParams().get( "title" ) ).containsExactly( "fromQuery", "Hello" );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    @SuppressWarnings("deprecation")
    void testPost_multipartServiceReturnsTheFormOfTheRequest()
        throws Exception
    {
        final HttpRequest request = newMultipartRequest( "/site/master/a/b?a=1" );

        this.handler.verifier = req -> {
            assertThat( req.getParams().asMap() ).containsOnlyKeys( "a" );

            final MultipartForm form = new MultipartServiceImpl().parse( req.getRawRequest() );
            assertEquals( "Hello", form.getAsString( "title" ) );

            assertThat( req.getMultipartForm() ).isSameAs( form );
            assertThat( req.getParams().get( "title" ) ).containsExactly( "Hello" );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testPost_malformedMultipart()
        throws Exception
    {
        final HttpRequest request =
            newRequest( "/site/master/a/b" ).header( "Content-Type", "multipart/form-data; boundary=" + MULTIPART_BOUNDARY )
                .POST( HttpRequest.BodyPublishers.ofString( "--" + MULTIPART_BOUNDARY + "\r\nno headers end" ) )
                .build();

        this.handler.verifier = WebRequest::getMultipartForm;

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 400, response.statusCode() );
    }

    @Test
    void testMultipartFormOfOtherContentIsEmpty()
        throws Exception
    {
        final HttpRequest request = newRequest( "/site/master/a/b" ).header( "content-type", "text/plain" )
            .POST( HttpRequest.BodyPublishers.ofString( MULTIPART_BODY ) )
            .build();

        this.handler.verifier = req -> {
            assertThat( req.getMultipartForm().isEmpty() ).isTrue();
            assertEquals( MULTIPART_BODY, req.getBody() );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testMalformedQuery_badRequestWhenParamsAreUsed()
        throws Exception
    {
        this.handler.verifier = req -> req.getParams().get( "a" );

        assertThat( rawGet( "/site/master/a/b?a=%zz" ) ).startsWith( "HTTP/1.1 400" );
    }

    @Test
    void testMalformedQuery_ignoredWhenParamsAreNotUsed()
        throws Exception
    {
        this.handler.verifier = req -> assertEquals( "/site/master/a/b", req.getPath() );

        assertThat( rawGet( "/site/master/a/b?a=%zz" ) ).startsWith( "HTTP/1.1 200" );
    }

    @Test
    void testMalformedQueryTakenByAFilter_badRequestWhenParamsAreUsed()
        throws Exception
    {
        this.filterTakesParams = true;
        this.handler.verifier = req -> req.getParams().get( "a" );

        assertThat( rawGet( "/site/master/a/b?a=%zz" ) ).startsWith( "HTTP/1.1 400" );

        assertThat( this.paramsOfFilter.get().isEmpty() ).isTrue();
        verify( this.exceptionRenderer ).render( argThat( req -> "/site/master/a/b".equals( req.getPath() ) ), any( WebException.class ) );
    }

    @Test
    void testMalformedQueryTakenByAFilter_ignoredWhenParamsAreNotUsed()
        throws Exception
    {
        this.filterTakesParams = true;
        this.handler.verifier = req -> assertEquals( "/site/master/a/b", req.getPath() );

        assertThat( rawGet( "/site/master/a/b?a=%zz" ) ).startsWith( "HTTP/1.1 200" );

        verify( this.exceptionRenderer, never() ).render( any(), any() );
    }

    @Test
    void testPost_malformedFormTakenByAFilter_badRequestWhenParamsAreUsed()
        throws Exception
    {
        this.filterTakesParams = true;
        this.handler.verifier = req -> req.getParams().get( "a" );

        final HttpRequest request = newRequest( "/site/master/a/b?q=1" ).header( "Content-Type", "application/x-www-form-urlencoded" )
            .POST( HttpRequest.BodyPublishers.ofString( "a=%zz" ) )
            .build();

        assertEquals( 400, callRequest( request ).statusCode() );

        assertThat( this.paramsOfFilter.get() ).isEqualTo( ImmutableListMultimap.of( "q", "1" ) );
        verify( this.exceptionRenderer ).render( argThat( req -> "/site/master/a/b".equals( req.getPath() ) ), any( WebException.class ) );
    }

    @Test
    void testPost_malformedFormTakenByAFilter_ignoredWhenParamsAreNotUsed()
        throws Exception
    {
        this.filterTakesParams = true;
        this.handler.verifier = req -> assertEquals( "/site/master/a/b", req.getPath() );

        final HttpRequest request = newRequest( "/site/master/a/b?q=1" ).header( "Content-Type", "application/x-www-form-urlencoded" )
            .POST( HttpRequest.BodyPublishers.ofString( "a=%zz" ) )
            .build();

        assertEquals( 200, callRequest( request ).statusCode() );

        verify( this.exceptionRenderer, never() ).render( any(), any() );
    }

    @Test
    void testUnreadInputIsDiscardedAfterTheRequest()
        throws Exception
    {
        final AtomicReference<WebRequest> handled = new AtomicReference<>();
        this.handler.verifier = handled::set;

        final HttpRequest request = newRequest( "/site/master/a/b?a=1" ).header( "Content-Type", "application/x-www-form-urlencoded" )
            .POST( HttpRequest.BodyPublishers.ofString( "b=2" ) )
            .build();

        assertEquals( 200, callRequest( request ).statusCode() );

        final WebRequest webRequest = handled.get();
        assertThat( webRequest.getParams().asMap() ).containsOnlyKeys( "a" );
        assertNull( webRequest.getBody() );
        assertThat( webRequest.getMultipartForm().isEmpty() ).isTrue();
    }

    @Test
    void testPost_malformedContentType()
        throws Exception
    {
        final HttpRequest request = newRequest( "/site/master/a/b" ).header( "content-type", "foo" )
            .POST( HttpRequest.BodyPublishers.ofString( "Hello World" ) )
            .build();

        this.handler.verifier = req -> {
            assertEquals( "foo", req.getContentType() );
            assertNull( req.getBody() );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
    }

    @Test
    void testPost_unsupportedCharset_unsupportedMediaTypeWhenTheBodyIsRead()
        throws Exception
    {
        final HttpRequest request = newRequest( "/site/master/a/b" ).header( "content-type", "application/json; charset=nope" )
            .POST( HttpRequest.BodyPublishers.ofString( "{}" ) )
            .build();

        this.handler.verifier = WebRequest::getBody;

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 415, response.statusCode() );
        verify( this.exceptionRenderer ).render( argThat( req -> "/site/master/a/b".equals( req.getPath() ) ), any( WebException.class ) );
    }

    @Test
    void testPost_unsupportedCharset_servedWhenTheBodyIsNotRead()
        throws Exception
    {
        final HttpRequest request = newRequest( "/site/master/a/b?a=1" ).header( "content-type", "application/json; charset=nope" )
            .POST( HttpRequest.BodyPublishers.ofString( "{}" ) )
            .build();

        this.handler.verifier = req -> {
            assertEquals( "application/json; charset=nope", req.getContentType() );
            assertThat( req.getParams().get( "a" ) ).containsExactly( "1" );
        };

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
        verify( this.exceptionRenderer, never() ).render( any(), any() );
    }

    @Test
    void testUnsupportedCharsetTakenByAFilter_servedWhenTheBodyIsNotRead()
        throws Exception
    {
        this.filterTakesParams = true;
        this.handler.verifier = req -> assertEquals( "text/plain; charset=nope", req.getContentType() );

        final HttpRequest request = newRequest( "/site/master/a/b?a=1" ).header( "content-type", "text/plain; charset=nope" ).GET().build();

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 200, response.statusCode() );
        assertThat( this.paramsOfFilter.get().get( "a" ) ).containsExactly( "1" );
        verify( this.exceptionRenderer, never() ).render( any(), any() );
    }

    @Test
    void testUnknownMethod_methodNotAllowed()
        throws Exception
    {
        when( exceptionRenderer.render( any(), any() ) ).thenAnswer( invocation -> {
            final WebException cause = invocation.getArgument( 1 );
            return WebResponse.create().status( cause.getStatus() ).build();
        } );

        final AtomicBoolean handled = new AtomicBoolean();
        this.handler.verifier = req -> handled.set( true );

        final HttpRequest request = newRequest( "/site/master/a/b" ).method( "BREW", HttpRequest.BodyPublishers.noBody() ).build();

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 405, response.statusCode() );
        assertFalse( handled.get() );
        verify( exceptionRenderer ).render( argThat( req -> req.getRawRequest() != null ), any( WebException.class ) );
    }

    @Test
    void testSseResponse_doesNotSerializeBody()
        throws Exception
    {
        // Servlet bails out because startAsync was called during SSE setup.
        this.handler.response = WebResponse.create().status( HttpStatus.OK ).sse( SseConfig.empty() ).build();

        final HttpRequest request = newRequest( "/site/master/a/b" ).GET().build();

        final HttpResponse<String> response = callRequest( request );

        // Status defaults to 200 (servlet didn't touch it); body was not serialized.
        assertEquals( 200, response.statusCode() );
        assertEquals( "", response.body() );
    }

    private String rawGet( final String target )
        throws IOException
    {
        try ( Socket socket = new Socket( "localhost", this.server.getPort() ) )
        {
            final String request = "GET " + target + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n";
            socket.getOutputStream().write( request.getBytes( StandardCharsets.UTF_8 ) );
            return new String( socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8 );
        }
    }

    private HttpRequest newMultipartRequest( final String path )
    {
        return newRequest( path ).header( "Content-Type", "multipart/form-data; boundary=" + MULTIPART_BOUNDARY )
            .POST( HttpRequest.BodyPublishers.ofString( MULTIPART_BODY ) )
            .build();
    }

    @Test
    void testRemoveHandler()
        throws Exception
    {
        this.servlet.removeWebHandler( this.handler );

        when( exceptionRenderer.render( any(), any() ) ).thenReturn( WebResponse.create().status( HttpStatus.NOT_FOUND ).build() );

        final HttpRequest request = newRequest( "/site/master/a/b" ).GET().build();

        final HttpResponse<String> response = callRequest( request );
        assertEquals( 404, response.statusCode() );
    }
}
