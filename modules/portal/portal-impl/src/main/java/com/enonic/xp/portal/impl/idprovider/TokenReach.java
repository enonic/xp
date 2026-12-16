package com.enonic.xp.portal.impl.idprovider;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.IdProviderFlow;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;
import com.enonic.xp.web.vhost.VirtualHostService;

/**
 * Determines the audiences that an ID provider issues access tokens for on a vhost mapping, and what a token for
 * those audiences reaches. Only the mapping of the request is consulted: the mappings of other requests, which can
 * differ between the nodes of a cluster, are not.
 */
@NullMarked
final class TokenReach
{
    private final VirtualHostService virtualHostService;

    TokenReach( final VirtualHostService virtualHostService )
    {
        this.virtualHostService = virtualHostService;
    }

    /**
     * What an access token reaches.
     *
     * @param mapping             {@code true} if the mapping of the issuer accepts the token
     * @param managementByDefault {@code true} if the management endpoint, served without a mapping, accepts the token
     * @param elsewhere           {@code true} if the token has an audience that the {@code issuesFor} setting lists,
     *                            which is served by a mapping that the issuer does not know
     */
    record Reach(boolean mapping, boolean managementByDefault, boolean elsewhere)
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
     * an audience that the {@code issuesFor} setting of the ID provider on the mapping lists, for a URL below a listed
     * URL, for an audience that the mapping declares, and for a URL at or below the URL of the mapping. With virtual hosts disabled, the system
     * ID provider on the web endpoint also issues tokens for the management endpoint.
     *
     * @param idProvider the ID provider
     * @param resource   the audience
     * @param issuer     the issuer
     * @return {@code true} if tokens for the audience are issued
     */
    boolean issues( final IdProviderKey idProvider, final String resource, final Issuer issuer )
    {
        return isListed( idProvider, issuer, resource ) || isOwn( issuer, resource ) || isDefaultManagement( idProvider, issuer, resource );
    }

    /**
     * Returns what an access token of an ID provider with the specified audiences reaches. An audience that the
     * {@code issuesFor} setting lists is served elsewhere. Any other audience that the mapping of the issuer declares,
     * or that is a URL at or below the URL of that mapping, reaches that mapping if it enables the {@code autologin}
     * flow of the ID provider.
     *
     * @param idProvider the ID provider of the token
     * @param audience   the audiences of the token
     * @param issuer     the issuer
     * @return what the token reaches
     */
    Reach of( final IdProviderKey idProvider, final Set<String> audience, final Issuer issuer )
    {
        boolean mapping = false;
        boolean managementByDefault = false;
        boolean elsewhere = false;
        for ( final String resource : audience )
        {
            if ( isListed( idProvider, issuer, resource ) )
            {
                elsewhere = true;
            }
            else if ( isOwn( issuer, resource ) )
            {
                mapping = mapping || settings( idProvider, issuer ).filter( settings -> settings.serves( IdProviderFlow.AUTOLOGIN ) ).isPresent();
            }
            else if ( isDefaultManagement( idProvider, issuer, resource ) )
            {
                managementByDefault = true;
            }
        }
        return new Reach( mapping, managementByDefault, elsewhere );
    }

    private static Optional<VirtualHostIdProvider> settings( final IdProviderKey idProvider, final Issuer issuer )
    {
        return Optional.ofNullable( issuer.mapping() ).map( mapping -> mapping.getIdProviders().get( idProvider ) );
    }

    /**
     * Checks whether the {@code issuesFor} setting lists an audience: the audience is an entry, or a well-formed URL
     * below an entry that is an HTTP URL.
     */
    private static boolean isListed( final IdProviderKey idProvider, final Issuer issuer, final String resource )
    {
        return settings( idProvider, issuer ).map( VirtualHostIdProvider::getIssuesFor )
            .filter( listed -> listed.contains( resource ) || isHttpUrl( resource ) && listed.stream()
                .filter( entry -> entry.startsWith( "https://" ) || entry.startsWith( "http://" ) )
                .anyMatch( entry -> resource.startsWith( entry.endsWith( "/" ) ? entry : entry + "/" ) ) )
            .isPresent();
    }

    /**
     * Checks whether an audience is one that the mapping of the issuer declares, or a well-formed URL at or below the
     * URL of that mapping.
     */
    private static boolean isOwn( final Issuer issuer, final String resource )
    {
        final VirtualHost here = issuer.mapping();
        if ( here == null )
        {
            return false;
        }
        final String identifier = here.identifier( issuer.scheme(), issuer.host(), issuer.port() );
        return here.getAudience().contains( resource ) || resource.equals( identifier ) ||
            resource.startsWith( identifier + "/" ) && isHttpUrl( resource );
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

    private static int port( final String scheme, final int port )
    {
        return port > 0 ? port : "https".equals( scheme ) ? 443 : 80;
    }
}
