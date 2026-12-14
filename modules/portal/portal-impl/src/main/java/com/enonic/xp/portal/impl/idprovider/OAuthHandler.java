package com.enonic.xp.portal.impl.idprovider;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.jspecify.annotations.Nullable;
import org.osgi.service.component.annotations.Reference;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.net.MediaType;

import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.i18n.LocaleService;
import com.enonic.xp.i18n.MessageBundle;
import com.enonic.xp.core.internal.security.MessageDigests;
import com.enonic.xp.core.internal.json.ObjectMapperHelper;
import com.enonic.xp.portal.PortalRequest;
import com.enonic.xp.portal.PortalResponse;
import com.enonic.xp.portal.impl.api.ScopeRegistry;
import com.enonic.xp.portal.idprovider.IdProviderControllerExecutionParams;
import com.enonic.xp.portal.idprovider.IdProviderControllerService;
import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.SecurityService;
import com.enonic.xp.security.RoleRestriction;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.security.auth.VerifiedUserKeyAuthToken;
import com.enonic.xp.security.token.AccessToken;
import com.enonic.xp.security.token.AccessTokenService;
import com.enonic.xp.security.token.Client;
import com.enonic.xp.security.token.CreateGrantParams;
import com.enonic.xp.security.token.Grant;
import com.enonic.xp.security.token.GrantService;
import com.enonic.xp.security.token.GrantTypes;
import com.enonic.xp.security.token.GrantWithRefreshToken;
import com.enonic.xp.security.token.IssueAccessTokenParams;
import com.enonic.xp.security.token.RedeemRefreshTokenParams;
import com.enonic.xp.security.token.RegisterClientParams;
import com.enonic.xp.security.token.Scope;
import com.enonic.xp.security.token.Scopes;
import com.enonic.xp.session.Session;
import com.enonic.xp.shared.SharedMapService;
import com.enonic.xp.web.HttpMethod;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.IdProviderFlow;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostHelper;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;
import com.enonic.xp.web.vhost.VirtualHostService;

import static java.util.Objects.requireNonNull;

/**
 * Serves the OAuth endpoints under {@code /_/idprovider/<idp>/} for an id provider's users:
 * <ul>
 * <li>{@code POST device/code}: a device code and a user code (RFC 8628).</li>
 * <li>{@code GET device}, {@code POST device}: the consent page for a device code, rendered by the id
 * provider; 401 when unauthenticated, so the vhost's interactive login takes over.</li>
 * <li>{@code GET authorize}, {@code POST authorize}: the consent page for an authorization request with
 * PKCE (RFC 6749, RFC 7636); the browser is then sent to a loopback or registered redirect URI with a
 * code, or with an error.</li>
 * <li>{@code POST token}: tokens for a device code, an authorization code or a refresh token.</li>
 * <li>{@code POST revoke}: ends the login a refresh token belongs to (RFC 7009).</li>
 * <li>{@code POST register}: a signed client id carrying the client metadata posted (RFC 7591).</li>
 * </ul>
 * What may be asked for and granted is checked here: against the scopes the APIs accept, the
 * client's record when it has one, the audiences XP serves, and the choice the user posted from
 * the page (see {@link OAuthConsentContext}). The page is the id provider's {@code oauthConsent}
 * function. An id provider without one gets the page of the {@code system} id provider when the vhost
 * serves that id provider and its app has the function; otherwise these endpoints answer 404. Sign-in
 * is always the id provider's own. The page's assets are served from the {@code system} id provider's
 * endpoint, so a vhost that offers the page and nothing else of that id provider gives it a flow list
 * without {@code login}, {@code autologin} and {@code logout}, e.g. a flow of its app's own.
 */
@Component(service = OAuthHandler.class)
public class OAuthHandler
{
    /**
     * The Enonic CLI's client id. XP knows the CLI for every id provider, so it logs in wherever a vhost
     * mapping serves the device or code flow, without a registration: with device login, or with the
     * authorization code flow and a loopback redirect when the browser runs on the same machine, and it
     * keeps its login with refresh tokens. This default client is overridden by an id provider that
     * registers a client with this id, e.g. to cap its scopes or disable it; removing that registration
     * restores the default one. With {@value #DEFAULT_CLI_CLIENT_PROPERTY} set to {@code false} in
     * {@code system.properties} there is no default client, and the CLI logs in only on an id provider
     * that registers it.
     */
    public static final String ENONIC_CLI = "enonic-cli";

    static final String DEFAULT_CLI_CLIENT_PROPERTY = "xp.defaultCliClient";

    static final String DEVICE_CODE_GRANT = GrantTypes.DEVICE_CODE;

    static final String REFRESH_TOKEN_GRANT = GrantTypes.REFRESH_TOKEN;

    static final String AUTHORIZATION_CODE_GRANT = GrantTypes.AUTHORIZATION_CODE;

    private static final Set<String> LOOPBACK_HOSTS = Set.of( "127.0.0.1", "[::1]", "localhost" );

    private static final Set<String> SERVED_CONNECTORS = Set.of( DispatchConstants.WEB_CONNECTOR, DispatchConstants.MANAGEMENT_CONNECTOR );

    /**
     * The request attribute holding the {@link OAuthConsentContext} data for the consent page.
     */
    public static final String CONTEXT_ATTRIBUTE = "com.enonic.xp.portal.idprovider.oauth.consent";

    static final String CONSENT_FUNCTION = "oauthConsent";

    private static final String INVALID_DPOP_PROOF = "invalid_dpop_proof";

    static final String LOGIN_FUNCTION = "handle401";

    private static final String CSRF_SESSION_ATTRIBUTE = "com.enonic.xp.portal.idprovider.device.csrf";

    private static final ObjectMapper MAPPER = ObjectMapperHelper.create();

    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * What only the posted form may say on the verification submit.
     */
    private static final Set<String> FORM_ONLY = Set.of( "approve", "scope", "request" );

    /**
     * What a revocation request may carry in its body only, so a refresh token stays out of URLs.
     */
    private static final Set<String> REVOCATION_FIELDS = Set.of( "token", "token_type_hint", "client_id" );

    private final GrantService grantService;

    private final AccessTokenService accessTokenService;

    private final SecurityService securityService;

    private final ScopeRegistry scopeService;

    private final LocaleService localeService;

    private final VirtualHostService virtualHostService;

    private final IdProviderControllerService idProviderControllerService;

    private final DeviceCodeStore store;

    private final AuthorizationCodeStore codes;

    private final DpopProofs proofs;

    private final Clock clock;

    private final boolean defaultCliClient;

    @Activate
    public OAuthHandler( @Reference final GrantService grantService, @Reference final AccessTokenService accessTokenService,
                               @Reference final SecurityService securityService, @Reference final ScopeRegistry scopeService,
                               @Reference final LocaleService localeService,
                               @Reference final VirtualHostService virtualHostService,
                               @Reference final IdProviderControllerService idProviderControllerService,
                               @Reference final SharedMapService sharedMapService )
    {
        this( grantService, accessTokenService, securityService, scopeService, localeService, virtualHostService, idProviderControllerService, sharedMapService,
              Clock.systemUTC() );
    }

    OAuthHandler( final GrantService grantService, final AccessTokenService accessTokenService, final SecurityService securityService,
                        final ScopeRegistry scopeService, final LocaleService localeService, final VirtualHostService virtualHostService,
                        final IdProviderControllerService idProviderControllerService,
                        final SharedMapService sharedMapService, final Clock clock )
    {
        this.grantService = grantService;
        this.accessTokenService = accessTokenService;
        this.securityService = securityService;
        this.scopeService = scopeService;
        this.localeService = localeService;
        this.virtualHostService = virtualHostService;
        this.idProviderControllerService = idProviderControllerService;
        this.store = new DeviceCodeStore( sharedMapService, clock );
        this.codes = new AuthorizationCodeStore( sharedMapService, clock );
        this.proofs = new DpopProofs( sharedMapService, clock );
        this.clock = clock;
        this.defaultCliClient = Boolean.parseBoolean( System.getProperty( DEFAULT_CLI_CLIENT_PROPERTY, "true" ) );
    }

    /**
     * The id provider whose {@code oauthConsent} renders the consent page for the id provider's
     * requests on the request's vhost: its own, else the {@code system} id provider's when the vhost
     * serves that id provider. Empty when there is no page, so device login and the authorization code
     * flow are not supported.
     */
    Optional<IdProviderKey> consentPage( final PortalRequest request, final IdProviderKey idProvider )
    {
        if ( idProviderControllerService.hasFunction( idProvider, CONSENT_FUNCTION ) )
        {
            return Optional.of( idProvider );
        }
        final IdProviderKey fallback = IdProviderKey.system();
        final VirtualHost virtualHost = request.getVirtualHost();
        return virtualHost != null && virtualHost.getIdProviders().containsKey( fallback ) &&
            idProviderControllerService.hasFunction( fallback, CONSENT_FUNCTION ) ? Optional.of( fallback ) : Optional.empty();
    }

    /**
     * @param settings the id provider's settings on the vhost: its flows (empty means no restriction)
     */
    public PortalResponse handle( final PortalRequest request, final IdProviderKey idProvider, final String endpoint,
                                  final VirtualHostIdProvider settings )
    {
        final HttpMethod method = request.getMethod();
        return switch ( endpoint )
        {
            case OAuthEndpoints.DEVICE_CODE -> requirePost( method, () -> {
                requireSupport( request, idProvider );
                return deviceAuthorization( request, idProvider );
            } );
            case OAuthEndpoints.TOKEN -> requirePost( method, () -> token( request, idProvider, settings ) );
            case OAuthEndpoints.REVOKE -> requirePost( method, () -> revocation( request, idProvider ) );
            case OAuthEndpoints.REGISTER -> requirePost( method, () -> registration( request, idProvider ) );
            case OAuthEndpoints.AUTHORIZE -> switch ( method )
            {
                case GET, HEAD ->
                {
                    requireSupport( request, idProvider );
                    yield authorizationRequest( request, idProvider, settings );
                }
                case POST ->
                {
                    requireSupport( request, idProvider );
                    yield authorizationSubmit( request, idProvider, settings );
                }
                default -> throw methodNotAllowed( method );
            };
            case OAuthEndpoints.DEVICE -> switch ( method )
            {
                case GET, HEAD ->
                {
                    requireSupport( request, idProvider );
                    yield verificationPage( request, idProvider, settings );
                }
                case POST ->
                {
                    requireSupport( request, idProvider );
                    yield verificationSubmit( request, idProvider, settings );
                }
                default -> throw methodNotAllowed( method );
            };
            default -> throw WebException.notFound( "Not a valid idprovider url pattern" );
        };
    }

    private IdProviderKey requireSupport( final PortalRequest request, final IdProviderKey idProvider )
    {
        return consentPage( request, idProvider ).orElseThrow( () -> WebException.notFound(
            String.format( "'%s' id provider has no consent page (%s), nor has '%s' id provider on this vhost", idProvider,
                           CONSENT_FUNCTION, IdProviderKey.system() ) ) );
    }

    private static PortalResponse requirePost( final HttpMethod method, final java.util.function.Supplier<PortalResponse> handler )
    {
        if ( method != HttpMethod.POST )
        {
            throw methodNotAllowed( method );
        }
        return handler.get();
    }

    private static WebException methodNotAllowed( final HttpMethod method )
    {
        return new WebException( HttpStatus.METHOD_NOT_ALLOWED, String.format( "Method %s not allowed", method ) );
    }

    private PortalResponse deviceAuthorization( final PortalRequest request, final IdProviderKey idProvider )
    {
        final String clientId = clientId( request );
        if ( clientId == null )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_request", "Missing client_id" );
        }
        final Optional<Client> client = client( idProvider, clientId );
        final PortalResponse refused = refusal( clientId, client, GrantTypes.DEVICE_CODE );
        if ( refused != null )
        {
            return refused;
        }
        final Asked asked = asked( request, idProvider, client.get() );
        if ( asked.error() != null )
        {
            return oauthError( HttpStatus.BAD_REQUEST, asked.error(), asked.description() );
        }
        final DeviceCodeStore.Pending pending = store.create( idProvider, clientId, asked.scope(), asked.audience() );

        final String url = request.getUrl();
        final int query = url.indexOf( '?' );
        final String endpointUrl = query < 0 ? url : url.substring( 0, query );
        final String verificationUri = endpointUrl.substring( 0, endpointUrl.length() - "/code".length() );
        final String userCode = DeviceCodeStore.formatUserCode( pending.userCode() );

        final Map<String, Object> body = new LinkedHashMap<>();
        body.put( "device_code", pending.deviceCode() );
        body.put( "user_code", userCode );
        body.put( "verification_uri", verificationUri );
        body.put( "verification_uri_complete", verificationUri + "?user_code=" + userCode );
        body.put( "expires_in", DeviceCodeStore.CODE_TTL_SECONDS );
        body.put( "interval", DeviceCodeStore.POLL_INTERVAL_SECONDS );
        return json( HttpStatus.OK, body );
    }

    /**
     * What a request asks for, resolved: the scopes and audiences a grant would hold, or the OAuth
     * error refusing them.
     */
    private record Asked(Set<String> scope, Set<String> audience, @Nullable String error, @Nullable String description)
    {
        static Asked refused( final String error, final String description )
        {
            return new Asked( Set.of(), Set.of(), error, description );
        }
    }

    /**
     * Resolves the {@code scope} and {@code resource} parameters against the declared scopes,
     * what XP serves, and the client's lists.
     */
    private Asked asked( final PortalRequest request, final IdProviderKey idProvider, final Client client )
    {
        final Set<String> clientResource = client.getResource();
        final Set<String> requestedAudience = withinClient( audience( request ), clientResource );
        if ( requestedAudience == null )
        {
            return Asked.refused( "invalid_target", "Resource beyond the client's: " + clientResource );
        }
        final Set<String> audience;
        if ( requestedAudience.isEmpty() )
        {
            audience = new LinkedHashSet<>();
            audience.add( accessTokenService.getIssuer() );
            final VirtualHost here = request.getVirtualHost();
            if ( here != null )
            {
                if ( here.getAudience().isEmpty() )
                {
                    audience.add( here.identifier( request.getScheme(), request.getHost(), request.getPort() ) );
                }
                else
                {
                    audience.addAll( here.getAudience() );
                }
            }
        }
        else
        {
            final Set<String> unknown = new LinkedHashSet<>();
            for ( final String resource : requestedAudience )
            {
                if ( !isServed( request, resource ) )
                {
                    unknown.add( resource );
                }
            }
            if ( !unknown.isEmpty() )
            {
                return Asked.refused( "invalid_target", "Unknown resource " + unknown );
            }
            audience = requestedAudience;
        }
        final Scopes known = scopesFor( request, idProvider, audience );
        final Set<String> clientScope = client.getScope();
        final Set<String> scope = withinClient( scopes( param( request, "scope" ) ), clientScope );
        if ( scope == null )
        {
            return Asked.refused( "invalid_scope", "Scope beyond the client's: " + clientScope );
        }
        if ( known.isEmpty() )
        {
            if ( !scope.isEmpty() )
            {
                return Asked.refused( "invalid_scope", "No scopes are declared for " + audience + "; ask for none" );
            }
        }
        else
        {
            if ( scope.isEmpty() && accessTokenService.isSelfRegisteredClientId( client.getId() ) )
            {
                return Asked.refused( "invalid_scope", "scope is required; known scopes: " + known.getIds() );
            }
            final Set<String> unknown = new LinkedHashSet<>( scope );
            unknown.removeAll( known.getIds() );
            if ( !unknown.isEmpty() )
            {
                return Asked.refused( "invalid_scope", "Unknown scope " + unknown + "; known scopes: " + known.getIds() );
            }
        }
        return new Asked( scope, audience, null, null );
    }

    /**
     * {@code GET authorize}: checks the request, then shows the consent page to a signed-in user.
     * A request with a redirect URI the client may not use is answered here; any other fault is
     * reported to the client at its redirect URI, with the state it sent.
     */
    private PortalResponse authorizationRequest( final PortalRequest request, final IdProviderKey idProvider,
                                                  final VirtualHostIdProvider settings )
    {
        final String clientId = clientId( request );
        if ( clientId == null )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_request", "Missing client_id" );
        }
        final String redirectUri = param( request, "redirect_uri" );
        if ( redirectUri == null || redirectUri.isBlank() )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_request", "Missing redirect_uri" );
        }
        final Optional<Client> client = client( idProvider, clientId );
        if ( client.isEmpty() )
        {
            return unknownClient( clientId );
        }
        if ( !redirectAllowed( redirectUri.trim(), client.get() ) )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_request",
                               "redirect_uri must be one registered for the client, or a loopback address for a client that registered none" );
        }
        final String state = param( request, "state" );
        if ( !"code".equals( param( request, "response_type" ) ) )
        {
            return redirectError( redirectUri.trim(), state, "unsupported_response_type", "response_type must be code" );
        }
        final PortalResponse refused = refusal( client.get(), GrantTypes.AUTHORIZATION_CODE );
        if ( refused != null )
        {
            return redirectError( redirectUri.trim(), state, "unauthorized_client", errorDescription( refused ) );
        }
        final String codeChallenge = param( request, "code_challenge" );
        if ( !"S256".equals( param( request, "code_challenge_method" ) ) || !AuthorizationCodeStore.isChallenge( codeChallenge ) )
        {
            return redirectError( redirectUri.trim(), state, "invalid_request", "A code_challenge with code_challenge_method S256 is required" );
        }
        final Asked asked = asked( request, idProvider, client.get() );
        if ( asked.error() != null )
        {
            return redirectError( redirectUri.trim(), state, asked.error(), asked.description() );
        }
        requireInteractiveSignIn( request );
        final Optional<User> user = signedInUserOf( idProvider );
        if ( user.isEmpty() )
        {
            return notSignedIn( request, idProvider, settings );
        }
        final AuthorizationCodeStore.PendingAuthorization pending =
            codes.createRequest( idProvider, clientId, redirectUri.trim(), state, codeChallenge, asked.scope(), asked.audience(),
                                 user.get().getKey() );
        return render( request, idProvider,
                       OAuthConsentContext.Confirm.forCode( idProvider, user.get(), pending.id(), clientId, client.get(),
                                                           accessTokenService.isSelfRegisteredClientId( clientId ),
                                                           pending.scope(), pending.audience(), localizedScopes( request, idProvider, pending.audience() ),
                                                           heldScopes( request, idProvider, user.get().getKey(), clientId, pending.audience() ),
                                                           csrfToken( user.get().getKey() ), pending.redirectUri() ) );
    }

    /**
     * {@code POST authorize}: records the decision and sends the browser back to the client.
     */
    private PortalResponse authorizationSubmit( final PortalRequest request, final IdProviderKey idProvider,
                                                 final VirtualHostIdProvider settings )
    {
        requireInteractiveSignIn( request );
        final Optional<User> user = signedInUserOf( idProvider );
        if ( user.isEmpty() )
        {
            return notSignedIn( request, idProvider, settings );
        }
        if ( !csrfToken( user.get().getKey() ).equals( param( request, "_csrf" ) ) )
        {
            throw WebException.forbidden( "Invalid or missing form token" );
        }
        if ( queryNames( request.getRawRequest().getQueryString() ).stream().anyMatch( FORM_ONLY::contains ) )
        {
            throw WebException.badRequest( "approve, scope and request are form fields, not query parameters" );
        }
        final String requestId = param( request, "request" );
        final Optional<AuthorizationCodeStore.PendingAuthorization> taken =
            requestId == null ? Optional.empty() : codes.takeRequest( idProvider, requestId, user.get().getKey() );
        if ( taken.isEmpty() )
        {
            final Optional<AuthorizationCodeStore.PendingAuthorization> reshown =
                requestId == null ? Optional.empty() : codes.showRequest( idProvider, requestId, user.get().getKey() );
            if ( reshown.isEmpty() )
            {
                throw WebException.badRequest( "The authorization request is unknown, decided or timed out" );
            }
            final AuthorizationCodeStore.PendingAuthorization p = reshown.get();
            final Client client = client( idProvider, p.clientId() )
                .orElseThrow( () -> WebException.badRequest( "The client of the authorization request is no longer known" ) );
            return render( request, idProvider,
                           OAuthConsentContext.Confirm.forCode( idProvider, user.get(), p.id(), p.clientId(), client,
                                                               accessTokenService.isSelfRegisteredClientId( p.clientId() ), p.scope(),
                                                               p.audience(), localizedScopes( request, idProvider, p.audience() ),
                                                               heldScopes( request, idProvider, user.get().getKey(), p.clientId(), p.audience() ),
                                                               csrfToken( user.get().getKey() ), p.redirectUri() ) );
        }
        final AuthorizationCodeStore.PendingAuthorization pending = taken.get();
        if ( !"true".equals( param( request, "approve" ) ) )
        {
            return redirectError( pending.redirectUri(), pending.state(), "access_denied", null );
        }
        final Scopes known = scopesFor( request, idProvider, pending.audience() );
        if ( known.isEmpty() && !pending.scope().isEmpty() )
        {
            return redirectError( pending.redirectUri(), pending.state(), "access_denied", "The scopes asked for no longer exist" );
        }
        final Set<String> kept = new LinkedHashSet<>( request.getParams().get( "scope" ) );
        known.stream().filter( Scope::isRequired ).map( Scope::getId ).forEach( kept::add );
        kept.retainAll( pending.scope() );
        kept.retainAll( known.getIds() );
        if ( !pending.scope().isEmpty() && kept.isEmpty() )
        {
            return redirectError( pending.redirectUri(), pending.state(), "access_denied", "No permission was kept" );
        }
        final RoleRestriction restriction = ContextAccessor.current().getAuthInfo().getRestriction();
        final AuthorizationCodeStore.IssuedCode issued = codes.issue( pending, user.get().getKey(), kept, restriction );
        final Map<String, String> params = new LinkedHashMap<>();
        params.put( "code", issued.code() );
        if ( pending.state() != null )
        {
            params.put( "state", pending.state() );
        }
        return redirect( pending.redirectUri(), params );
    }

    private PortalResponse authorizationCodeGrant( final PortalRequest request, final IdProviderKey idProvider,
                                                   final DpopProofs.@Nullable Valid proof )
    {
        final String code = trimmed( param( request, "code" ) );
        final String clientId = trimmed( clientId( request ) );
        final String redirectUri = trimmed( param( request, "redirect_uri" ) );
        final String codeVerifier = trimmed( param( request, "code_verifier" ) );
        for ( final Map.Entry<String, String> required : Map.of( "code", code, "client_id", clientId, "redirect_uri", redirectUri, "code_verifier",
                                                                  codeVerifier ).entrySet() )
        {
            if ( required.getValue().isEmpty() )
            {
                return oauthError( HttpStatus.BAD_REQUEST, "invalid_request", "Missing " + required.getKey() );
            }
        }
        final Optional<Client> client = client( idProvider, clientId );
        final PortalResponse refused = refusal( clientId, client, GrantTypes.AUTHORIZATION_CODE );
        if ( refused != null )
        {
            return refused;
        }
        if ( proof != null && codes.isIssued( idProvider, code ) && !proofs.take( proof ) )
        {
            return proofUsedBefore();
        }
        final Optional<AuthorizationCodeStore.IssuedCode> taken = codes.redeem( idProvider, code );
        if ( taken.isEmpty() )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_grant", "Invalid, used or expired code" );
        }
        final AuthorizationCodeStore.IssuedCode issued = taken.get();
        if ( !issued.clientId().equals( clientId ) || !issued.redirectUri().equals( redirectUri ) ||
            !AuthorizationCodeStore.verifies( codeVerifier, issued.codeChallenge() ) )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_grant", "The code was not issued to this client, redirect_uri and verifier" );
        }
        final PortalResponse beyond = beyondClient( client.get(), issued.scope(), issued.audience() );
        if ( beyond != null )
        {
            return beyond;
        }
        final Set<String> audience = tokenAudience( request, issued.audience() );
        if ( audience == null )
        {
            return beyondGrant( issued.audience() );
        }
        if ( !maySignIn( issued.subject() ) )
        {
            return userRefused();
        }
        final GrantWithRefreshToken grant = grantService.create( CreateGrantParams.create()
                                                                     .subject( issued.subject() )
                                                                     .clientId( issued.clientId() )
                                                                     .scope( issued.scope() )
                                                                     .audience( issued.audience() )
                                                                     .restriction( issued.restriction() )
                                                                     .ttl( client.get().getGrantTtl() )
                                                                     .keyThumbprint( proof == null ? null : proof.keyThumbprint() )
                                                                     .build() );
        return tokenResponse( grant, client.get(), audience );
    }

    /**
     * {@code POST register}: reads the client metadata (RFC 7591) and answers with the client id
     * that carries it. A client that wants a secret, or names a grant type or URI XP cannot take,
     * is refused.
     */
    private PortalResponse registration( final PortalRequest request, final IdProviderKey idProvider )
    {
        final JsonNode metadata;
        try
        {
            final Object body = request.getBody();
            metadata = body == null ? null : MAPPER.readTree( body.toString() );
        }
        catch ( JsonProcessingException e )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_client_metadata", "The body is not JSON" );
        }
        if ( metadata == null || !metadata.isObject() )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_client_metadata", "The body must be a JSON object" );
        }
        final String authMethod = metadata.path( "token_endpoint_auth_method" ).asText( "none" );
        if ( !"none".equals( authMethod ) )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_client_metadata",
                               "Only public clients register here: token_endpoint_auth_method must be none" );
        }
        final List<String> grantTypes = strings( metadata, "grant_types" );
        final Client registered;
        try
        {
            registered = accessTokenService.registerClient( RegisterClientParams.create()
                                                     .idProvider( idProvider )
                                                     .displayName( text( metadata, "client_name" ) )
                                                     .uri( text( metadata, "client_uri" ) )
                                                     .logoUri( text( metadata, "logo_uri" ) )
                                                     .policyUri( text( metadata, "policy_uri" ) )
                                                     .tosUri( text( metadata, "tos_uri" ) )
                                                     .grantTypes( grantTypes.isEmpty() ? List.of( GrantTypes.AUTHORIZATION_CODE ) : grantTypes )
                                                     .redirectUris( strings( metadata, "redirect_uris" ) )
                                                     .scope( scopes( text( metadata, "scope" ) ) )
                                                     .resource( strings( metadata, "resource" ) )
                                                     .build() );
        }
        catch ( IllegalArgumentException e )
        {
            final boolean redirect = e.getMessage() != null && e.getMessage().contains( "redirectUri" );
            return oauthError( HttpStatus.BAD_REQUEST, redirect ? "invalid_redirect_uri" : "invalid_client_metadata", e.getMessage() );
        }
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put( "client_id", registered.getId() );
        body.put( "client_id_issued_at", clock.instant().getEpochSecond() );
        body.put( "token_endpoint_auth_method", "none" );
        body.put( "client_name", registered.getDisplayName() );
        putIfPresent( body, "client_uri", registered.getUri() );
        putIfPresent( body, "logo_uri", registered.getLogoUri() );
        putIfPresent( body, "policy_uri", registered.getPolicyUri() );
        putIfPresent( body, "tos_uri", registered.getTosUri() );
        body.put( "grant_types", List.copyOf( registered.getGrantTypes() ) );
        body.put( "redirect_uris", List.copyOf( registered.getRedirectUris() ) );
        if ( !registered.getScope().isEmpty() )
        {
            body.put( "scope", String.join( " ", registered.getScope() ) );
        }
        if ( !registered.getResource().isEmpty() )
        {
            body.put( "resource", List.copyOf( registered.getResource() ) );
        }
        return json( HttpStatus.CREATED, body );
    }

    private static @Nullable String text( final JsonNode node, final String name )
    {
        final JsonNode value = node.get( name );
        return value != null && value.isTextual() && !value.asText().isBlank() ? value.asText().trim() : null;
    }

    private static List<String> strings( final JsonNode node, final String name )
    {
        final List<String> values = new ArrayList<>();
        final JsonNode array = node.get( name );
        if ( array != null && array.isArray() )
        {
            array.forEach( value -> {
                if ( value.isTextual() && !value.asText().isBlank() )
                {
                    values.add( value.asText().trim() );
                }
            } );
        }
        return values;
    }

    private static void putIfPresent( final Map<String, Object> map, final String key, final @Nullable String value )
    {
        if ( value != null )
        {
            map.put( key, value );
        }
    }

    /**
     * Whether the browser may be sent to the redirect URI. A client that registered redirect URIs is
     * sent to one of them only; a loopback one matches on any port (RFC 8252, section 7.3). A client
     * that registered none is a native one and is sent to a loopback address only.
     */
    static boolean redirectAllowed( final String redirectUri, final Client client )
    {
        final URI uri;
        try
        {
            uri = new URI( redirectUri );
        }
        catch ( URISyntaxException e )
        {
            return false;
        }
        if ( !uri.isAbsolute() || uri.getFragment() != null )
        {
            return false;
        }
        final Set<String> registered = client.getRedirectUris();
        if ( registered.contains( redirectUri ) )
        {
            return true;
        }
        if ( !isLoopback( uri ) )
        {
            return false;
        }
        return registered.isEmpty() || registered.stream().anyMatch( candidate -> sameButPort( candidate, uri ) );
    }

    private static boolean isLoopback( final URI uri )
    {
        return "http".equals( uri.getScheme() ) && uri.getHost() != null && LOOPBACK_HOSTS.contains( uri.getHost().toLowerCase( Locale.ROOT ) );
    }

    private static boolean sameButPort( final String registered, final URI uri )
    {
        final URI candidate = URI.create( registered );
        return isLoopback( candidate ) && candidate.getHost().equalsIgnoreCase( uri.getHost() ) &&
            Objects.equals( candidate.getRawUserInfo(), uri.getRawUserInfo() ) && Objects.equals( candidate.getRawPath(), uri.getRawPath() ) &&
            Objects.equals( candidate.getRawQuery(), uri.getRawQuery() );
    }

    private static PortalResponse redirectError( final String redirectUri, final @Nullable String state, final String error,
                                                 final @Nullable String description )
    {
        final Map<String, String> params = new LinkedHashMap<>();
        params.put( "error", error );
        if ( description != null )
        {
            params.put( "error_description", description );
        }
        if ( state != null )
        {
            params.put( "state", state );
        }
        return redirect( redirectUri, params );
    }

    /**
     * Sends the browser to the redirect URI with the parameters added to its query.
     */
    private static PortalResponse redirect( final String redirectUri, final Map<String, String> params )
    {
        final StringBuilder location = new StringBuilder( redirectUri );
        location.append( redirectUri.indexOf( '?' ) < 0 ? '?' : '&' );
        boolean first = true;
        for ( final Map.Entry<String, String> param : params.entrySet() )
        {
            if ( !first )
            {
                location.append( '&' );
            }
            first = false;
            location.append( URLEncoder.encode( param.getKey(), StandardCharsets.UTF_8 ) )
                .append( '=' )
                .append( URLEncoder.encode( param.getValue(), StandardCharsets.UTF_8 ) );
        }
        return PortalResponse.create()
            .status( HttpStatus.FOUND )
            .header( "Location", location.toString() )
            .header( "Cache-Control", "no-store" )
            .header( "Pragma", "no-cache" )
            .build();
    }

    private static String errorDescription( final PortalResponse oauthError )
    {
        try
        {
            final JsonNode body = MAPPER.readTree( (String) oauthError.getBody() );
            return body.path( "error_description" ).asText( null );
        }
        catch ( JsonProcessingException e )
        {
            return null;
        }
    }

    private PortalResponse verificationPage( final PortalRequest request, final IdProviderKey idProvider,
                                              final VirtualHostIdProvider settings )
    {
        requireInteractiveSignIn( request );
        final Optional<User> user = signedInUserOf( idProvider );
        if ( user.isEmpty() )
        {
            return notSignedIn( request, idProvider, settings );
        }
        final String userCode = param( request, "user_code" );
        if ( userCode == null || userCode.isBlank() )
        {
            return render( request, idProvider, new OAuthConsentContext.Enter( idProvider, user.get(), null ) );
        }
        final Optional<DeviceCodeStore.Pending> pending = store.findByUserCode( idProvider, userCode );
        if ( pending.isEmpty() || pending.get().status() != DeviceCodeStore.Status.PENDING )
        {
            return render( request, idProvider, new OAuthConsentContext.Enter( idProvider, user.get(), OAuthConsentContext.INVALID_CODE ) );
        }
        final DeviceCodeStore.Pending p = pending.get();
        final Optional<Client> client = client( idProvider, p.clientId() );
        if ( client.isEmpty() || !store.show( idProvider, userCode, user.get().getKey() ) )
        {
            return render( request, idProvider, new OAuthConsentContext.Enter( idProvider, user.get(), OAuthConsentContext.INVALID_CODE ) );
        }
        return render( request, idProvider,
                       OAuthConsentContext.Confirm.forDevice( idProvider, user.get(), DeviceCodeStore.formatUserCode( p.userCode() ),
                                                             p.clientId(), client.get(),
                                                             accessTokenService.isSelfRegisteredClientId( p.clientId() ),
                                                             p.scope(), p.audience(), localizedScopes( request, idProvider, p.audience() ),
                                                             heldScopes( request, idProvider, user.get().getKey(), p.clientId(), p.audience() ),
                                                             csrfToken( user.get().getKey() ) ) );
    }

    private PortalResponse verificationSubmit( final PortalRequest request, final IdProviderKey idProvider,
                                                final VirtualHostIdProvider settings )
    {
        requireInteractiveSignIn( request );
        final Optional<User> user = signedInUserOf( idProvider );
        if ( user.isEmpty() )
        {
            return notSignedIn( request, idProvider, settings );
        }
        if ( !csrfToken( user.get().getKey() ).equals( param( request, "_csrf" ) ) )
        {
            throw WebException.forbidden( "Invalid or missing form token" );
        }
        // The decision is the form's alone. Query and form parameters arrive merged, query first, so a
        // link that opened the page could otherwise carry the choice.
        if ( queryNames( request.getRawRequest().getQueryString() ).stream().anyMatch( FORM_ONLY::contains ) )
        {
            throw WebException.badRequest( "approve, scope and request are form fields, not query parameters" );
        }
        final String userCode = param( request, "user_code" );
        final boolean approve = "true".equals( param( request, "approve" ) );
        final Optional<DeviceCodeStore.Pending> pending = userCode == null ? Optional.empty() : store.findByUserCode( idProvider, userCode );
        if ( pending.isEmpty() )
        {
            return render( request, idProvider,
                           new OAuthConsentContext.Enter( idProvider, user.get(), OAuthConsentContext.INVALID_CODE ) );
        }
        final Scopes known = scopesFor( request, idProvider, pending.get().audience() );
        final Set<String> kept = new LinkedHashSet<>( request.getParams().get( "scope" ) );
        known.stream().filter( Scope::isRequired ).map( Scope::getId ).forEach( kept::add );
        kept.retainAll( pending.get().scope() );
        kept.retainAll( known.getIds() );
        final boolean granted = approve && ( pending.get().scope().isEmpty() || ( known.isNotEmpty() && !kept.isEmpty() ) );
        final RoleRestriction restriction = ContextAccessor.current().getAuthInfo().getRestriction();
        return switch ( store.resolve( idProvider, userCode, granted, user.get().getKey(), kept, restriction ) )
        {
            case GONE -> render( request, idProvider, new OAuthConsentContext.Enter( idProvider, user.get(), OAuthConsentContext.INVALID_CODE ) );
            case SHOWN_TO_ANOTHER -> verificationPage( request, idProvider, settings );
            case RESOLVED -> render( request, idProvider, new OAuthConsentContext.Done( idProvider, user.get(), granted ) );
        };
    }

    /**
     * The scopes the user's logins of the client hold for the audiences asked for, with the scopes those
     * include. A login holds an audience the way a refresh does: the audience itself or a URL above it.
     * The consent page marks them, so the user sees what a request adds.
     */
    private Set<String> heldScopes( final PortalRequest request, final IdProviderKey idProvider, final PrincipalKey user,
                                    final String clientId, final Set<String> audience )
    {
        final Scopes known = scopesFor( request, idProvider, audience );
        final Set<String> held = new LinkedHashSet<>();
        grantService.list( user )
            .stream()
            .filter( grant -> grant.getClientId().equals( clientId ) && audience.stream()
                .allMatch( resource -> grant.getAudience().stream().anyMatch( has -> holds( has, resource ) ) ) )
            .forEach( grant -> held.addAll( known.expand( grant.getScope() ) ) );
        return held;
    }

    /**
     * The scopes a token for the audiences may be asked for, as the consent page shows them: a title or description
     * that names a phrase of its application is worded in the language the browser prefers, where the application has
     * it. Among these an id names one scope, though two applications may define it elsewhere.
     */
    private Scopes localizedScopes( final PortalRequest request, final IdProviderKey idProvider, final Set<String> audience )
    {
        return scopesFor( request, idProvider, audience ).stream().map( scope -> {
            final ApplicationKey application = scope.getApplication();
            if ( application == null || scope.getTitleI18nKey() == null && scope.getDescriptionI18nKey() == null )
            {
                return scope;
            }
            final MessageBundle bundle =
                localeService.getBundle( application, localeService.getSupportedLocale( request.getLocales(), application ) );
            return Scope.create()
                .id( scope.getId() )
                .application( application )
                .title( phrase( bundle, scope.getTitleI18nKey(), scope.getTitle() ) )
                .titleI18nKey( scope.getTitleI18nKey() )
                .description( phrase( bundle, scope.getDescriptionI18nKey(), scope.getDescription() ) )
                .descriptionI18nKey( scope.getDescriptionI18nKey() )
                .includes( scope.getIncludes() )
                .required( scope.isRequired() )
                .build();
        } ).collect( Scopes.collector() );
    }

    private static @Nullable String phrase( final @Nullable MessageBundle bundle, final @Nullable String key, final @Nullable String text )
    {
        if ( bundle == null || key == null )
        {
            return text;
        }
        try
        {
            final String phrase = bundle.localize( key );
            return phrase == null ? text : phrase;
        }
        catch ( IllegalArgumentException e )
        {
            return text;
        }
    }

    /**
     * Renders the page through the {@code oauthConsent} function of the id provider's {@link #consentPage}.
     */
    private PortalResponse render( final PortalRequest request, final IdProviderKey idProvider, final OAuthConsentContext context )
    {
        final IdProviderKey owner = requireSupport( request, idProvider );
        if ( request.getRawRequest() != null )
        {
            request.getRawRequest().setAttribute( CONTEXT_ATTRIBUTE, context.toMap() );
        }
        try
        {
            final PortalResponse page = idProviderControllerService.execute( IdProviderControllerExecutionParams.create()
                                                                                 .idProviderKey( owner )
                                                                                 .functionName( CONSENT_FUNCTION )
                                                                                 .portalRequest( request )
                                                                                 .build() );
            if ( page == null )
            {
                throw WebException.internalServerError( String.format( "'%s' id provider's %s returned no response", owner,
                                                                        CONSENT_FUNCTION ) );
            }
            return page;
        }
        catch ( IOException e )
        {
            throw new UncheckedIOException( e );
        }
    }

    private PortalResponse token( final PortalRequest request, final IdProviderKey idProvider, final VirtualHostIdProvider settings )
    {
        final String grantType = param( request, "grant_type" );
        final DpopProofs.Valid proof;
        switch ( proof( request ) )
        {
            case DpopProofs.Refused( String reason ) ->
            {
                return oauthError( HttpStatus.BAD_REQUEST, INVALID_DPOP_PROOF, reason );
            }
            case DpopProofs.Valid valid -> proof = valid;
            case DpopProofs.Absent _ -> proof = null;
        }
        if ( DEVICE_CODE_GRANT.equals( grantType ) )
        {
            if ( !settings.serves( IdProviderFlow.DEVICE ) )
            {
                return oauthError( HttpStatus.BAD_REQUEST, "unauthorized_client", "The device flow is disabled here" );
            }
            requireSupport( request, idProvider );
            return deviceCodeGrant( request, idProvider, proof );
        }
        if ( AUTHORIZATION_CODE_GRANT.equals( grantType ) )
        {
            if ( !settings.serves( IdProviderFlow.CODE ) )
            {
                return oauthError( HttpStatus.BAD_REQUEST, "unauthorized_client", "The authorization code flow is disabled here" );
            }
            requireSupport( request, idProvider );
            return authorizationCodeGrant( request, idProvider, proof );
        }
        if ( REFRESH_TOKEN_GRANT.equals( grantType ) )
        {
            return refreshTokenGrant( request, idProvider, proof );
        }
        return oauthError( HttpStatus.BAD_REQUEST, "unsupported_grant_type", null );
    }

    /**
     * The DPoP proof (RFC 9449) of the token request, checked for the URL the client sent it to. It is
     * taken as used by the grant the request asks for, once the request's credentials hold.
     */
    private DpopProofs.Result proof( final PortalRequest request )
    {
        final HttpServletRequest raw = request.getRawRequest();
        final List<String> headers = raw == null ? List.of() : DpopProofs.headers( raw );
        if ( headers.isEmpty() )
        {
            return new DpopProofs.Absent();
        }
        final String path = VirtualHostHelper.getRequestedPath( raw );
        if ( path == null )
        {
            return new DpopProofs.Refused( "The request's path is not in canonical form" );
        }
        return proofs.check( headers, request.getMethod().toString(),
                              OAuthMetadata.origin( request.getScheme(), request.getHost(), request.getPort() ) + path );
    }

    /**
     * The answer to a proof that was taken before.
     */
    private static PortalResponse proofUsedBefore()
    {
        return oauthError( HttpStatus.BAD_REQUEST, INVALID_DPOP_PROOF, "The DPoP proof was used before" );
    }

    private PortalResponse deviceCodeGrant( final PortalRequest request, final IdProviderKey idProvider,
                                            final DpopProofs.@Nullable Valid proof )
    {
        final String deviceCode = param( request, "device_code" );
        if ( deviceCode == null || deviceCode.isBlank() )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_request", "Missing device_code" );
        }
        final String clientId = clientId( request );
        if ( clientId == null )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_request", "Missing client_id" );
        }
        return switch ( store.poll( idProvider, deviceCode, clientId, () -> proof == null || proofs.take( proof ) ) )
        {
            case DeviceCodeStore.Outcome.Waiting _ -> oauthError( HttpStatus.BAD_REQUEST, "authorization_pending", null );
            case DeviceCodeStore.Outcome.SlowDown _ -> oauthError( HttpStatus.BAD_REQUEST, "slow_down", null );
            case DeviceCodeStore.Outcome.Denied _ -> oauthError( HttpStatus.BAD_REQUEST, "access_denied", null );
            case DeviceCodeStore.Outcome.Expired _ -> oauthError( HttpStatus.BAD_REQUEST, "expired_token", null );
            case DeviceCodeStore.Outcome.ClientMismatch _ -> oauthError( HttpStatus.BAD_REQUEST, "invalid_grant", "client_id mismatch" );
            case DeviceCodeStore.Outcome.Withheld _ -> proofUsedBefore();
            case DeviceCodeStore.Outcome.Approved( var pending ) ->
            {
                final Optional<Client> client = client( idProvider, clientId );
                final PortalResponse refused = Optional.ofNullable( refusal( clientId, client, GrantTypes.DEVICE_CODE ) )
                    .or( () -> Optional.ofNullable( beyondClient( client.get(), pending.approvedScope(), pending.audience() ) ) )
                    .orElse( null );
                if ( refused != null )
                {
                    yield refused;
                }
                final Set<String> audience = tokenAudience( request, pending.audience() );
                if ( audience == null )
                {
                    yield beyondGrant( pending.audience() );
                }
                if ( !maySignIn( pending.subject() ) )
                {
                    yield userRefused();
                }
                final GrantWithRefreshToken grant = grantService.create( CreateGrantParams.create()
                                                                             .subject( pending.subject() )
                                                                             .clientId( pending.clientId() )
                                                                             .scope( pending.approvedScope() )
                                                                             .audience( pending.audience() )
                                                                             .restriction( pending.approvedRestriction() )
                                                                             .ttl( client.get().getGrantTtl() )
                                                                             .keyThumbprint( proof == null ? null : proof.keyThumbprint() )
                                                                             .build() );
                yield tokenResponse( grant, client.get(), audience );
            }
        };
    }

    private PortalResponse refreshTokenGrant( final PortalRequest request, final IdProviderKey idProvider,
                                              final DpopProofs.@Nullable Valid proof )
    {
        final String keyThumbprint = proof == null ? null : proof.keyThumbprint();
        final String refreshToken = param( request, "refresh_token" );
        if ( refreshToken == null || refreshToken.isBlank() )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_request", "Missing refresh_token" );
        }
        final String clientId = clientId( request );
        if ( clientId == null )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_request", "Missing client_id" );
        }
        final Optional<Client> client = client( idProvider, clientId );
        final PortalResponse refused = refusal( clientId, client, GrantTypes.REFRESH_TOKEN );
        if ( refused != null )
        {
            return refused;
        }
        final RedeemRefreshTokenParams params = RedeemRefreshTokenParams.create()
            .refreshToken( refreshToken.trim() )
            .idProvider( idProvider )
            .clientId( clientId )
            .keyThumbprint( keyThumbprint )
            .build();
        final Optional<Grant> found = grantService.lookup( params );
        if ( found.isPresent() )
        {
            final String boundTo = found.get().getKeyThumbprint();
            if ( boundTo != null && keyThumbprint == null )
            {
                return oauthError( HttpStatus.BAD_REQUEST, INVALID_DPOP_PROOF, "The refresh token is bound to a key: send a DPoP proof" );
            }
            if ( boundTo != null && !boundTo.equals( keyThumbprint ) )
            {
                return oauthError( HttpStatus.BAD_REQUEST, "invalid_grant", "The refresh token is bound to another key" );
            }
            if ( boundTo == null && keyThumbprint != null )
            {
                return oauthError( HttpStatus.BAD_REQUEST, "invalid_grant",
                                   "The refresh token is bound to no key: authorize again with a DPoP proof to get one that is" );
            }
            if ( proof != null && !proofs.take( proof ) )
            {
                return proofUsedBefore();
            }
            if ( !maySignIn( found.get().getSubject() ) )
            {
                return userRefused();
            }
            final PortalResponse refusedBefore = refusedAtRefresh( request, client.get(), found.get() );
            if ( refusedBefore != null )
            {
                return refusedBefore;
            }
        }
        else if ( proof != null && proofs.isTaken( proof ) )
        {
            return proofUsedBefore();
        }
        final Optional<GrantWithRefreshToken> redeemed = grantService.redeem( params );
        if ( redeemed.isEmpty() )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_grant", "Invalid or expired refresh_token" );
        }
        final Grant grant = redeemed.get().grant();
        final PortalResponse refusedAfter = refusedAtRefresh( request, client.get(), grant );
        if ( refusedAfter != null )
        {
            return refusedAfter;
        }
        return tokenResponse( redeemed.get(), client.get(), requireNonNull( tokenAudience( request, grant.getAudience() ) ) );
    }

    /**
     * {@code POST revoke}: ends the grant the refresh token belongs to, when the token is the client's
     * and still good. Any other token gets the same empty answer (RFC 7009). The token and the client
     * id are read from the form; a request naming them in its URL is refused.
     */
    private PortalResponse revocation( final PortalRequest request, final IdProviderKey idProvider )
    {
        if ( queryNames( request.getRawRequest().getQueryString() ).stream().anyMatch( REVOCATION_FIELDS::contains ) )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_request",
                               "token, token_type_hint and client_id are form fields, not query parameters" );
        }
        final String token = param( request, "token" );
        if ( token == null || token.isBlank() )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_request", "Missing token" );
        }
        final String clientId = clientId( request );
        if ( clientId == null )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_request", "Missing client_id" );
        }
        grantService.lookup( RedeemRefreshTokenParams.create().refreshToken( token.trim() ).idProvider( idProvider ).clientId( clientId ).build() )
            .ifPresent( grant -> grantService.revoke( grant.getSubject(), grant.getId() ) );
        return PortalResponse.create().status( HttpStatus.OK ).header( "Cache-Control", "no-store" ).header( "Pragma", "no-cache" ).build();
    }

    /**
     * Why a refresh is refused for the grant as it is: beyond the client's lists, which ends the
     * grant, or asking for a resource the grant does not hold. Checked before the refresh token is
     * redeemed, so a refusal leaves it as it was, and again on the grant as redeemed, since the
     * grant may have been changed in between.
     */
    private @Nullable PortalResponse refusedAtRefresh( final PortalRequest request, final Client client, final Grant grant )
    {
        final PortalResponse beyond = beyondClient( client, grant.getScope(), grant.getAudience() );
        if ( beyond != null )
        {
            grantService.revoke( grant.getSubject(), grant.getId() );
            return beyond;
        }
        return tokenAudience( request, grant.getAudience() ) == null ? beyondGrant( grant.getAudience() ) : null;
    }

    private boolean maySignIn( final PrincipalKey subject )
    {
        return securityService.authenticate( new VerifiedUserKeyAuthToken( subject ) ).isAuthenticated();
    }

    private static PortalResponse userRefused()
    {
        return oauthError( HttpStatus.BAD_REQUEST, "invalid_grant", "The user is not allowed to sign in" );
    }

    /**
     * The audiences a token is for (RFC 8707): those asked for with {@code resource}, each one the
     * grant holds or a URL under one it holds, or all the grant's when none is asked for. Null when
     * one is beyond the grant.
     */
    private static @Nullable Set<String> tokenAudience( final PortalRequest request, final Set<String> granted )
    {
        final Set<String> asked = audience( request );
        if ( asked.isEmpty() )
        {
            return granted;
        }
        return asked.stream().allMatch( resource -> granted.stream().anyMatch( held -> holds( held, resource ) ) ) ? asked : null;
    }

    private static boolean holds( final String held, final String resource )
    {
        return held.equals( resource ) || ( held.contains( "://" ) && resource.startsWith( held.endsWith( "/" ) ? held : held + "/" ) );
    }

    private static PortalResponse beyondGrant( final Set<String> granted )
    {
        return oauthError( HttpStatus.BAD_REQUEST, "invalid_target", "Resource beyond the grant's: " + granted );
    }

    /**
     * The token response: an access token for the audiences, ending with the grant at the latest,
     * and the refresh token when the client may use one.
     */
    private PortalResponse tokenResponse( final GrantWithRefreshToken grant, final Client client, final Set<String> audience )
    {
        final Grant g = grant.grant();
        final AccessToken accessToken = accessTokenService.issue( IssueAccessTokenParams.create()
                                                                      .subject( g.getSubject() )
                                                                      .audience( audience )
                                                                      .scope( g.getScope() )
                                                                      .clientId( g.getClientId() )
                                                                      .grantId( g.getId() )
                                                                      .notAfter( g.getExpiresAt() )
                                                                      .keyThumbprint( g.getKeyThumbprint() )
                                                                      .build() );
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put( "access_token", accessToken.value() );
        body.put( "token_type", g.getKeyThumbprint() == null ? "Bearer" : DpopProofs.HEADER );
        body.put( "expires_in", accessToken.claims().getExpiresAt().getEpochSecond() - accessToken.claims().getIssuedAt().getEpochSecond() );
        if ( client.getGrantTypes().contains( GrantTypes.REFRESH_TOKEN ) )
        {
            body.put( "refresh_token", grant.refreshToken() );
        }
        if ( !g.getScope().isEmpty() )
        {
            body.put( "scope", String.join( " ", g.getScope() ) );
        }
        return json( HttpStatus.OK, body );
    }

    /**
     * Why the client may not use the grant type now, as an OAuth error, or null if it may. A client
     * XP does not know is refused: every client is registered with the id provider or registers
     * itself. An id the registration endpoint issued names no client once its registration has run
     * out, and is refused as such.
     */
    private @Nullable PortalResponse refusal( final String clientId, final Optional<Client> client, final String grantType )
    {
        if ( client.isEmpty() )
        {
            return unknownClient( clientId );
        }
        return refusal( client.get(), grantType );
    }

    /**
     * The refusal of a client XP does not know: an id that is neither registered with the id
     * provider, nor a live self-registration, nor the default Enonic CLI client.
     */
    private PortalResponse unknownClient( final String clientId )
    {
        if ( accessTokenService.isSelfRegisteredClientId( clientId ) )
        {
            return registrationRunOut();
        }
        return oauthError( HttpStatus.BAD_REQUEST, "invalid_client",
                           "Unknown client: register it with the id provider, or let it register itself" );
    }

    private static PortalResponse registrationRunOut()
    {
        return oauthError( HttpStatus.BAD_REQUEST, "invalid_client", "The client's registration has run out; register again" );
    }

    /**
     * Why a registered client may not use the grant type now, as an OAuth error, or null if it may.
     */
    private static @Nullable PortalResponse refusal( final Client client, final String grantType )
    {
        if ( !client.isEnabled() )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "unauthorized_client", "The client is disabled" );
        }
        if ( !client.getGrantTypes().contains( grantType ) )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "unauthorized_client", "The client may not use " + grantType );
        }
        return null;
    }

    /**
     * Why a registered client may not hold a grant for these scopes and audiences now, as an OAuth
     * error, or null if it may. A list on the client bounds its grants, those made before the list
     * was set included; a grant for everything is beyond any list.
     */
    private static @Nullable PortalResponse beyondClient( final Client client, final Set<String> scope, final Set<String> audience )
    {
        if ( exceeds( scope, client.getScope() ) )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_grant", "The grant's scope is beyond the client's: " + client.getScope() );
        }
        if ( exceeds( audience, client.getResource() ) )
        {
            return oauthError( HttpStatus.BAD_REQUEST, "invalid_grant",
                               "The grant's audience is beyond the client's resources: " + client.getResource() );
        }
        return null;
    }

    private static String trimmed( final @Nullable String value )
    {
        return value == null ? "" : value.trim();
    }

    private static boolean exceeds( final Set<String> granted, final Set<String> allowed )
    {
        return !allowed.isEmpty() && ( granted.isEmpty() || !allowed.containsAll( granted ) );
    }

    /**
     * What the client asked for, held to its list: the list itself when it asked for nothing, or
     * null when it asked beyond it. An empty list holds it to nothing.
     */
    private static @Nullable Set<String> withinClient( final Set<String> requested, final Set<String> allowed )
    {
        if ( allowed.isEmpty() )
        {
            return requested;
        }
        if ( requested.isEmpty() )
        {
            return new LinkedHashSet<>( allowed );
        }
        return allowed.containsAll( requested ) ? requested : null;
    }

    /**
     * The signed-in user, if a user of this id provider. An id provider's device endpoints issue
     * tokens for its own users only.
     */
    private static Optional<User> signedInUserOf( final IdProviderKey idProvider )
    {
        final AuthenticationInfo authInfo = ContextAccessor.current().getAuthInfo();
        if ( !authInfo.isAuthenticated() )
        {
            return Optional.empty();
        }
        final User user = authInfo.getUser();
        return idProvider.equals( user.getKey().getIdProviderKey() ) ? Optional.of( user ) : Optional.empty();
    }

    /**
     * Approval needs a user at a browser. A request authenticated by an access token is a client's,
     * and a client must not turn a token into a grant, nor a restricted token into a broader one.
     */
    private static void requireInteractiveSignIn( final PortalRequest request )
    {
        if ( ContextAccessor.current().getAuthInfo().getAccessToken() != null )
        {
            throw WebException.forbidden( "Device sign-in must be approved from a signed-in browser, not with an access token" );
        }
    }

    private PortalResponse notSignedIn( final PortalRequest request, final IdProviderKey idProvider,
                                        final VirtualHostIdProvider settings )
    {
        final AuthenticationInfo authInfo = ContextAccessor.current().getAuthInfo();
        if ( authInfo.isAuthenticated() )
        {
            return render( request, idProvider, new OAuthConsentContext.WrongAccount( idProvider, authInfo.getUser() ) );
        }
        if ( settings.serves( IdProviderFlow.LOGIN ) )
        {
            final PortalResponse loginPage = loginPage( request, idProvider );
            if ( loginPage != null )
            {
                return loginPage;
            }
        }
        return PortalResponse.create().status( HttpStatus.UNAUTHORIZED ).build();
    }

    private @Nullable PortalResponse loginPage( final PortalRequest request, final IdProviderKey idProvider )
    {
        try
        {
            final PortalResponse page = idProviderControllerService.execute( IdProviderControllerExecutionParams.create()
                                                                                 .idProviderKey( idProvider )
                                                                                 .functionName( LOGIN_FUNCTION )
                                                                                 .portalRequest( request )
                                                                                 .build() );
            if ( page != null && request.getRawRequest() != null )
            {
                request.getRawRequest().setAttribute( "error.handled", Boolean.TRUE );
            }
            return page;
        }
        catch ( IOException e )
        {
            throw new UncheckedIOException( e );
        }
    }

    /**
     * A per-session token the approval form must echo, so another site cannot submit an approval
     * for a user code it knows.
     */
    /**
     * The consent form's token for the signed-in user: the session's secret, which a sign-in as
     * another user on the same browser keeps, hashed with the user, so a form rendered for one
     * user is no good to another.
     */
    private static String csrfToken( final PrincipalKey user )
    {
        final Session session = ContextAccessor.current().getLocalScope().getSession();
        if ( session == null )
        {
            throw WebException.forbidden( "Device sign-in requires a session" );
        }
        String secret = (String) session.getAttribute( CSRF_SESSION_ATTRIBUTE );
        if ( secret == null )
        {
            final byte[] bytes = new byte[24];
            RANDOM.nextBytes( bytes );
            secret = Base64.getUrlEncoder().withoutPadding().encodeToString( bytes );
            session.setAttribute( CSRF_SESSION_ATTRIBUTE, secret );
        }
        final MessageDigest digest = MessageDigests.sha256();
        digest.update( secret.getBytes( StandardCharsets.UTF_8 ) );
        digest.update( (byte) 0 );
        digest.update( user.toString().getBytes( StandardCharsets.UTF_8 ) );
        return Base64.getUrlEncoder().withoutPadding().encodeToString( digest.digest() );
    }

    static Set<String> queryNames( final String query )
    {
        if ( query == null || query.isEmpty() )
        {
            return Set.of();
        }
        final Set<String> names = new HashSet<>();
        for ( String pair : query.split( "&" ) )
        {
            final int eq = pair.indexOf( '=' );
            names.add( URLDecoder.decode( eq < 0 ? pair : pair.substring( 0, eq ), StandardCharsets.UTF_8 ) );
        }
        return names;
    }

    private static String param( final PortalRequest request, final String name )
    {
        final Collection<String> values = request.getParams().get( name );
        return values.isEmpty() ? null : values.iterator().next();
    }

    /**
     * The client id the request carries, trimmed, or null if missing or blank.
     */
    private static String clientId( final PortalRequest request )
    {
        final String clientId = param( request, "client_id" );
        return clientId == null || clientId.isBlank() ? null : clientId.trim();
    }

    private static Set<String> scopes( final String scope )
    {
        final Set<String> scopes = new LinkedHashSet<>();
        if ( scope != null )
        {
            for ( String s : scope.split( " " ) )
            {
                if ( !s.isEmpty() )
                {
                    scopes.add( s );
                }
            }
        }
        return scopes;
    }

    /**
     * The client's record: carried by a self-registered id, or registered with the id provider, or else
     * the default Enonic CLI client; empty for a client XP does not know, which is refused.
     */
    private Optional<Client> client( final IdProviderKey idProvider, final String clientId )
    {
        if ( accessTokenService.isSelfRegisteredClientId( clientId ) )
        {
            return accessTokenService.getRegisteredClient( idProvider, clientId );
        }
        return securityService.getClient( idProvider, clientId ).or( () -> defaultClient( idProvider, clientId ) );
    }

    private Optional<Client> defaultClient( final IdProviderKey idProvider, final String clientId )
    {
        if ( !defaultCliClient || !ENONIC_CLI.equals( clientId ) )
        {
            return Optional.empty();
        }
        return Optional.of( Client.create()
                                .idProvider( idProvider )
                                .id( ENONIC_CLI )
                                .displayName( "Enonic CLI" )
                                .uri( "https://developer.enonic.com/docs/enonic-cli" )
                                .grantTypes( List.of( GrantTypes.DEVICE_CODE, GrantTypes.AUTHORIZATION_CODE, GrantTypes.REFRESH_TOKEN ) )
                                .build() );
    }

    /**
     * The scopes a token for these audiences may be asked for: those of the APIs served by the
     * mappings that would accept the token, which are the mappings the id provider's
     * {@code autologin} flow is on and that take one of the audiences: the scopes those APIs accept
     * and the scopes that include them. Scopes of APIs the token cannot reach are not offered.
     */
    private Scopes scopesFor( final PortalRequest request, final IdProviderKey idProvider, final Set<String> audience )
    {
        final String self = accessTokenService.getIssuer();
        final List<VirtualHost> accepting = mappings( request ).filter( mapping -> {
            final VirtualHostIdProvider settings = mapping.getIdProviders().get( idProvider );
            return settings != null && settings.serves( IdProviderFlow.AUTOLOGIN );
        } ).filter( mapping -> audience.stream().anyMatch( resource -> accepts( mapping, resource, self ) ) ).toList();
        final boolean managementByDefault = IdProviderKey.system().equals( idProvider ) && configuredMappings().stream()
            .noneMatch( mapping -> DispatchConstants.MANAGEMENT_CONNECTOR.equals( mapping.getConnector() ) ) &&
            audience.stream().anyMatch( resource -> self.equals( resource ) || reachesDefaultManagement( request, resource ) );
        return scopeService.getScopes( accepting, managementByDefault );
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
    private boolean reachesDefaultManagement( final PortalRequest request, final String resource )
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
        if ( port( scheme, uri.getPort() ) != port( request.getScheme(), request.getPort() ) )
        {
            return true;
        }
        return mappings( request ).filter( mapping -> mapping.matchesHost( host ) ).noneMatch( mapping -> {
            final String identifier = mapping.identifier( scheme, host, uri.getPort() );
            return resource.equals( identifier ) || resource.startsWith( identifier + "/" );
        } );
    }

    private static int port( final String scheme, final int port )
    {
        return port > 0 ? port : "https".equals( scheme ) ? 443 : 80;
    }

    /**
     * The request's mapping and the configured ones.
     */
    private Stream<VirtualHost> mappings( final PortalRequest request )
    {
        return Stream.concat( Stream.ofNullable( request.getVirtualHost() ), configuredMappings().stream() ).distinct();
    }

    /**
     * The mappings of the configuration, none of which is in use while virtual hosts are off.
     */
    private List<VirtualHost> configuredMappings()
    {
        return virtualHostService.isEnabled() ? virtualHostService.getVirtualHosts() : List.of();
    }

    /**
     * Whether XP serves the resource (RFC 8707): its issuer name, for XP as a whole; an audience a
     * vhost mapping is configured with; or a URL under a web or management mapping, at or below the
     * URL its source path is served at for a host it matches.
     */
    private boolean isServed( final PortalRequest request, final String resource )
    {
        if ( accessTokenService.getIssuer().equals( resource ) )
        {
            return true;
        }
        final List<VirtualHost> mappings =
            Stream.concat( Stream.ofNullable( request.getVirtualHost() ), virtualHostService.getVirtualHosts().stream() ).toList();
        if ( mappings.stream().anyMatch( mapping -> mapping.getAudience().contains( resource ) ) )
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
        if ( host == null || !( "https".equals( scheme ) || "http".equals( scheme ) ) )
        {
            return false;
        }
        return mappings.stream()
            .filter( mapping -> SERVED_CONNECTORS.contains( mapping.getConnector() ) )
            .filter( mapping -> mapping.matchesHost( host ) )
            .anyMatch( mapping -> {
                final String identifier = mapping.identifier( scheme, host, uri.getPort() );
                return resource.equals( identifier ) || resource.startsWith( identifier + "/" );
            } );
    }

    /**
     * The {@code resource} parameters (RFC 8707), possibly repeated: the audiences the client wants.
     * None means a token for XP itself.
     */
    private static Set<String> audience( final PortalRequest request )
    {
        final Set<String> audience = new LinkedHashSet<>();
        for ( String value : request.getParams().get( "resource" ) )
        {
            if ( value != null && !value.isBlank() )
            {
                audience.add( value.trim() );
            }
        }
        return audience;
    }

    private static PortalResponse oauthError( final HttpStatus status, final String error, final String description )
    {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put( "error", error );
        if ( description != null )
        {
            body.put( "error_description", description );
        }
        return json( status, body );
    }

    private static PortalResponse json( final HttpStatus status, final Map<String, Object> body )
    {
        try
        {
            return PortalResponse.create()
                .status( status )
                .contentType( MediaType.JSON_UTF_8 )
                .body( MAPPER.writeValueAsString( body ) )
                .header( "Cache-Control", "no-store" )
                .header( "Pragma", "no-cache" )
                .build();
        }
        catch ( JsonProcessingException e )
        {
            throw new IllegalStateException( e );
        }
    }
}
