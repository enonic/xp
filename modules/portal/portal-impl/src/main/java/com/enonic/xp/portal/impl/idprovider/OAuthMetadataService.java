package com.enonic.xp.portal.impl.idprovider;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.portal.impl.api.ScopeRegistry;
import com.enonic.xp.security.token.Scope;
import com.enonic.xp.security.token.Scopes;
import com.enonic.xp.security.token.XpScopes;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.IdProviderFlow;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;
import com.enonic.xp.web.vhost.VirtualHostService;

/**
 * The OAuth metadata documents for a request, from its mapping and the scopes that let a token
 * into the APIs the mappings serve.
 * See {@link OAuthMetadata} for what the documents hold.
 */
@Component(service = OAuthMetadataService.class)
@NullMarked
public class OAuthMetadataService
{
    private final ScopeRegistry scopeService;

    private final TokenReach tokenReach;

    @Activate
    public OAuthMetadataService( @Reference final ScopeRegistry scopeService, @Reference final VirtualHostService virtualHostService )
    {
        this.scopeService = scopeService;
        this.tokenReach = new TokenReach( virtualHostService );
    }

    /**
     * The protected resource metadata of a path under the request's mapping, or null when nothing
     * says where a token for it is issued. Every id provider enabled on the mapping adds its
     * authorization server, the default id provider first, as a client that is given no other reason
     * to choose takes the first: the one the mapping names for the id provider, or without one, on
     * a web mapping that serves the id provider's {@code device} or {@code code} flow, the mapping
     * itself. The scopes are the scopes that a token of one of those id providers can use at the mapping, for id
     * providers whose {@code autologin} flow the mapping enables. For an id provider with an authorization server
     * that is not XP, an identifier that several applications define is not listed, as it is no scope of a token
     * that another issuer issued. {@code global} is not listed: a client that requests
     * every listed scope then requests specific scopes, and a client requests {@code global} by name.
     */
    public @Nullable Map<String, Object> protectedResource( final WebRequest request, final String resourcePath )
    {
        final VirtualHost mapping = request.getVirtualHost();
        final String origin = origin( request );
        final Set<String> authorizationServers = new LinkedHashSet<>();
        final Set<String> scopes = new LinkedHashSet<>();
        mapping.getIdProviders().forEach( ( idProvider, settings ) -> {
            final String authorizationServer = authorizationServer( origin, mapping, idProvider, settings );
            if ( authorizationServer != null )
            {
                authorizationServers.add( authorizationServer );
                if ( settings.serves( IdProviderFlow.AUTOLOGIN ) )
                {
                    final Set<String> usable = new LinkedHashSet<>( usable( request, idProvider, mapping ).getIds() );
                    if ( isElsewhere( settings.getAuthorizationServer(), idProvider ) )
                    {
                        usable.removeAll( scopeService.getAmbiguousIds() );
                    }
                    scopes.addAll( usable );
                }
            }
        } );
        scopes.remove( XpScopes.GLOBAL );
        return authorizationServers.isEmpty() ? null : OAuthMetadata.protectedResource( origin, resourcePath, authorizationServers, scopes );
    }

    /**
     * Checks whether a configured authorization server is another issuer than XP. An authorization server at the
     * endpoints of the ID provider ({@code /_/idprovider/<id provider>}) is XP itself, on this or another host.
     */
    private static boolean isElsewhere( final @Nullable String authorizationServer, final IdProviderKey idProvider )
    {
        return authorizationServer != null && !authorizationServer.endsWith( "/_/idprovider/" + idProvider );
    }

    private static @Nullable String authorizationServer( final String origin, final VirtualHost mapping, final IdProviderKey idProvider,
                                                         final VirtualHostIdProvider settings )
    {
        if ( settings.getAuthorizationServer() != null )
        {
            return settings.getAuthorizationServer();
        }
        final boolean issuesTokens = DispatchConstants.WEB_CONNECTOR.equals( mapping.getConnector() ) &&
            ( settings.serves( IdProviderFlow.DEVICE ) || settings.serves( IdProviderFlow.CODE ) );
        return issuesTokens ? OAuthMetadata.authorizationServer( origin, mapping, idProvider ) : null;
    }

    /**
     * The authorization server metadata of the id provider whose endpoints sit at the path under
     * the request's mapping, or null when no enabled id provider's endpoints sit there.
     */
    public @Nullable Map<String, Object> authorizationServer( final WebRequest request, final String externalPath )
    {
        final VirtualHost mapping = request.getVirtualHost();
        final IdProviderKey idProvider = OAuthMetadata.idProviderOf( mapping, externalPath );
        return idProvider == null
            ? null
            : OAuthMetadata.authorizationServer( origin( request ), mapping, idProvider, issuable( request, idProvider ) );
    }

    /**
     * The authorization server metadata of an id provider enabled on the request's mapping.
     */
    public Map<String, Object> authorizationServer( final WebRequest request, final IdProviderKey idProvider )
    {
        return OAuthMetadata.authorizationServer( origin( request ), request.getVirtualHost(), idProvider, issuable( request, idProvider ) );
    }

    /**
     * Returns the scopes that a token of an ID provider can use: for each mapping that enables the {@code autologin}
     * flow of the ID provider, the scopes that are usable at that mapping. {@code global} is not listed.
     */
    private Scopes issuable( final WebRequest request, final IdProviderKey idProvider )
    {
        final Map<String, Scope> issuable = new LinkedHashMap<>();
        final Consumer<Scopes> add = scopes -> scopes.forEach( scope -> issuable.putIfAbsent( scope.getId(), scope ) );
        if ( tokenReach.managementByDefault( idProvider ) )
        {
            add.accept( scopeService.getScopes( List.of(), true ) );
        }
        tokenReach.autologin( idProvider, request.getVirtualHost() )
            .toList()
            .forEach( mapping -> add.accept( usable( request, idProvider, mapping ) ) );
        issuable.remove( XpScopes.GLOBAL );
        return Scopes.from( issuable.values() );
    }

    /**
     * Returns the scopes that are usable at a mapping with a token of an ID provider: the scopes required by the APIs
     * that the mapping serves and that are unambiguous for at least one audience of the mapping. An identifier is
     * ambiguous for an audience if it is ambiguous where a token for that audience is accepted.
     */
    private Scopes usable( final WebRequest request, final IdProviderKey idProvider, final VirtualHost mapping )
    {
        final Set<String> audience = new LinkedHashSet<>( mapping.getAudience() );
        if ( mapping.equals( request.getVirtualHost() ) )
        {
            audience.add( mapping.identifier( request.getScheme(), request.getHost(), request.getPort() ) );
        }
        else
        {
            Stream.of( mapping.getHost().split( " " ) )
                .filter( host -> !host.isBlank() && !host.startsWith( "~" ) )
                .forEach( host -> audience.add( mapping.identifier( request.getScheme(), host, request.getPort() ) ) );
        }
        final Scopes served = scopeService.getScopes( List.of( mapping ), false );
        final Set<String> usable = new HashSet<>();
        audience.forEach( resource -> usable.addAll( less( served, request, idProvider, Set.of( resource ) ).getIds() ) );
        return served.stream().filter( scope -> usable.contains( scope.getId() ) ).collect( Scopes.collector() );
    }

    private Scopes less( final Scopes scopes, final WebRequest request, final IdProviderKey idProvider, final Set<String> audience )
    {
        final Set<String> conflicts = new HashSet<>();
        audience.forEach( resource -> {
            final TokenReach.Reach reach =
                tokenReach.of( idProvider, Set.of( resource ), request.getVirtualHost(), request.getScheme(), request.getPort() );
            conflicts.addAll( scopeService.getConflicts( reach.mappings(), reach.managementByDefault() ) );
        } );
        return scopes.stream().filter( scope -> !conflicts.contains( scope.getId() ) ).collect( Scopes.collector() );
    }

    private static String origin( final WebRequest request )
    {
        return OAuthMetadata.origin( request.getScheme(), request.getHost(), request.getPort() );
    }
}
