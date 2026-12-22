package com.enonic.xp.web.impl.serializer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.common.collect.ImmutableListMultimap;

import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;

import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebSerializerServiceImplTest
{
    @Test
    void requestHasNoBody()
        throws Exception
    {
        final HttpServletRequest request = textRequest( "Hello" );
        when( request.getQueryString() ).thenReturn( "a=1" );

        final WebRequest webRequest = new WebSerializerServiceImpl().request( request );

        assertThat( webRequest.getParams() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        assertThat( webRequest.getBody() ).isNull();
        assertThat( webRequest.getMultipartForm().isEmpty() ).isTrue();
        verify( request, never() ).getInputStream();
        verify( request, never() ).getParameterMap();
        verify( request, never() ).getParts();
    }

    @Test
    void requestTakesFormFields()
    {
        final HttpServletRequest request = request();
        when( request.getContentType() ).thenReturn( "application/x-www-form-urlencoded" );
        when( request.getParameterMap() ).thenReturn( Map.of( "a", new String[]{"1"} ) );

        final WebRequest webRequest = new WebSerializerServiceImpl().request( request );

        verify( request, times( 1 ) ).getParameterMap();
        assertThat( webRequest.getParams() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
    }

    @Test
    void requestLeavesMultipartUnparsed()
        throws Exception
    {
        final HttpServletRequest request = request();
        when( request.getContentType() ).thenReturn( "multipart/form-data; boundary=x" );
        when( request.getQueryString() ).thenReturn( "a=1" );

        final WebRequest webRequest = new WebSerializerServiceImpl().request( request );

        assertThat( webRequest.getParams() ).isEqualTo( ImmutableListMultimap.of( "a", "1" ) );
        assertThat( webRequest.getMultipartForm().isEmpty() ).isTrue();
        verify( request, never() ).getParameterMap();
        verify( request, never() ).getParts();
    }

    @Test
    void requestWithBodyReadsNothingUntilAsked()
        throws Exception
    {
        final HttpServletRequest request = textRequest( "Hello" );

        final WebRequest webRequest = new WebSerializerServiceImpl().requestWithBody( request );

        verify( request, never() ).getInputStream();
        verify( request, never() ).getParameterMap();
        assertThat( webRequest.getBody() ).isEqualTo( "Hello" );
        assertThat( new WebRequest( webRequest ).getBodyAsString() ).isEqualTo( "Hello" );
    }

    @Test
    void requestWithBodyUsesConfiguredLimit()
        throws Exception
    {
        final WebSerializerConfig config = mock( WebSerializerConfig.class, invocation -> invocation.getMethod().getDefaultValue() );
        when( config.http_maxRequestBodySize() ).thenReturn( 5L );

        final WebSerializerServiceImpl service = new WebSerializerServiceImpl();
        service.activate( config );

        assertThat( service.requestWithBody( textRequest( "Hello" ) ).getBody() ).isEqualTo( "Hello" );

        final WebRequest tooLarge = service.requestWithBody( textRequest( "Hello World" ) );
        assertThatThrownBy( tooLarge::getBody ).isInstanceOfSatisfying( WebException.class, e -> assertThat( e.getStatus() ).isEqualTo(
            HttpStatus.PAYLOAD_TOO_LARGE ) );
    }

    @Test
    void bodyThatIsAlreadyReadIsReturnedByTheRequestAndByACopyThatCarriesIt()
        throws Exception
    {
        final WebRequest webRequest = new WebSerializerServiceImpl().requestWithBody( textRequest( "Hello" ) );
        final WebRequest forwarded = new WebRequest( webRequest );
        forwarded.setBody( webRequest.getBody() );

        assertThat( webRequest.getBody( 1 ) ).contains( "Hello" );
        assertThat( forwarded.getBody( 1 ) ).contains( "Hello" );
    }

    @Test
    void bodyRejectedForTheRequestIsRejectedForACopyThatAllowsALargerBody()
        throws Exception
    {
        final WebSerializerConfig config = mock( WebSerializerConfig.class, invocation -> invocation.getMethod().getDefaultValue() );
        when( config.http_maxRequestBodySize() ).thenReturn( 5L );
        final WebSerializerServiceImpl service = new WebSerializerServiceImpl();
        service.activate( config );
        final HttpServletRequest request = textRequest( "Hello World" );
        when( request.getContentLengthLong() ).thenReturn( 11L );

        final WebRequest webRequest = service.requestWithBody( request );
        assertThatThrownBy( webRequest::getBody ).isInstanceOfSatisfying( WebException.class, e -> assertThat( e.getStatus() ).isEqualTo(
            HttpStatus.PAYLOAD_TOO_LARGE ) );

        final WebRequest forwarded = new WebRequest( webRequest );
        assertThatThrownBy( () -> forwarded.getBody( 11 ) ).isInstanceOfSatisfying( WebException.class,
                                                                                    e -> assertThat( e.getStatus() ).isEqualTo(
                                                                                        HttpStatus.PAYLOAD_TOO_LARGE ) );
        verify( request, never() ).getInputStream();
    }

    @Test
    void requestWithAnUnsupportedCharsetHasItsContentTypeAsSent()
    {
        final HttpServletRequest request = request();
        when( request.getContentType() ).thenThrow( new UnsupportedCharsetException( "nope" ) );
        when( request.getHeader( "Content-Type" ) ).thenReturn( "application/json; charset=nope" );
        when( request.getCharacterEncoding() ).thenReturn( "nope" );
        when( request.getContentLengthLong() ).thenReturn( -1L );

        final WebSerializerServiceImpl service = new WebSerializerServiceImpl();

        assertThat( service.request( request ).getContentType() ).isEqualTo( "application/json; charset=nope" );
        assertThat( service.request( request ).getBody() ).isNull();

        final WebRequest webRequest = service.requestWithBody( request );
        assertThat( webRequest.getContentType() ).isEqualTo( "application/json; charset=nope" );
        assertThat( webRequest.hasBody() ).isTrue();
        assertThatThrownBy( webRequest::getBody ).isInstanceOfSatisfying( WebException.class, e -> assertThat( e.getStatus() ).isEqualTo(
            HttpStatus.UNSUPPORTED_MEDIA_TYPE ) );
    }

    @Test
    void discardedBodyIsNotRead()
        throws Exception
    {
        final HttpServletRequest request = textRequest( "Hello" );

        final WebRequest webRequest = new WebSerializerServiceImpl().requestWithBody( request );
        new WebRequest( webRequest ).discardUnreadBody();

        assertThat( webRequest.getBody() ).isNull();
        verify( request, never() ).getInputStream();
    }

    @Test
    void multipartFormIsParsedWhenAsked()
        throws Exception
    {
        final HttpServletRequest request = request();
        final Part part = mock( Part.class );
        when( part.getName() ).thenReturn( "file" );
        when( request.getContentType() ).thenReturn( "multipart/form-data; boundary=x" );
        when( request.getParts() ).thenReturn( List.of( part ) );

        final WebRequest webRequest = new WebSerializerServiceImpl().requestWithBody( request );
        assertThat( webRequest.getBody() ).isNull();
        assertThat( webRequest.getParams().isEmpty() ).isTrue();
        verify( request, never() ).getParts();

        assertThat( webRequest.getMultipartForm() ).extracting( "name" ).containsExactly( "file" );
    }

    private static HttpServletRequest textRequest( final String text )
        throws IOException
    {
        final HttpServletRequest req = request();
        when( req.getContentType() ).thenReturn( "text/plain" );
        when( req.getContentLengthLong() ).thenReturn( -1L );
        when( req.getInputStream() ).thenReturn(
            mock( ServletInputStream.class, delegatesTo( new ByteArrayInputStream( text.getBytes( StandardCharsets.ISO_8859_1 ) ) ) ) );
        return req;
    }

    private static HttpServletRequest request()
    {
        final Map<String, Object> attributes = new HashMap<>();
        final HttpServletRequest req = mock( HttpServletRequest.class );
        doAnswer( invocation -> attributes.put( invocation.getArgument( 0 ), invocation.getArgument( 1 ) ) ).when( req )
            .setAttribute( any(), any() );
        when( req.getAttribute( any() ) ).thenAnswer( invocation -> attributes.get( invocation.<String>getArgument( 0 ) ) );
        when( req.getMethod() ).thenReturn( "POST" );
        when( req.getScheme() ).thenReturn( "http" );
        when( req.getServerName() ).thenReturn( "localhost" );
        when( req.getPathInfo() ).thenReturn( "/" );
        when( req.getRequestURI() ).thenReturn( "/" );
        when( req.getLocales() ).thenReturn( Collections.emptyEnumeration() );
        when( req.getHeaderNames() ).thenReturn( Collections.emptyEnumeration() );
        return req;
    }
}
