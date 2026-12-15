package com.enonic.xp.portal.impl.idprovider;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Comparator;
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
 * Determines where an access token is accepted, based on its ID provider and audiences: the vhost mappings that enable
 * the {@code autologin} flow of the ID provider and accept one of the audiences, and the management endpoint if it is
 * served without a mapping.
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
     * Returns the places where an access token of an ID provider with the specified audiences is accepted. An audience
     * that mappings declare reaches each of those mappings. An audience that is a URL reaches the mapping that serves
     * requests to that URL: for each connector, the first mapping in matching order that matches its host and path.
     * A mapping is a place only if it enables the {@code autologin} flow of the ID provider.
     *
     * @param idProvider the ID provider of the token
     * @param audience   the audiences of the token
     * @param current    the vhost mapping of the current request, or {@code null} if there is none
     * @param scheme     the scheme of the current request
     * @param port       the port of the current request
     * @return the places where the token is accepted
     */
    Reach of( final IdProviderKey idProvider, final Set<String> audience, final @Nullable VirtualHost current, final String scheme,
              final int port )
    {
        final List<VirtualHost> mappings = mappings( current ).toList();
        final Set<VirtualHost> reached = new LinkedHashSet<>();
        audience.forEach( resource -> {
            mappings.stream().filter( mapping -> mapping.getAudience().contains( resource ) ).forEach( reached::add );
            reached.addAll( serving( mappings, resource ) );
        } );
        final List<VirtualHost> accepting = reached.stream().filter( mapping -> acceptsTokens( mapping, idProvider ) ).toList();
        final boolean managementByDefault = managementByDefault( idProvider ) &&
            audience.stream().anyMatch( resource -> reachesDefaultManagement( current, scheme, port, resource ) );
        return new Reach( accepting, managementByDefault );
    }

    /**
     * Returns the vhost mappings that enable the {@code autologin} flow of an ID provider, among the mapping of the
     * current request and the configured mappings.
     *
     * @param idProvider the ID provider
     * @param current    the vhost mapping of the current request, or {@code null} if there is none
     * @return the mappings
     */
    Stream<VirtualHost> autologin( final IdProviderKey idProvider, final @Nullable VirtualHost current )
    {
        return mappings( current ).filter( mapping -> acceptsTokens( mapping, idProvider ) );
    }

    private static boolean acceptsTokens( final VirtualHost mapping, final IdProviderKey idProvider )
    {
        final VirtualHostIdProvider settings = mapping.getIdProviders().get( idProvider );
        return settings != null && settings.serves( IdProviderFlow.AUTOLOGIN );
    }

    /**
     * Checks whether tokens of an ID provider are accepted by a management endpoint that is served without a mapping.
     *
     * @param idProvider the ID provider
     * @return {@code true} for the system ID provider when no management mapping is configured
     */
    boolean managementByDefault( final IdProviderKey idProvider )
    {
        return IdProviderKey.system().equals( idProvider ) && configuredMappings().stream()
            .noneMatch( mapping -> DispatchConstants.MANAGEMENT_CONNECTOR.equals( mapping.getConnector() ) );
    }

    /**
     * Returns the mappings that serve requests to a URL: for each served connector, and for requests that a proxy
     * forwarded and requests that came directly, the first of the mappings, which are in matching order, that matches
     * the host and the path of the URL.
     *
     * @param mappings the mappings in matching order
     * @param resource the URL
     * @return the mappings, empty if the resource is no HTTP URL or no mapping serves it
     */
    private static Set<VirtualHost> serving( final List<VirtualHost> mappings, final String resource )
    {
        final URI uri;
        try
        {
            uri = new URI( resource );
        }
        catch ( URISyntaxException e )
        {
            return Set.of();
        }
        final String host = uri.getHost();
        if ( host == null || !( "https".equals( uri.getScheme() ) || "http".equals( uri.getScheme() ) ) )
        {
            return Set.of();
        }
        final String path = uri.getPath() == null || uri.getPath().isEmpty() ? "/" : uri.getPath();
        final Set<VirtualHost> serving = new LinkedHashSet<>();
        for ( final String connector : SERVED_CONNECTORS )
        {
            for ( final boolean forwarded : new boolean[]{true, false} )
            {
                mappings.stream()
                    .filter( mapping -> connector.equals( mapping.getConnector() ) )
                    .filter( mapping -> mapping.getForwarded().map( only -> only == forwarded ).orElse( true ) )
                    .filter( mapping -> mapping.matchesHost( host ) && servesPath( mapping, path ) )
                    .findFirst()
                    .ifPresent( serving::add );
            }
        }
        return serving;
    }

    private static boolean servesPath( final VirtualHost mapping, final String path )
    {
        final String source = mapping.getSource();
        return "/".equals( source ) || path.equals( source ) || path.startsWith( source + "/" );
    }

    /**
     * Checks whether a URL addresses a management endpoint that is served without a mapping. The URLs of such an
     * endpoint are not configured, therefore a URL qualifies if no mapping serves it: no mapping matches its host and
     * path, or its port differs from the port of the current request.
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
        final String path = uri.getPath() == null || uri.getPath().isEmpty() ? "/" : uri.getPath();
        return mappings( current ).noneMatch( mapping -> mapping.matchesHost( host ) && servesPath( mapping, path ) );
    }

    private static int port( final String scheme, final int port )
    {
        return port > 0 ? port : "https".equals( scheme ) ? 443 : 80;
    }

    /**
     * Returns the mapping of the current request and the configured mappings in the order in which requests are
     * matched: by order, then the longer source path first.
     */
    private Stream<VirtualHost> mappings( final @Nullable VirtualHost current )
    {
        return Stream.concat( Stream.ofNullable( current ), configuredMappings().stream() )
            .distinct()
            .sorted( Comparator.comparing( VirtualHost::getOrder )
                         .thenComparing( VirtualHost::getSource, Comparator.comparing( String::length ).reversed() ) );
    }

    /**
     * Returns the configured mappings, or an empty list if virtual hosts are disabled.
     */
    private List<VirtualHost> configuredMappings()
    {
        return virtualHostService.isEnabled() ? virtualHostService.getVirtualHosts() : List.of();
    }
}
