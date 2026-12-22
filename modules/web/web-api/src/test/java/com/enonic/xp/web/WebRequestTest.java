package com.enonic.xp.web;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimap;

import com.enonic.xp.security.IdProvider;
import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.web.multipart.MultipartForm;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WebRequestTest
{
    @Test
    void idProviderSettings()
    {
        final IdProviderKey key = IdProviderKey.from( "enonic" );
        final VirtualHostIdProvider settings = VirtualHostIdProvider.create().build();
        final VirtualHost virtualHost = mock( VirtualHost.class );
        when( virtualHost.getIdProviders() ).thenReturn( Map.of( key, settings ) );

        final WebRequest request = new WebRequest();
        assertNull( request.getIdProviderSettings() );

        request.setIdProvider( IdProvider.create().key( key ).build() );
        assertNull( request.getIdProviderSettings() );

        request.setVirtualHost( virtualHost );
        assertSame( settings, request.getIdProviderSettings() );
        assertSame( settings, new WebRequest( request ).getIdProviderSettings() );

        request.setIdProvider( IdProvider.create().key( IdProviderKey.from( "other" ) ).build() );
        assertNull( request.getIdProviderSettings() );

        request.setIdProvider( IdProvider.create().build() );
        assertNull( request.getIdProviderSettings() );
    }

    @Test
    void newRequestHasNoInput()
    {
        final WebRequest request = new WebRequest();

        assertThat( request.getParams().isEmpty() ).isTrue();
        assertNull( request.getBody() );
        assertNull( request.getBodyAsString() );
        assertThat( request.getBody( 10 ) ).isEmpty();
        assertThat( request.hasBody() ).isFalse();
        assertThat( request.getMultipartForm().isEmpty() ).isTrue();

        request.getParams().put( "a", "1" );
        request.discardUnreadBody();
        assertThat( request.getParams().get( "a" ) ).containsExactly( "1" );
    }

    @Test
    void inputIsReadWhenAsked()
    {
        final Multimap<String, String> params = ArrayListMultimap.create();
        final MultipartForm form = mock( MultipartForm.class );
        final WebRequestInput input = mock( WebRequestInput.class );
        when( input.params() ).thenReturn( params );
        when( input.body() ).thenReturn( Optional.of( "Hello" ) );
        when( input.multipartForm() ).thenReturn( form );

        final WebRequest request = new WebRequest( input );
        request.setMethod( HttpMethod.POST );
        request.setContentType( "text/plain" );
        final WebRequest copy = new WebRequest( request );
        verifyNoInteractions( input );

        assertSame( params, request.getParams() );
        assertSame( params, copy.getParams() );
        assertThat( request.getBody() ).isEqualTo( "Hello" );
        assertThat( copy.getBodyAsString() ).isEqualTo( "Hello" );
        assertSame( form, request.getMultipartForm() );
        assertSame( form, copy.getMultipartForm() );
    }

    @Test
    void requestWithoutBody()
    {
        final WebRequestInput input = mock( WebRequestInput.class );
        when( input.body() ).thenReturn( Optional.empty() );

        final WebRequest request = new WebRequest( input );

        assertNull( request.getBody() );
        assertNull( request.getBodyAsString() );
    }

    @Test
    void bodySetOnRequestTakesThePlaceOfTheInputBody()
    {
        final WebRequestInput input = mock( WebRequestInput.class );
        when( input.body() ).thenReturn( Optional.of( "Hello" ) );

        final WebRequest request = new WebRequest( input );
        final WebRequest earlierCopy = new WebRequest( request );
        request.setBody( "Changed" );

        assertThat( request.getBody() ).isEqualTo( "Changed" );
        assertThat( new WebRequest( request ).getBody() ).isEqualTo( "Changed" );
        assertThat( earlierCopy.getBody() ).isEqualTo( "Hello" );

        request.setBody( null );
        assertNull( request.getBody() );
        assertNull( new WebRequest( request ).getBody() );
    }

    @Test
    void bodyWithinALimitComesFromTheInput()
    {
        final WebRequestInput input = mock( WebRequestInput.class );
        when( input.body( 5 ) ).thenReturn( Optional.of( "Hello" ) );

        final WebRequest request = new WebRequest( input );

        assertThat( request.getBody( 5 ) ).contains( "Hello" );
        assertThat( new WebRequest( request ).getBody( 5 ) ).contains( "Hello" );
        verify( input, never() ).body();
    }

    @Test
    void bodySetOnRequestIsReturnedWhateverTheLimit()
    {
        final WebRequestInput input = mock( WebRequestInput.class );

        final WebRequest request = new WebRequest( input );
        request.setBody( "Changed" );
        assertThat( request.getBody( 1 ) ).contains( "Changed" );

        request.setBody( null );
        assertThat( request.getBody( 1 ) ).isEmpty();
        verifyNoInteractions( input );
    }

    @Test
    void negativeBodyLimitIsRejected()
    {
        final WebRequestInput input = mock( WebRequestInput.class );

        final WebRequest request = new WebRequest( input );

        assertThatThrownBy( () -> request.getBody( -1 ) ).isInstanceOf( IllegalArgumentException.class );
        verifyNoInteractions( input );
    }

    @Test
    void hasBodyLeavesTheInputBodyUnread()
    {
        final WebRequestInput input = mock( WebRequestInput.class );
        when( input.hasBody() ).thenReturn( true );

        final WebRequest request = new WebRequest( input );
        assertThat( request.hasBody() ).isTrue();

        request.setBody( null );
        assertThat( request.hasBody() ).isFalse();
        assertThat( new WebRequest( request ).hasBody() ).isFalse();

        request.setBody( "Changed" );
        assertThat( request.hasBody() ).isTrue();

        verify( input, never() ).body();
        verify( input, never() ).body( anyLong() );
    }

    @Test
    void multipartFormSetOnRequestTakesThePlaceOfTheInputForm()
    {
        final MultipartForm form = mock( MultipartForm.class );
        final WebRequestInput input = mock( WebRequestInput.class );
        when( input.multipartForm() ).thenReturn( MultipartForm.empty() );

        final WebRequest request = new WebRequest( input );
        final WebRequest earlierCopy = new WebRequest( request );
        request.setMultipartForm( form );

        assertSame( form, request.getMultipartForm() );
        assertSame( form, new WebRequest( request ).getMultipartForm() );
        assertThat( earlierCopy.getMultipartForm().isEmpty() ).isTrue();
        verify( input, never() ).body();
    }

    @Test
    void discardReachesTheSharedInput()
    {
        final WebRequestInput input = mock( WebRequestInput.class );

        new WebRequest( new WebRequest( input ) ).discardUnreadBody();

        verify( input ).discardUnreadBody();
    }
}
