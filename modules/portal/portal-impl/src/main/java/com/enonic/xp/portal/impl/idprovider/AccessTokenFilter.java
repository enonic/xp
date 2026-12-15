package com.enonic.xp.portal.impl.idprovider;

import java.io.IOException;
import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.enonic.xp.annotation.Order;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.portal.impl.api.ScopeRegistry;
import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.SecurityService;
import com.enonic.xp.security.auth.AccessTokenInfo;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.security.auth.VerifiedUserKeyAuthToken;
import com.enonic.xp.security.token.AccessTokenClaims;
import com.enonic.xp.security.token.AccessTokenService;
import com.enonic.xp.security.token.AccessTokenVerification;
import com.enonic.xp.security.token.Grant;
import com.enonic.xp.security.token.GrantService;
import com.enonic.xp.security.token.VerifyAccessTokenParams;
import com.enonic.xp.security.token.XpScopes;
import com.enonic.xp.shared.SharedMapService;
import com.enonic.xp.web.filter.OncePerRequestFilter;
import com.enonic.xp.web.vhost.IdProviderFlow;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostHelper;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;
import com.enonic.xp.web.vhost.VirtualHostService;

/**
 * Accepts XP's own access tokens, before the id providers' auto-login: bearer tokens, and tokens
 * bound to a key (RFC 9449), which come under the {@code DPoP} scheme with a proof signed by that
 * key for the request. Tokens of other issuers are left to the id provider's {@code autoLogin}.
 * <p>
 * A token is accepted on a vhost if the user's id provider is enabled there with the
 * {@link IdProviderFlow#AUTOLOGIN autologin} flow (or no flow restriction), the vhost accepts its
 * audience (its configured list, or else XP's issuer name and the mapping's own identifier, the
 * URL the request came to), and its grant is live. The request then runs as the user with the grant's current
 * restriction, and the token is available to controllers as the request's access token.
 * <p>
 * An XP token that fails a check gets 401 with {@code WWW-Authenticate: Bearer error="invalid_token"}
 * and the URL of the resource's metadata, written before the id provider filter runs, so a client
 * with an expired or revoked token gets the header and not a login page. A token bound to a key, or
 * sent under the {@code DPoP} scheme, gets a {@code DPoP} challenge: {@code invalid_token} for the
 * token, {@code invalid_dpop_proof} for the proof.
 */
@Component(immediate = true, service = Filter.class, property = {"connector=xp", "connector=api", "connector=status"})
@Order(-31)
@WebFilter("/*")
public final class AccessTokenFilter
    extends OncePerRequestFilter
{

    private static final String BEARER_PREFIX = "Bearer ";

    private static final String DPOP_PREFIX = "DPoP ";

    private static final String INVALID_TOKEN = "invalid_token";

    private static final String INVALID_PROOF = "invalid_dpop_proof";

    private static final String PROOF_USED_BEFORE = "The DPoP proof was used before";

    private static final Logger LOG = LoggerFactory.getLogger( AccessTokenFilter.class );

    private final AccessTokenService accessTokenService;

    private final GrantService grantService;

    private final SecurityService securityService;

    private final ScopeRegistry scopeRegistry;

    private final TokenReach tokenReach;

    private final DpopProofs proofs;

    @Activate
    public AccessTokenFilter( @Reference final AccessTokenService accessTokenService, @Reference final GrantService grantService,
                              @Reference final SecurityService securityService, @Reference final ScopeRegistry scopeRegistry,
                              @Reference final VirtualHostService virtualHostService,
                              @Reference final SharedMapService sharedMapService )
    {
        this( accessTokenService, grantService, securityService, scopeRegistry, virtualHostService, sharedMapService, Clock.systemUTC() );
    }

    AccessTokenFilter( final AccessTokenService accessTokenService, final GrantService grantService, final SecurityService securityService,
                       final ScopeRegistry scopeRegistry, final VirtualHostService virtualHostService,
                       final SharedMapService sharedMapService, final Clock clock )
    {
        this.accessTokenService = accessTokenService;
        this.grantService = grantService;
        this.securityService = securityService;
        this.scopeRegistry = scopeRegistry;
        this.tokenReach = new TokenReach( virtualHostService, accessTokenService );
        this.proofs = new DpopProofs( sharedMapService, clock );
    }

    @Override
    protected void doHandle( final HttpServletRequest req, final HttpServletResponse res, final FilterChain chain )
        throws Exception
    {
        if ( ContextAccessor.current().getAuthInfo().isAuthenticated() )
        {
            chain.doFilter( req, res );
            return;
        }
        final String header = req.getHeader( "Authorization" );
        final boolean dpop = hasScheme( header, DPOP_PREFIX );
        if ( !dpop && !hasScheme( header, BEARER_PREFIX ) )
        {
            chain.doFilter( req, res );
            return;
        }
        final String token = header.substring( ( dpop ? DPOP_PREFIX : BEARER_PREFIX ).length() ).trim();
        switch ( accessTokenService.verify( VerifyAccessTokenParams.create().token( token ).build() ) )
        {
            case AccessTokenVerification.InvalidIssuer _ -> chain.doFilter( req, res );
            case AccessTokenVerification.Invalid _ -> reject( req, res, dpop, INVALID_TOKEN, "The access token is invalid or expired" );
            case AccessTokenVerification.Verified( AccessTokenClaims claims ) -> accept( claims, token, dpop, req, res, chain );
        }
    }

    private static boolean hasScheme( final String header, final String prefix )
    {
        return header != null && header.regionMatches( true, 0, prefix, 0, prefix.length() );
    }

    /**
     * @param dpop whether the token came under the {@code DPoP} scheme
     */
    private void accept( final AccessTokenClaims claims, final String token, final boolean dpop, final HttpServletRequest req,
                         final HttpServletResponse res, final FilterChain chain )
        throws Exception
    {
        final boolean challengeDpop = dpop || claims.getKeyThumbprint() != null;
        final VirtualHost virtualHost = VirtualHostHelper.getVirtualHost( req );
        final String path = VirtualHostHelper.getRequestedPath( req );
        final String requestUrl =
            virtualHost == null || path == null ? null : OAuthMetadata.origin( req.getScheme(), req.getServerName(), req.getServerPort() ) + path;
        final String refusal = virtualHost == null
            ? "No virtual host"
            : path == null ? "the path is not in canonical form, so it names no resource" : refusal( claims, virtualHost, requestUrl );
        if ( refusal != null )
        {
            LOG.debug( "Token [{}] not accepted on vhost [{}]: {}", claims.getTokenId(), virtualHost == null ? null : virtualHost.getName(),
                       refusal );
            reject( req, res, challengeDpop, INVALID_TOKEN, "The access token is not accepted here" );
            return;
        }
        final Optional<Grant> grant =
            claims.getGrantId() == null ? Optional.empty() : grantService.get( claims.getSubject(), claims.getGrantId() );
        if ( grant.isEmpty() )
        {
            LOG.debug( "Token [{}] rejected: no live grant [{}]", claims.getTokenId(), claims.getGrantId() );
            reject( req, res, challengeDpop, INVALID_TOKEN, "The access token has been revoked" );
            return;
        }
        if ( !virtualHost.acceptsAudience( grant.get().getAudience(), claims.getIssuer(), requestUrl ) )
        {
            LOG.debug( "Token [{}] not accepted on vhost [{}]: the grant's audience {} no longer names it", claims.getTokenId(),
                       virtualHost.getName(), grant.get().getAudience() );
            reject( req, res, challengeDpop, INVALID_TOKEN, "The access token is not accepted here" );
            return;
        }
        final String boundTo = claims.getKeyThumbprint();
        if ( !Objects.equals( boundTo, grant.get().getKeyThumbprint() ) )
        {
            LOG.debug( "Token [{}] rejected: its key is not the one grant [{}] is bound to", claims.getTokenId(), claims.getGrantId() );
            reject( req, res, challengeDpop, INVALID_TOKEN, "The access token is invalid or expired" );
            return;
        }
        if ( boundTo == null && dpop )
        {
            reject( req, res, true, INVALID_TOKEN, "The access token is not bound to a key: send it under the Bearer scheme" );
            return;
        }
        if ( boundTo != null )
        {
            final String refused = dpop
                ? proofRefusal( boundTo, token, req, requestUrl )
                : "The access token is bound to a key: send it under the DPoP scheme with a proof";
            if ( refused != null )
            {
                LOG.debug( "Token [{}] rejected: {}", claims.getTokenId(), refused );
                reject( req, res, true, dpop ? INVALID_PROOF : INVALID_TOKEN, refused );
                return;
            }
        }

        final AuthenticationInfo authInfo =
            securityService.authenticate( new VerifiedUserKeyAuthToken( claims.getSubject(), grant.get().getRestriction() ) );
        if ( !authInfo.isAuthenticated() )
        {
            LOG.debug( "Token [{}] rejected: user [{}] cannot be authenticated", claims.getTokenId(), claims.getSubject() );
            reject( req, res, challengeDpop, INVALID_TOKEN, "The access token is invalid or expired" );
            return;
        }

        ContextAccessor.current().getLocalScope().setAttribute( AuthenticationInfo.copyOf( authInfo )
                                                                    .actor( claims.getActor() )
                                                                    .accessToken( AccessTokenInfo.create()
                                                                                      .issuer( claims.getIssuer() )
                                                                                      .clientId( claims.getClientId() )
                                                                                      .grantId( claims.getGrantId() )
                                                                                      .scope( scopeHere( grant.get(), claims, virtualHost, req ) )
                                                                                      .audience( claims.getAudience() )
                                                                                      .build() )
                                                                    .build() );
        chain.doFilter( req, res );
    }

    /**
     * Why the vhost refuses the token, or null if it accepts it.
     *
     * @param requestUrl the external URL the request came to, without query
     */
    static String refusal( final AccessTokenClaims claims, final VirtualHost virtualHost, final String requestUrl )
    {
        final IdProviderKey idProvider = claims.getSubject().getIdProviderKey();
        final VirtualHostIdProvider vhostIdProvider = virtualHost.getIdProviders().get( idProvider );
        if ( vhostIdProvider == null )
        {
            return "id provider [" + idProvider + "] is not enabled";
        }
        if ( !vhostIdProvider.serves( IdProviderFlow.AUTOLOGIN ) )
        {
            return "the autologin flow is disabled for id provider [" + idProvider + "]";
        }
        // A verified token's issuer is XP's own, which is what a vhost declaring no audience expects.
        if ( virtualHost.acceptsAudience( claims.getAudience(), claims.getIssuer(), requestUrl ) )
        {
            return null;
        }
        final Set<String> served = virtualHost.getAudience();
        return served.isEmpty()
            ? "audience " + claims.getAudience() + " names neither this XP [" + claims.getIssuer() + "] nor a resource at or above [" +
                requestUrl + "], vhost declares no audience"
            : "audience " + claims.getAudience() + " is not served, vhost serves " + served;
    }

    /**
     * Why the request's proof does not prove the key the token is bound to, or null if it does.
     */
    /**
     * Returns the scopes of a grant without the identifiers that are ambiguous where the token is accepted, that is,
     * identifiers defined by two applications that are served there. The token is accepted where both its own
     * audiences and the audiences of the grant are accepted.
     */
    private Set<String> scopeHere( final Grant grant, final AccessTokenClaims claims, final VirtualHost virtualHost,
                                   final HttpServletRequest req )
    {
        if ( grant.getScope().stream().allMatch( XpScopes::isReserved ) )
        {
            return grant.getScope();
        }
        final IdProviderKey idProvider = claims.getSubject().getIdProviderKey();
        final TokenReach.Reach ofToken = tokenReach.of( idProvider, claims.getAudience(), virtualHost, req.getScheme(), req.getServerPort() );
        final TokenReach.Reach ofGrant = tokenReach.of( idProvider, grant.getAudience(), virtualHost, req.getScheme(), req.getServerPort() );
        final Set<String> conflicts =
            scopeRegistry.getConflicts( ofToken.mappings().stream().filter( ofGrant.mappings()::contains ).toList(),
                                        ofToken.managementByDefault() && ofGrant.managementByDefault() );
        return grant.getScope().stream().filter( id -> !conflicts.contains( id ) ).collect( Collectors.toCollection( LinkedHashSet::new ) );
    }

    private @Nullable String proofRefusal( final String boundTo, final String token, final HttpServletRequest req, final String requestUrl )
    {
        return switch ( proofs.check( DpopProofs.headers( req ), req.getMethod(), requestUrl, token ) )
        {
            case DpopProofs.Absent _ -> "The access token is bound to a key: send a DPoP proof";
            case DpopProofs.Refused( String reason ) -> reason;
            case DpopProofs.Valid proof when !boundTo.equals( proof.keyThumbprint() ) ->
                "The DPoP proof is signed by another key than the access token is bound to";
            case DpopProofs.Valid proof -> proofs.take( proof ) ? null : PROOF_USED_BEFORE;
        };
    }

    /**
     * @param dpop whether to challenge for a key-bound token, with the proof algorithm XP takes
     */
    private void reject( final HttpServletRequest req, final HttpServletResponse res, final boolean dpop, final String error,
                                final String description )
        throws IOException
    {
        final String challenge = ( dpop ? "DPoP" : "Bearer" ) + " error=\"" + error + "\", error_description=\"" + description + "\"" +
            ( dpop ? ", algs=\"" + DpopProofs.ALGORITHM + "\"" : "" );
        res.setHeader( BearerChallenge.HEADER, BearerChallenge.complete( challenge, req, scopeRegistry ) );
        res.sendError( HttpServletResponse.SC_UNAUTHORIZED );
    }
}
