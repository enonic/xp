package com.enonic.xp.web.impl.serializer;

import java.util.Collections;

import org.junit.jupiter.api.Test;

import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostHelper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RequestSerializerTest
{
    @Test
    void virtualHostFromTheMatchedMapping()
    {
        final HttpServletRequest request = mock( HttpServletRequest.class );
        when( request.getMethod() ).thenReturn( "GET" );
        when( request.getScheme() ).thenReturn( "http" );
        when( request.getServerName() ).thenReturn( "localhost" );
        when( request.getPathInfo() ).thenReturn( "/" );
        when( request.getRequestURI() ).thenReturn( "/" );
        when( request.getLocales() ).thenReturn( Collections.emptyEnumeration() );
        when( request.getHeaderNames() ).thenReturn( Collections.emptyEnumeration() );
        final WebRequest none = new WebRequest();
        new RequestSerializer( none ).serialize( request );
        assertNull( none.getVirtualHost() );

        final VirtualHost virtualHost = mock( VirtualHost.class );
        when( virtualHost.getSource() ).thenReturn( "/" );
        when( virtualHost.getTarget() ).thenReturn( "/" );
        VirtualHostHelper.setVirtualHost( request, virtualHost );
        when( request.getAttribute( VirtualHost.class.getName() ) ).thenReturn( virtualHost );
        final WebRequest matched = new WebRequest();
        new RequestSerializer( matched ).serialize( request );
        assertSame( virtualHost, matched.getVirtualHost() );
    }

    @Test
    void remoteAddressIsAnAddress()
    {
        assertEquals( "2001:db8::7", remoteAddress( "[2001:db8::7]" ) );
        assertEquals( "2001:db8::7", remoteAddress( "2001:db8::7" ) );
        assertEquals( "192.0.2.7", remoteAddress( "192.0.2.7" ) );
        assertNull( remoteAddress( null ) );
    }

    private static String remoteAddress( final String servletRemoteAddr )
    {
        final HttpServletRequest request = mock( HttpServletRequest.class );
        when( request.getMethod() ).thenReturn( "GET" );
        when( request.getScheme() ).thenReturn( "http" );
        when( request.getServerName() ).thenReturn( "localhost" );
        when( request.getRemoteAddr() ).thenReturn( servletRemoteAddr );
        when( request.getPathInfo() ).thenReturn( "/" );
        when( request.getRequestURI() ).thenReturn( "/" );
        when( request.getLocales() ).thenReturn( Collections.emptyEnumeration() );
        when( request.getHeaderNames() ).thenReturn( Collections.emptyEnumeration() );
        final WebRequest webRequest = new WebRequest();
        new RequestSerializer( webRequest ).serialize( request );
        return webRequest.getRemoteAddress();
    }

    @Test
    void unknownMethod()
    {
        final HttpServletRequest request = mock( HttpServletRequest.class );
        when( request.getMethod() ).thenReturn( "BREW" );

        assertThatThrownBy( () -> new RequestSerializer( new WebRequest() ).serialize( request ) ).isInstanceOfSatisfying(
            WebException.class, e -> assertThat( e.getStatus() ).isEqualTo( HttpStatus.METHOD_NOT_ALLOWED ) );
    }

    @Test
    void parametersAndBodyAreLeftToTheInput()
        throws Exception
    {
        final HttpServletRequest request = mock( HttpServletRequest.class );
        when( request.getMethod() ).thenReturn( "POST" );
        when( request.getScheme() ).thenReturn( "http" );
        when( request.getServerName() ).thenReturn( "localhost" );
        when( request.getPathInfo() ).thenReturn( "/" );
        when( request.getRequestURI() ).thenReturn( "/" );
        when( request.getContentType() ).thenReturn( "multipart/form-data; boundary=x" );
        when( request.getLocales() ).thenReturn( Collections.emptyEnumeration() );
        when( request.getHeaderNames() ).thenReturn( Collections.emptyEnumeration() );

        final WebRequest webRequest = new WebRequest();
        new RequestSerializer( webRequest ).serialize( request );

        assertThat( webRequest.getContentType() ).isEqualTo( "multipart/form-data; boundary=x" );
        verify( request, never() ).getParameterMap();
        verify( request, never() ).getParts();
        verify( request, never() ).getReader();
        verify( request, never() ).getInputStream();
    }
}
