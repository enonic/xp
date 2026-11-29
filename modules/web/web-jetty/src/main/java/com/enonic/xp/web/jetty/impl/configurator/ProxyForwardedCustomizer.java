package com.enonic.xp.web.jetty.impl.configurator;

import java.net.InetSocketAddress;
import java.util.function.BooleanSupplier;

import org.eclipse.jetty.http.HttpFields;
import org.eclipse.jetty.server.ForwardedRequestCustomizer;
import org.eclipse.jetty.server.HttpConfiguration;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.util.InetAddressSet;
import org.jspecify.annotations.NullMarked;

import com.google.common.base.Splitter;

import com.enonic.xp.web.dispatch.DispatchConstants;

@NullMarked
final class ProxyForwardedCustomizer
    implements HttpConfiguration.Customizer
{
    private final HttpConfiguration.Customizer delegate;

    private final InetAddressSet trustedProxies;

    private final BooleanSupplier enabled;

    ProxyForwardedCustomizer( final HttpConfiguration.Customizer delegate, final InetAddressSet trustedProxies,
                              final BooleanSupplier enabled )
    {
        this.delegate = delegate;
        this.trustedProxies = trustedProxies;
        this.enabled = enabled;
    }

    static ProxyForwardedCustomizer create( final String trustedProxies, final boolean rfc7239, final boolean host,
                                            final BooleanSupplier enabled )
    {
        final InetAddressSet addresses = new InetAddressSet();
        Splitter.on( ',' ).trimResults().omitEmptyStrings().split( trustedProxies ).forEach( addresses::add );

        if ( rfc7239 && !host )
        {
            throw new IllegalArgumentException( "http.forwarded.host = false is not supported with http.forwarded.rfc7239 = true" );
        }

        final ForwardedRequestCustomizer forwarded = new ForwardedRequestCustomizer();
        forwarded.setForwardedOnly( rfc7239 );
        if ( !host )
        {
            forwarded.setForwardedHostHeader( null );
            forwarded.setForwardedPortHeader( null );
        }
        forwarded.setForwardedServerHeader( null );
        forwarded.setForwardedHttpsHeader( null );
        forwarded.setForwardedCipherSuiteHeader( null );
        forwarded.setForwardedSslSessionIdHeader( null );
        return new ProxyForwardedCustomizer( forwarded, addresses, enabled );
    }

    @Override
    public Request customize( final Request request, final HttpFields.Mutable responseHeaders )
    {
        if ( !enabled.getAsBoolean() || !isTrusted( request ) )
        {
            return request;
        }
        final Request customized = delegate.customize( request, responseHeaders );
        if ( customized != request )
        {
            customized.setAttribute( DispatchConstants.FORWARDED_ATTRIBUTE, Boolean.TRUE );
        }
        return customized;
    }

    private boolean isTrusted( final Request request )
    {
        return trustedProxies.isEmpty() ||
            request.getConnectionMetaData().getRemoteSocketAddress() instanceof InetSocketAddress address &&
                address.getAddress() != null && trustedProxies.test( address.getAddress() );
    }
}
