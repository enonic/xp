package com.enonic.xp.web.jetty.impl.configurator;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

import org.eclipse.jetty.http.HttpFields;
import org.eclipse.jetty.server.ConnectionMetaData;
import org.eclipse.jetty.server.HttpConfiguration;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.util.InetAddressSet;
import org.junit.jupiter.api.Test;

import com.enonic.xp.web.dispatch.DispatchConstants;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProxyForwardedCustomizerTest
{
    private final HttpConfiguration.Customizer delegate = mock( HttpConfiguration.Customizer.class );

    private final Request request = mock( Request.class );

    private final Request customized = mock( Request.class );

    private final HttpFields.Mutable responseHeaders = HttpFields.build();

    private ProxyForwardedCustomizer newCustomizer( final boolean enabled, final String... trustedProxies )
    {
        final InetAddressSet addresses = new InetAddressSet();
        for ( final String proxy : trustedProxies )
        {
            addresses.add( proxy );
        }
        when( delegate.customize( same( request ), any() ) ).thenReturn( customized );
        return new ProxyForwardedCustomizer( delegate, addresses, () -> enabled );
    }

    private void remoteAddress( final SocketAddress address )
    {
        final ConnectionMetaData connectionMetaData = mock( ConnectionMetaData.class );
        when( connectionMetaData.getRemoteSocketAddress() ).thenReturn( address );
        when( request.getConnectionMetaData() ).thenReturn( connectionMetaData );
    }

    @Test
    void forwardedRequestIsMarked()
    {
        assertThat( newCustomizer( true ).customize( request, responseHeaders ) ).isSameAs( customized );
        verify( customized ).setAttribute( DispatchConstants.FORWARDED_ATTRIBUTE, Boolean.TRUE );
    }

    @Test
    void requestWithoutForwardedHeadersIsNotMarked()
    {
        final ProxyForwardedCustomizer customizer = newCustomizer( true );
        when( delegate.customize( same( request ), any() ) ).thenReturn( request );

        assertThat( customizer.customize( request, responseHeaders ) ).isSameAs( request );
        verify( request, never() ).setAttribute( any(), any() );
    }

    @Test
    void disabledIsNotForwarded()
    {
        assertThat( newCustomizer( false ).customize( request, responseHeaders ) ).isSameAs( request );
        verify( delegate, never() ).customize( any(), any() );
    }

    @Test
    void trustedPeerIsForwarded()
    {
        remoteAddress( new InetSocketAddress( "10.20.30.40", 41234 ) );

        assertThat( newCustomizer( true, "10.0.0.0/8" ).customize( request, responseHeaders ) ).isSameAs( customized );
    }

    @Test
    void untrustedPeerIsNotForwarded()
    {
        remoteAddress( new InetSocketAddress( "203.0.113.9", 41234 ) );

        assertThat( newCustomizer( true, "10.0.0.0/8", "127.0.0.1" ).customize( request, responseHeaders ) ).isSameAs( request );
        verify( delegate, never() ).customize( any(), any() );
    }

    @Test
    void unresolvedPeerIsNotForwarded()
    {
        remoteAddress( InetSocketAddress.createUnresolved( "proxy.invalid", 41234 ) );

        assertThat( newCustomizer( true, "10.0.0.0/8" ).customize( request, responseHeaders ) ).isSameAs( request );
    }

    @Test
    void nonInetPeerIsNotForwarded()
    {
        remoteAddress( mock( SocketAddress.class ) );

        assertThat( newCustomizer( true, "10.0.0.0/8" ).customize( request, responseHeaders ) ).isSameAs( request );
    }

    @Test
    void invalidTrustedProxyIsRejected()
    {
        assertThatThrownBy( () -> ProxyForwardedCustomizer.create( "not an address", false, true, () -> true ) ).isInstanceOf(
            IllegalArgumentException.class );
    }

    @Test
    void forwardedHeaderWithoutHostIsRejected()
    {
        assertThatThrownBy( () -> ProxyForwardedCustomizer.create( "", true, false, () -> true ) ).isInstanceOf(
            IllegalArgumentException.class );
    }
}
