package com.enonic.xp.portal.impl.idprovider;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.IdProviderKeys;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.security.token.AccessTokenService;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.IdProviderFlow;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostApiFilter;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;
import com.enonic.xp.web.vhost.VirtualHostService;

/**
 * Determines where an access token is accepted, based on its ID provider and audiences: the vhost mappings that enable
 * the {@code autologin} flow of the ID provider and accept one of the audiences, and the management and web endpoints
 * where they are served without a mapping.
 */
@NullMarked
final class TokenReach
{
    private static final Set<String> SERVED_CONNECTORS = Set.of( DispatchConstants.WEB_CONNECTOR, DispatchConstants.MANAGEMENT_CONNECTOR );

    private static final VirtualHost DEFAULT_WEB = new DefaultWebMapping();

    private final VirtualHostService virtualHostService;

    private final AccessTokenService accessTokenService;

    TokenReach( final VirtualHostService virtualHostService, final AccessTokenService accessTokenService )
    {
        this.virtualHostService = virtualHostService;
        this.accessTokenService = accessTokenService;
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
     * Returns the places where an access token of an ID provider with the specified audiences is accepted.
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
        final String self = accessTokenService.getIssuer();
        final List<VirtualHost> accepting = new ArrayList<>( autologin( idProvider, current ).filter(
            mapping -> audience.stream().anyMatch( resource -> accepts( mapping, resource, self ) ) ).toList() );
        if ( webByDefault( idProvider, current ) && audience.contains( self ) )
        {
            accepting.add( DEFAULT_WEB );
        }
        final boolean managementByDefault = managementByDefault( idProvider ) && audience.stream()
            .anyMatch( resource -> self.equals( resource ) || reachesDefaultManagement( current, scheme, port, resource ) );
        return new Reach( List.copyOf( accepting ), managementByDefault );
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
        return mappings( current ).filter( mapping -> {
            final VirtualHostIdProvider settings = mapping.getIdProviders().get( idProvider );
            return settings != null && settings.serves( IdProviderFlow.AUTOLOGIN );
        } );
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
     * Checks whether tokens of an ID provider are accepted by a web endpoint that is served without a mapping and
     * that is not the endpoint of the current request. With virtual hosts disabled, every endpoint is served without
     * a mapping and accepts tokens of the system ID provider for this XP instance.
     */
    private boolean webByDefault( final IdProviderKey idProvider, final @Nullable VirtualHost current )
    {
        return !virtualHostService.isEnabled() && IdProviderKey.system().equals( idProvider ) &&
            ( current == null || !DispatchConstants.WEB_CONNECTOR.equals( current.getConnector() ) );
    }

    /**
     * Returns the issuer name of this XP instance, which is the audience of a token for the instance as a whole.
     */
    String self()
    {
        return accessTokenService.getIssuer();
    }

    /**
     * Checks whether a mapping accepts a token for a resource. The resource must be the issuer name of this XP
     * instance if the mapping declares no audience, an audience that the mapping declares, or a URL at or below the
     * URL at which the source path of the mapping is served.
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
     * Returns the configured mappings, or an empty list if virtual hosts are disabled.
     */
    private List<VirtualHost> configuredMappings()
    {
        return virtualHostService.isEnabled() ? virtualHostService.getVirtualHosts() : List.of();
    }

    /**
     * The web endpoint as it is served with virtual hosts disabled: the root, for every host.
     */
    private static final class DefaultWebMapping
        implements VirtualHost
    {
        @Override
        public String getName()
        {
            return DispatchConstants.WEB_CONNECTOR;
        }

        @Override
        public String getHost()
        {
            return "";
        }

        @Override
        public String getSource()
        {
            return "/";
        }

        @Override
        public String getTarget()
        {
            return "/";
        }

        @Override
        public @Nullable IdProviderKey getDefaultIdProviderKey()
        {
            return IdProviderKey.system();
        }

        @Override
        @Deprecated
        public IdProviderKeys getIdProviderKeys()
        {
            return IdProviderKeys.from( IdProviderKey.system() );
        }

        @Override
        public Map<IdProviderKey, VirtualHostIdProvider> getIdProviders()
        {
            return Map.of( IdProviderKey.system(), VirtualHostIdProvider.create().allFlows().build() );
        }

        @Override
        public String getConnector()
        {
            return DispatchConstants.WEB_CONNECTOR;
        }

        @Override
        public PrincipalKeys getAllowedPrincipals()
        {
            return PrincipalKeys.empty();
        }

        @Override
        public int getOrder()
        {
            return Integer.MAX_VALUE;
        }

        @Override
        public Set<String> getAudience()
        {
            return Set.of();
        }

        @Override
        public String identifier( final String scheme, final String host, final int port )
        {
            return scheme + "://" + host + ( port > 0 ? ":" + port : "" );
        }

        @Override
        public boolean matchesHost( final String serverName )
        {
            return true;
        }

        @Override
        public boolean acceptsAudience( final Set<String> audience, final String self, final @Nullable String requestUrl )
        {
            return audience.contains( self );
        }

        @Override
        public Map<String, String> getContext()
        {
            return Map.of();
        }

        @Override
        public Optional<VirtualHostApiFilter> getApiFilter()
        {
            return Optional.empty();
        }

        @Override
        public HttpStatus getAnonymousDeniedStatus()
        {
            return HttpStatus.UNAUTHORIZED;
        }

        @Override
        public HttpStatus getAuthenticatedDeniedStatus()
        {
            return HttpStatus.FORBIDDEN;
        }
    }
}
