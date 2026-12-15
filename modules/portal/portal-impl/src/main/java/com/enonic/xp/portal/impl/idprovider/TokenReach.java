package com.enonic.xp.portal.impl.idprovider;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.IdProviderFlow;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;
import com.enonic.xp.web.vhost.VirtualHostService;

/**
 * Determines the audiences that an ID provider issues access tokens for on a vhost mapping, and where a token for
 * those audiences is accepted. No mapping is found by matching a URL against the hosts of the configured mappings.
 */
@NullMarked
final class TokenReach
{
    private static final Set<String> SERVED_CONNECTORS = Set.of( DispatchConstants.WEB_CONNECTOR, DispatchConstants.MANAGEMENT_CONNECTOR );

    private final VirtualHostService virtualHostService;

    TokenReach( final VirtualHostService virtualHostService )
    {
        this.virtualHostService = virtualHostService;
    }

    /**
     * The places where an access token is accepted.
     *
     * @param mappings            the vhost mappings that accept the token
     * @param managementByDefault {@code true} if the management endpoint, served without a mapping, accepts the token
     */
    record Reach(List<VirtualHost> mappings, boolean managementByDefault)
    {
    }

    /**
     * The mapping and the URL of the request that an authorization server serves.
     *
     * @param mapping the vhost mapping of the request, or {@code null} if there is none
     * @param scheme  the scheme of the request
     * @param host    the host of the request
     * @param port    the port of the request
     */
    record Issuer(@Nullable VirtualHost mapping, String scheme, String host, int port)
    {
    }

    /**
     * Checks whether an ID provider issues tokens for an audience on the mapping of the issuer. It issues tokens for
     * an audience that the mapping declares, for an audience of another mapping that the {@code issuesFor} setting of
     * the ID provider on the mapping lists, and for a URL at or below the URL of the mapping that no mapping declares
     * as its audience. The system ID provider also issues tokens for a management endpoint that is served without a
     * mapping: with virtual hosts disabled, on the web endpoint; with virtual hosts enabled, for a URL that the
     * {@code issuesFor} setting lists.
     *
     * @param idProvider the ID provider
     * @param resource   the audience
     * @param issuer     the issuer
     * @return {@code true} if tokens for the audience are issued
     */
    boolean issues( final IdProviderKey idProvider, final String resource, final Issuer issuer )
    {
        final VirtualHost here = issuer.mapping();
        if ( here == null )
        {
            return false;
        }
        final VirtualHostIdProvider settings = here.getIdProviders().get( idProvider );
        if ( here.getAudience().contains( resource ) )
        {
            return true;
        }
        if ( declaring( here, resource ).findAny().isPresent() )
        {
            return settings != null && settings.getIssuesFor().contains( resource );
        }
        return isOwn( issuer, resource ) || isDefaultManagement( idProvider, issuer, resource ) ||
            isListedManagement( idProvider, here, resource );
    }

    /**
     * Returns the places where an access token of an ID provider with the specified audiences is accepted. An audience
     * that mappings declare reaches each of those mappings. Any other audience that is a URL at or below the URL of
     * the mapping of the issuer reaches that mapping. A mapping is a place only if it enables the {@code autologin}
     * flow of the ID provider.
     *
     * @param idProvider the ID provider of the token
     * @param audience   the audiences of the token
     * @param issuer     the issuer
     * @return the places where the token is accepted
     */
    Reach of( final IdProviderKey idProvider, final Set<String> audience, final Issuer issuer )
    {
        final VirtualHost here = issuer.mapping();
        final Set<VirtualHost> reached = new LinkedHashSet<>();
        boolean managementByDefault = false;
        for ( final String resource : audience )
        {
            final List<VirtualHost> declaring = declaring( here, resource ).toList();
            if ( !declaring.isEmpty() )
            {
                reached.addAll( declaring );
            }
            else if ( here != null && isOwn( issuer, resource ) )
            {
                reached.add( here );
            }
            else if ( isDefaultManagement( idProvider, issuer, resource ) || isListedManagement( idProvider, here, resource ) )
            {
                managementByDefault = true;
            }
        }
        final List<VirtualHost> accepting = reached.stream().filter( mapping -> acceptsTokens( mapping, idProvider ) ).toList();
        return new Reach( accepting, managementByDefault );
    }

    private static boolean acceptsTokens( final VirtualHost mapping, final IdProviderKey idProvider )
    {
        final VirtualHostIdProvider settings = mapping.getIdProviders().get( idProvider );
        return settings != null && settings.serves( IdProviderFlow.AUTOLOGIN );
    }

    /**
     * Returns the mappings that declare an audience, among the mapping of the issuer and the configured mappings of
     * the web and management endpoints.
     */
    private Stream<VirtualHost> declaring( final @Nullable VirtualHost here, final String resource )
    {
        final List<VirtualHost> configured = virtualHostService.isEnabled() ? virtualHostService.getVirtualHosts() : List.of();
        return Stream.concat( Stream.ofNullable( here ),
                              configured.stream().filter( mapping -> SERVED_CONNECTORS.contains( mapping.getConnector() ) ) )
            .distinct()
            .filter( mapping -> mapping.getAudience().contains( resource ) );
    }

    /**
     * Checks whether an audience is a URL at or below the URL of the mapping of the issuer.
     */
    private static boolean isOwn( final Issuer issuer, final String resource )
    {
        final VirtualHost here = issuer.mapping();
        if ( here == null )
        {
            return false;
        }
        final String identifier = here.identifier( issuer.scheme(), issuer.host(), issuer.port() );
        return resource.equals( identifier ) || resource.startsWith( identifier + "/" );
    }

    /**
     * Checks whether an audience addresses the management endpoint that is served without a mapping, and the issuer
     * issues tokens for it: virtual hosts are disabled, the ID provider is the system ID provider, the issuer is on
     * the web endpoint, and the audience is an HTTP URL on the host of the issuer and on another port.
     */
    private boolean isDefaultManagement( final IdProviderKey idProvider, final Issuer issuer, final String resource )
    {
        final VirtualHost here = issuer.mapping();
        if ( virtualHostService.isEnabled() || !IdProviderKey.system().equals( idProvider ) || here == null ||
            !DispatchConstants.WEB_CONNECTOR.equals( here.getConnector() ) )
        {
            return false;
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
        return host != null && ( "https".equals( scheme ) || "http".equals( scheme ) ) && host.equalsIgnoreCase( issuer.host() ) &&
            port( scheme, uri.getPort() ) != port( issuer.scheme(), issuer.port() );
    }

    /**
     * Checks whether an audience is the URL of the management endpoint that is served without a mapping while virtual
     * hosts are enabled: the {@code issuesFor} setting of the system ID provider on the mapping of the issuer lists
     * it, it is an HTTP URL, no mapping declares it, and no mapping is configured for the management endpoint.
     */
    private boolean isListedManagement( final IdProviderKey idProvider, final @Nullable VirtualHost here, final String resource )
    {
        if ( here == null || !virtualHostService.isEnabled() || !IdProviderKey.system().equals( idProvider ) )
        {
            return false;
        }
        final VirtualHostIdProvider settings = here.getIdProviders().get( idProvider );
        if ( settings == null || !settings.getIssuesFor().contains( resource ) || !isHttpUrl( resource ) )
        {
            return false;
        }
        return virtualHostService.getVirtualHosts()
            .stream()
            .noneMatch( mapping -> DispatchConstants.MANAGEMENT_CONNECTOR.equals( mapping.getConnector() ) ||
                mapping.getAudience().contains( resource ) );
    }

    private static boolean isHttpUrl( final String resource )
    {
        try
        {
            final URI uri = new URI( resource );
            return uri.getHost() != null && ( "https".equals( uri.getScheme() ) || "http".equals( uri.getScheme() ) );
        }
        catch ( URISyntaxException e )
        {
            return false;
        }
    }

    private static int port( final String scheme, final int port )
    {
        return port > 0 ? port : "https".equals( scheme ) ? 443 : 80;
    }
}
