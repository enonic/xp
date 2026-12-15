package com.enonic.xp.portal.impl.idprovider;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.token.AccessTokenService;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.IdProviderFlow;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;
import com.enonic.xp.web.vhost.VirtualHostService;

/**
 * Where a token of an id provider for given audiences is accepted: the mappings the id provider's {@code autologin}
 * flow is on and that take one of the audiences, and the management endpoint where it is served without a mapping.
 */
@NullMarked
final class TokenReach
{
    private static final Set<String> SERVED_CONNECTORS = Set.of( DispatchConstants.WEB_CONNECTOR, DispatchConstants.MANAGEMENT_CONNECTOR );

    private final VirtualHostService virtualHostService;

    private final AccessTokenService accessTokenService;

    TokenReach( final VirtualHostService virtualHostService, final AccessTokenService accessTokenService )
    {
        this.virtualHostService = virtualHostService;
        this.accessTokenService = accessTokenService;
    }

    /**
     * @param managementByDefault whether the token reaches the management endpoint served without a mapping
     */
    record Reach(List<VirtualHost> mappings, boolean managementByDefault)
    {
    }

    /**
     * @param current the mapping of the request at hand
     * @param scheme  the scheme of the request at hand
     * @param port    the port of the request at hand
     */
    Reach of( final IdProviderKey idProvider, final Set<String> audience, final @Nullable VirtualHost current, final String scheme,
              final int port )
    {
        final String self = accessTokenService.getIssuer();
        final List<VirtualHost> accepting = autologin( idProvider, current ).filter(
            mapping -> audience.stream().anyMatch( resource -> accepts( mapping, resource, self ) ) ).toList();
        final boolean managementByDefault = managementByDefault( idProvider ) && audience.stream()
            .anyMatch( resource -> self.equals( resource ) || reachesDefaultManagement( current, scheme, port, resource ) );
        return new Reach( accepting, managementByDefault );
    }

    /**
     * The mappings that take the id provider's tokens: the current one and the configured ones its {@code autologin}
     * flow is on.
     */
    Stream<VirtualHost> autologin( final IdProviderKey idProvider, final @Nullable VirtualHost current )
    {
        return mappings( current ).filter( mapping -> {
            final VirtualHostIdProvider settings = mapping.getIdProviders().get( idProvider );
            return settings != null && settings.serves( IdProviderFlow.AUTOLOGIN );
        } );
    }

    /**
     * Whether the id provider's tokens are taken by a management endpoint that has no mapping of its own.
     */
    boolean managementByDefault( final IdProviderKey idProvider )
    {
        return IdProviderKey.system().equals( idProvider ) && configuredMappings().stream()
            .noneMatch( mapping -> DispatchConstants.MANAGEMENT_CONNECTOR.equals( mapping.getConnector() ) );
    }

    /**
     * XP's issuer name, the audience of a token for XP as a whole.
     */
    String self()
    {
        return accessTokenService.getIssuer();
    }

    /**
     * Whether the mapping takes a token for the resource: XP's issuer name where the mapping declares
     * no audience, an audience it declares, or a URL at or below the one its source path is served at.
     */
    private static boolean accepts( final VirtualHost mapping, final String resource, final String self )
    {
        if ( mapping.getAudience().isEmpty() ? self.equals( resource ) : mapping.getAudience().contains( resource ) )
        {
            return true;
        }
        final URI uri;
        try
        {
            uri = new URI( resource );
        }
        catch ( URISyntaxException e )
        {
            return false;
        }
        final String scheme = uri.getScheme();
        final String host = uri.getHost();
        if ( host == null || !( "https".equals( scheme ) || "http".equals( scheme ) ) || !SERVED_CONNECTORS.contains( mapping.getConnector() ) ||
            !mapping.matchesHost( host ) )
        {
            return false;
        }
        final String identifier = mapping.identifier( scheme, host, uri.getPort() );
        return resource.equals( identifier ) || resource.startsWith( identifier + "/" );
    }

    /**
     * Whether a URL is one the management endpoint is reached at where it has no mapping of its own, and so takes the
     * system id provider's tokens for any URL of its own. Nothing here tells which URLs those are, so it is a URL no
     * mapping serves: none matches its host and path, or it is on another port than this request, which a mapping
     * served.
     */
    private boolean reachesDefaultManagement( final @Nullable VirtualHost current, final String requestScheme, final int requestPort,
                                              final String resource )
    {
        final URI uri;
        try
        {
            uri = new URI( resource );
        }
        catch ( URISyntaxException e )
        {
            return false;
        }
        final String scheme = uri.getScheme();
        final String host = uri.getHost();
        if ( host == null || !( "https".equals( scheme ) || "http".equals( scheme ) ) )
        {
            return false;
        }
        if ( port( scheme, uri.getPort() ) != port( requestScheme, requestPort ) )
        {
            return true;
        }
        return mappings( current ).filter( mapping -> mapping.matchesHost( host ) ).noneMatch( mapping -> {
            final String identifier = mapping.identifier( scheme, host, uri.getPort() );
            return resource.equals( identifier ) || resource.startsWith( identifier + "/" );
        } );
    }

    private static int port( final String scheme, final int port )
    {
        return port > 0 ? port : "https".equals( scheme ) ? 443 : 80;
    }

    private Stream<VirtualHost> mappings( final @Nullable VirtualHost current )
    {
        return Stream.concat( Stream.ofNullable( current ), configuredMappings().stream() ).distinct();
    }

    /**
     * The mappings of the configuration, none of which is in use while virtual hosts are off.
     */
    private List<VirtualHost> configuredMappings()
    {
        return virtualHostService.isEnabled() ? virtualHostService.getVirtualHosts() : List.of();
    }
}
