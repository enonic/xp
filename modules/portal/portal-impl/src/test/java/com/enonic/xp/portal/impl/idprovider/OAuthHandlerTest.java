package com.enonic.xp.portal.impl.idprovider;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.net.MediaType;

import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.core.internal.security.MessageDigests;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.portal.PortalRequest;
import com.enonic.xp.portal.impl.api.ScopeRegistry;
import com.enonic.xp.portal.PortalResponse;
import com.enonic.xp.portal.idprovider.IdProviderControllerExecutionParams;
import com.enonic.xp.portal.idprovider.IdProviderControllerService;
import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.SecurityService;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.security.RoleRestriction;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AccessTokenInfo;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.security.auth.AuthenticationToken;
import com.enonic.xp.security.auth.VerifiedUserKeyAuthToken;
import com.enonic.xp.security.token.AccessToken;
import com.enonic.xp.security.token.AccessTokenClaims;
import com.enonic.xp.security.token.AccessTokenService;
import com.enonic.xp.security.token.Client;
import com.enonic.xp.security.token.CreateGrantParams;
import com.enonic.xp.security.token.Grant;
import com.enonic.xp.security.token.GrantService;
import com.enonic.xp.security.token.GrantTypes;
import com.enonic.xp.security.token.GrantWithRefreshToken;
import com.enonic.xp.security.token.GrantedScope;
import com.enonic.xp.security.token.Grants;
import com.enonic.xp.security.token.IssueAccessTokenParams;
import com.enonic.xp.security.token.RegisterClientParams;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.i18n.LocaleService;
import com.enonic.xp.i18n.MessageBundle;
import com.enonic.xp.security.token.Scope;
import com.enonic.xp.security.token.Scopes;
import com.enonic.xp.security.token.XpScopes;
import com.enonic.xp.session.SessionMock;
import com.enonic.xp.web.HttpMethod;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostHelper;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;
import com.enonic.xp.web.vhost.VirtualHostService;
import com.enonic.xp.web.vhost.impl.mapping.VirtualHostIdProvidersMapping;
import com.enonic.xp.web.vhost.impl.mapping.VirtualHostMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The id provider's {@code oauthConsent} function is stubbed to echo the action it was asked
 * to render and to keep the context it received, so the tests assert on the data handed to the
 * page rather than on markup, which is the id provider's.
 */
class OAuthHandlerTest
{
    private static final IdProviderKey IDP = IdProviderKey.system();

    private static final PrincipalKey ALICE = PrincipalKey.ofUser( IDP, "alice" );

    private static final IdProviderKey OTHER = IdProviderKey.from( "other" );

    private static final PrincipalKey BOB = PrincipalKey.ofUser( OTHER, "bob" );

    private static final VirtualHostIdProvider ASSETS_ONLY = VirtualHostIdProvider.create().flows( Set.of( "consent" ) ).build();

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String TOKEN_URL = "https://admin.example.com/_/idprovider/system/token";

    private final GrantService grantService = mock( GrantService.class );

    private static final Set<String> KNOWN_CLIENTS = Set.of( "cli", "my-cli", "other", "x" );

    private final AccessTokenService accessTokenService = mock( AccessTokenService.class );

    private final SecurityService securityService = mock( SecurityService.class );

    private final ScopeRegistry scopeService = mock( ScopeRegistry.class );

    private final LocaleService localeService = mock( LocaleService.class );

    private final VirtualHostService virtualHostService = mock( VirtualHostService.class );

    /** No flow restriction. */
    private static final VirtualHostIdProvider UNRESTRICTED = VirtualHostIdProvider.create().allFlows().build();

    private final IdProviderControllerService idProviderControllerService = mock( IdProviderControllerService.class );

    private Instant now = Instant.parse( "2026-10-14T12:00:00Z" );

    private Map<String, Object> lastContext;

    private Map<String, Object> lastContextOfConfirm;

    private OAuthHandler handler;

    @BeforeEach
    void setUp()
        throws Exception
    {
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of() );
        when( virtualHostService.isEnabled() ).thenReturn( true );
        when( idProviderControllerService.hasFunction( any(), eq( OAuthHandler.CONSENT_FUNCTION ) ) ).thenReturn( true );
        when( idProviderControllerService.execute( any() ) ).thenAnswer( i -> {
            final IdProviderControllerExecutionParams params = i.getArgument( 0 );
            if ( OAuthHandler.LOGIN_FUNCTION.equals( params.getFunctionName() ) )
            {
                return PortalResponse.create().status( HttpStatus.UNAUTHORIZED ).contentType( MediaType.HTML_UTF_8 ).body( "login" ).build();
            }
            @SuppressWarnings("unchecked") final Map<String, Object> context =
                (Map<String, Object>) params.getPortalRequest().getRawRequest().getAttribute( OAuthHandler.CONTEXT_ATTRIBUTE );
            lastContext = context;
            return PortalResponse.create()
                .status( HttpStatus.OK )
                .contentType( MediaType.HTML_UTF_8 )
                .body( "page:" + context.get( "action" ) )
                .build();
        } );
        declared( Scopes.empty() );
        when( grantService.list( any() ) ).thenReturn( Grants.empty() );
        when( securityService.getClient( any(), any() ) ).thenAnswer( i -> {
            final IdProviderKey idProvider = i.getArgument( 0 );
            final String id = i.getArgument( 1 );
            return KNOWN_CLIENTS.contains( id ) ? Optional.of( Client.create()
                                                                   .idProvider( idProvider )
                                                                   .id( id )
                                                                   .grantTypes( List.of( GrantTypes.DEVICE_CODE, GrantTypes.AUTHORIZATION_CODE,
                                                                                         GrantTypes.REFRESH_TOKEN ) )
                                                                   .build() ) : Optional.empty();
        } );
        when( securityService.authenticate( any() ) ).thenReturn( AuthenticationInfo.create()
                                                                      .user( User.create().key( ALICE ).login( "alice" ).build() )
                                                                      .principals( RoleKeys.AUTHENTICATED )
                                                                      .build() );
        handler = new OAuthHandler( grantService, accessTokenService, securityService, scopeService, localeService, virtualHostService, idProviderControllerService,
                                          new InMemorySharedMapService(), new Clock()
        {
            @Override
            public ZoneOffset getZone()
            {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone( final java.time.ZoneId zone )
            {
                return this;
            }

            @Override
            public Instant instant()
            {
                return now;
            }
        } );

        when( grantService.create( any() ) ).thenAnswer( i -> {
            final CreateGrantParams params = i.getArgument( 0 );
            final Grant grant = Grant.create()
                .id( "grant-1" )
                .subject( params.getSubject() )
                .clientId( params.getClientId() )
                .grantedScopes( params.getScope().stream().map( GrantedScope::of ).toList() )
                .audience( params.getAudience() )
                .restriction( params.getRestriction() )
                .createdAt( now )
                .rotatedAt( now )
                .expiresAt( now.plus( params.getTtl() != null ? params.getTtl() : Duration.ofDays( 90 ) ) )
                .keyThumbprint( params.getKeyThumbprint() )
                .build();
            return new GrantWithRefreshToken( grant, "refresh-1" );
        } );
        when( accessTokenService.getIssuer() ).thenReturn( "xp" );
        when( accessTokenService.issue( any() ) ).thenAnswer( i -> {
            final IssueAccessTokenParams params = i.getArgument( 0 );
            final AccessTokenClaims claims = AccessTokenClaims.create()
                .issuer( "xp" )
                .subject( params.getSubject() )
                .audience( params.getAudience() )
                .scope( params.getScope() )
                .clientId( params.getClientId() )
                .grantId( params.getGrantId() )
                .issuedAt( now )
                .expiresAt( params.getNotAfter() != null && params.getNotAfter().isBefore( now.plus( Duration.ofHours( 1 ) ) )
                                ? params.getNotAfter()
                                : now.plus( Duration.ofHours( 1 ) ) )
                .tokenId( "jti-1" )
                .keyThumbprint( params.getKeyThumbprint() )
                .build();
            return new AccessToken( "access-1", claims );
        } );
    }

    private static PortalRequest request( final HttpMethod method, final String endpoint, final Map<String, String> params )
    {
        return request( IDP, method, endpoint, params );
    }

    private static PortalRequest request( final IdProviderKey idProvider, final HttpMethod method, final String endpoint,
                                          final Map<String, String> params )
    {
        final PortalRequest request = new PortalRequest();
        request.setMethod( method );
        request.setScheme( "https" );
        request.setHost( "admin.example.com" );
        request.setRawPath( "/_/idprovider/" + idProvider + "/" + endpoint );
        request.setUrl( "https://admin.example.com/_/idprovider/" + idProvider + "/" + endpoint + ( method == HttpMethod.GET ? "?x=1" : "" ) );
        request.setVirtualHost( mapping( "admin.example.com", "/", Set.of() ) );
        params.forEach( ( k, v ) -> request.getParams().put( k, v ) );

        final Map<String, Object> attributes = new HashMap<>();
        final HttpServletRequest raw = mock( HttpServletRequest.class );
        doAnswer( i -> attributes.put( i.getArgument( 0 ), i.getArgument( 1 ) ) ).when( raw ).setAttribute( any(), any() );
        when( raw.getAttribute( any() ) ).thenAnswer( i -> attributes.get( i.<String>getArgument( 0 ) ) );
        request.setRawRequest( raw );
        return request;
    }

    /**
     * The request as sent with these DPoP proofs to the URL it names.
     */
    private static PortalRequest withProofs( final PortalRequest request, final String... proofs )
    {
        final HttpServletRequest raw = request.getRawRequest();
        when( raw.getHeaders( "DPoP" ) ).thenAnswer( i -> Collections.enumeration( List.of( proofs ) ) );
        VirtualHostHelper.setRequestedPath( raw, request.getRawPath() );
        return request;
    }

    private String tokenProof( final DpopTestKey key )
    {
        return key.proof( "POST", TOKEN_URL, now.getEpochSecond() );
    }

    private static JsonNode body( final PortalResponse response )
        throws Exception
    {
        return JSON.readTree( (String) response.getBody() );
    }

    @SuppressWarnings("unchecked")
    private static List<String> scopeIds( final Map<String, Object> context )
    {
        return ( (List<Map<String, Object>>) context.get( "scope" ) ).stream().map( s -> (String) s.get( "id" ) ).toList();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> user( final Map<String, Object> context )
    {
        return (Map<String, Object>) context.get( "user" );
    }

    private <T> T asAlice( final Callable<T> call )
    {
        return asUser( ALICE, call );
    }

    private static <T> T asUser( final PrincipalKey key, final Callable<T> call )
    {
        return asUser( key, RoleRestriction.none(), call );
    }

    private static <T> T asUser( final PrincipalKey key, final RoleRestriction restriction, final Callable<T> call )
    {
        return asUser( key, restriction, new SessionMock(), call );
    }

    /**
     * @param session the browser's session, which a sign-in as another user keeps
     */
    private static <T> T asUser( final PrincipalKey key, final RoleRestriction restriction, final SessionMock session, final Callable<T> call )
    {
        final User user = User.create().key( key ).login( key.getId() ).displayName( "Alice" ).build();
        final AuthenticationInfo authInfo = AuthenticationInfo.create()
            .user( user )
            .principals( restriction.apply( PrincipalKeys.from( RoleKeys.ADMIN_LOGIN, PrincipalKey.ofRole( "cms.cm.app" ) ) ) )
            .restriction( restriction )
            .build();
        return ContextBuilder.create().authInfo( authInfo ).build().callWith( () -> {
            ContextAccessor.current().getLocalScope().setSession( session );
            return call.call();
        } );
    }

    private static VirtualHostIdProvider withFlows( final String... flows )
    {
        return VirtualHostIdProvider.create().flows( Set.of( flows ) ).build();
    }

    private void declared( final Scopes scopes )
    {
        when( scopeService.getScopes() ).thenReturn( scopes );
        when( scopeService.getScopes( any(), org.mockito.ArgumentMatchers.anyBoolean() ) ).thenReturn( scopes );
    }

    /**
     * Declares these scopes and returns settings without flow restriction.
     */
    private VirtualHostIdProvider withScopes( final Map<String, PrincipalKeys> scopes )
    {
        final List<Scope> known = new ArrayList<>();
        scopes.keySet().forEach( id -> known.add( Scope.create().id( id ).build() ) );
        declared( Scopes.from( known ) );
        return UNRESTRICTED;
    }

    private String approve( final String userCode, final String... keptScopes )
    {
        return approve( UNRESTRICTED, userCode, keptScopes );
    }

    private String approve( final VirtualHostIdProvider settings, final String userCode, final String... keptScopes )
    {
        return asAlice( () -> {
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", userCode ) ), IDP, "device", settings );
            lastContextOfConfirm = lastContext;
            final PortalRequest approval = request( HttpMethod.POST, "device",
                                                    Map.of( "user_code", userCode, "approve", "true", "_csrf",
                                                            (String) lastContext.get( "csrf" ) ) );
            for ( String scope : keptScopes )
            {
                approval.getParams().put( "scope", scope );
            }
            return (String) handler.handle( approval, IDP, "device", settings ).getBody();
        } );
    }

    @Test
    void full_device_flow()
        throws Exception
    {
        final PortalResponse codes =
            handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "my-cli" ) ), IDP, "device/code", UNRESTRICTED );
        assertThat( codes.getStatus() ).isEqualTo( HttpStatus.OK );
        assertThat( codes.getHeaders() ).containsEntry( "Cache-Control", "no-store" );
        final JsonNode issued = body( codes );
        final String deviceCode = issued.get( "device_code" ).asText();
        final String userCode = issued.get( "user_code" ).asText();
        assertThat( userCode ).matches( "[A-Z]{4}-[A-Z]{4}" );
        assertThat( issued.get( "verification_uri" ).asText() ).isEqualTo( "https://admin.example.com/_/idprovider/system/device" );
        assertThat( issued.get( "verification_uri_complete" ).asText() ).isEqualTo(
            "https://admin.example.com/_/idprovider/system/device?user_code=" + userCode );
        assertThat( issued.get( "expires_in" ).asInt() ).isEqualTo( 600 );
        assertThat( issued.get( "interval" ).asInt() ).isEqualTo( 5 );

        final PortalRequest poll = request( HttpMethod.POST, "token",
                                            Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", deviceCode,
                                                    "client_id", "my-cli" ) );
        final PortalResponse pending = handler.handle( poll, IDP, "token", UNRESTRICTED );
        assertThat( pending.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( pending ).get( "error" ).asText() ).isEqualTo( "authorization_pending" );
        assertThat( body( handler.handle( poll, IDP, "token", UNRESTRICTED ) ).get( "error" ).asText() ).isEqualTo( "slow_down" );

        final PortalRequest page = request( HttpMethod.GET, "device", Map.of( "user_code", userCode ) );
        final PortalResponse login = handler.handle( page, IDP, "device", UNRESTRICTED );
        assertThat( login.getStatus() ).isEqualTo( HttpStatus.UNAUTHORIZED );
        assertThat( login.getBody() ).isEqualTo( "login" );

        final String[] csrf = new String[1];
        asAlice( () -> {
            final PortalResponse form = handler.handle( page, IDP, "device", UNRESTRICTED );
            assertThat( form.getBody() ).isEqualTo( "page:confirm" );
            assertThat( lastContext ).containsEntry( "idProvider", "system" ).containsEntry( "userCode", userCode )
                .containsEntry( "clientId", "my-cli" ).containsEntry( "audience", List.of( "https://admin.example.com" ) )
                .as( "device login sends the browser nowhere" ).doesNotContainKey( "redirectOrigin" );
            assertThat( scopeIds( lastContext ) ).isEmpty();
            assertThat( lastContext ).as( "the page can say the token gets the user's full rights" ).containsEntry( "unrestricted", true );
            assertThat( user( lastContext ) ).containsEntry( "key", ALICE.toString() ).containsEntry( "displayName", "Alice" );
            csrf[0] = (String) lastContext.get( "csrf" );
            assertThat( csrf[0] ).isNotBlank();

            assertThatThrownBy( () -> handler.handle(
                request( HttpMethod.POST, "device", Map.of( "user_code", userCode, "approve", "true" ) ), IDP, "device", UNRESTRICTED ) )
                .isInstanceOf( WebException.class );

            final PortalRequest approval =
                request( HttpMethod.POST, "device", Map.of( "user_code", userCode, "approve", "true", "_csrf", csrf[0] ) );
            approval.getParams().put( "scope", "admin" );
            final PortalResponse done = handler.handle( approval, IDP, "device", UNRESTRICTED );
            assertThat( done.getBody() ).isEqualTo( "page:done" );
            assertThat( lastContext ).containsEntry( "approved", true );
            return null;
        } );

        now = now.plusSeconds( 10 );
        final PortalResponse tokens = handler.handle( poll, IDP, "token", UNRESTRICTED );
        assertThat( tokens.getStatus() ).isEqualTo( HttpStatus.OK );
        final JsonNode tokenBody = body( tokens );
        assertThat( tokenBody.get( "access_token" ).asText() ).isEqualTo( "access-1" );
        assertThat( tokenBody.get( "token_type" ).asText() ).isEqualTo( "Bearer" );
        assertThat( tokenBody.get( "expires_in" ).asLong() ).isEqualTo( 3600 );
        assertThat( tokenBody.get( "refresh_token" ).asText() ).isEqualTo( "refresh-1" );
        assertThat( tokenBody.has( "scope" ) ).as( "nothing was asked for, nothing is granted" ).isFalse();

        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getSubject() ).isEqualTo( ALICE );
        assertThat( grant.getValue().getClientId() ).isEqualTo( "my-cli" );
        assertThat( grant.getValue().getScope() ).isEmpty();
        assertThat( grant.getValue().getRestriction() ).as( "no scopes: unrestricted" ).isEqualTo( RoleRestriction.none() );
        assertThat( grant.getValue().getAudience() ).as( "no resource asked for: the token is for the mapping the request came to" )
            .containsExactly( "https://admin.example.com" );

        final ArgumentCaptor<IssueAccessTokenParams> token = ArgumentCaptor.forClass( IssueAccessTokenParams.class );
        verify( accessTokenService ).issue( token.capture() );
        assertThat( token.getValue().getGrantId() ).isEqualTo( "grant-1" );
        assertThat( token.getValue().getSubject() ).isEqualTo( ALICE );

        assertThat( body( handler.handle( poll, IDP, "token", UNRESTRICTED ) ).get( "error" ).asText() ).isEqualTo( "expired_token" );
    }

    @Test
    void a_request_authenticated_by_an_access_token_cannot_approve()
        throws Exception
    {
        final JsonNode issued = body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP,
                                                      "device/code", UNRESTRICTED ) );
        final String userCode = issued.get( "user_code" ).asText();
        final User alice = User.create().key( ALICE ).login( "alice" ).displayName( "Alice" ).build();
        final AuthenticationInfo viaBearer = AuthenticationInfo.create()
            .user( alice )
            .principals( RoleKeys.ADMIN_LOGIN )
            .accessToken( AccessTokenInfo.create().issuer( "xp" ).build() )
            .build();
        ContextBuilder.create().authInfo( viaBearer ).build().callWith( () -> {
            ContextAccessor.current().getLocalScope().setSession( new SessionMock() );
            for ( HttpMethod method : new HttpMethod[]{HttpMethod.GET, HttpMethod.POST} )
            {
                final PortalRequest viaToken = request( method, "device", Map.of( "user_code", userCode, "approve", "true" ) );
                assertThatThrownBy( () -> handler.handle( viaToken, IDP, "device", UNRESTRICTED ) ).as( method.toString() )
                    .isInstanceOf( WebException.class )
                    .hasMessageContaining( "access token" );
            }
            return null;
        } );
        verify( grantService, never() ).create( any() );
        assertThat( body( handler.handle( request( HttpMethod.POST, "token", Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                                     issued.get( "device_code" ).asText(), "client_id",
                                                                                     "cli" ) ), IDP, "token", UNRESTRICTED ) ).get( "error" )
                        .asText() ).as( "still pending" ).isEqualTo( "authorization_pending" );
    }

    @Test
    void deny()
        throws Exception
    {
        final JsonNode issued = body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP,
                                                      "device/code", UNRESTRICTED ) );
        asAlice( () -> {
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", issued.get( "user_code" ).asText() ) ), IDP, "device",
                            UNRESTRICTED );
            final PortalResponse done = handler.handle( request( HttpMethod.POST, "device",
                                                                 Map.of( "user_code", issued.get( "user_code" ).asText(), "approve",
                                                                         "false", "_csrf", (String) lastContext.get( "csrf" ) ) ), IDP,
                                                        "device", UNRESTRICTED );
            assertThat( done.getBody() ).isEqualTo( "page:done" );
            assertThat( lastContext ).containsEntry( "approved", false );
            return null;
        } );
        final PortalResponse polled = handler.handle( request( HttpMethod.POST, "token",
                                                               Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                       issued.get( "device_code" ).asText(), "client_id", "cli" ) ), IDP,
                                                      "token", UNRESTRICTED );
        assertThat( body( polled ).get( "error" ).asText() ).isEqualTo( "access_denied" );
        verify( grantService, never() ).create( any() );
    }

    @Test
    void the_choice_is_the_forms_not_the_links()
        throws Exception
    {
        final VirtualHostIdProvider settings = withScopes( Map.of( "content:read", PrincipalKeys.from( "role:cms.cm.app" ) ) );
        final JsonNode issued = body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli", "scope", "content:read" ) ), IDP,
                                                      "device/code", settings ) );
        final String userCode = issued.get( "user_code" ).asText();
        asAlice( () -> {
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", userCode ) ), IDP, "device", settings );
            final String csrf = (String) lastContext.get( "csrf" );
            for ( String query : new String[]{"approve=true", "user_code=" + userCode + "&scope=content:read", "scope"} )
            {
                // The merged parameter map puts the query first, so the form's own values would lose.
                final PortalRequest viaLink = request( HttpMethod.POST, "device", Map.of( "user_code", userCode, "approve", "false", "_csrf", csrf ) );
                when( viaLink.getRawRequest().getQueryString() ).thenReturn( query );
                assertThatThrownBy( () -> handler.handle( viaLink, IDP, "device", settings ) ).as( query )
                    .isInstanceOf( WebException.class )
                    .hasMessageContaining( "form fields" );
            }
            final PortalRequest fromLink = request( HttpMethod.POST, "device", Map.of( "user_code", userCode, "approve", "false", "_csrf", csrf ) );
            when( fromLink.getRawRequest().getQueryString() ).thenReturn( "user_code=" + userCode );
            assertThat( handler.handle( fromLink, IDP, "device", settings ).getBody() ).as( "the code in the link is fine" ).isEqualTo( "page:done" );
            assertThat( lastContext ).containsEntry( "approved", false );
            return null;
        } );
        verify( grantService, never() ).create( any() );
    }

    @Test
    void verification_page_without_or_with_bad_code()
    {
        asAlice( () -> {
            handler.handle( request( HttpMethod.GET, "device", Map.of() ), IDP, "device", UNRESTRICTED );
            assertThat( lastContext ).containsEntry( "action", "enter" ).doesNotContainKey( "error" );
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", "ZZZZ-ZZZZ" ) ), IDP, "device", UNRESTRICTED );
            assertThat( lastContext ).containsEntry( "action", "enter" );
            assertThat( lastContext ).as( "an error code, worded by the page" ).containsEntry( "error", "invalid_code" );
            return null;
        } );
    }

    @Test
    void user_of_another_id_provider_cannot_approve()
    {
        asUser( PrincipalKey.ofUser( IdProviderKey.from( "other" ), "bob" ), () -> {
            final PortalResponse response = handler.handle( request( HttpMethod.GET, "device", Map.of() ), IDP, "device", UNRESTRICTED );
            assertThat( response.getBody() ).isEqualTo( "page:wrongAccount" );
            assertThat( user( lastContext ) ).containsEntry( "key", "user:other:bob" );
            return null;
        } );
    }

    @Test
    void id_provider_without_the_page_does_not_support_device_login()
        throws Exception
    {
        when( idProviderControllerService.hasFunction( any(), any() ) ).thenReturn( false );

        assertThatThrownBy( () -> handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP,
                                                  "device/code", UNRESTRICTED ) ).isInstanceOf( WebException.class )
            .extracting( e -> ( (WebException) e ).getStatus() )
            .isEqualTo( HttpStatus.NOT_FOUND );
        asAlice( () -> {
            assertThatThrownBy( () -> handler.handle( request( HttpMethod.GET, "device", Map.of() ), IDP, "device", UNRESTRICTED ) )
                .isInstanceOf( WebException.class );
            return null;
        } );
        assertThatThrownBy( () -> handler.handle(
            request( HttpMethod.POST, "token", Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", "x" ) ), IDP,
            "token", UNRESTRICTED ) ).isInstanceOf( WebException.class );

        when( grantService.redeem( any() ) ).thenReturn( Optional.empty() );
        final PortalResponse refresh = handler.handle(
            request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "bad", "client_id", "cli" ) ), IDP,
            "token", UNRESTRICTED );
        assertThat( body( refresh ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
        verify( idProviderControllerService, Mockito.never() ).execute( any() );
    }

    private static PortalRequest onVhost( final PortalRequest request, final VirtualHostIdProvider system )
    {
        return onVhost( request, VirtualHostIdProvidersMapping.create()
            .addIdProviderWithSettings( OTHER, UNRESTRICTED )
            .addIdProviderWithSettings( IdProviderKey.system(), system ) );
    }

    private static PortalRequest onVhostWithoutSystem( final PortalRequest request )
    {
        return onVhost( request, VirtualHostIdProvidersMapping.create().addIdProviderWithSettings( OTHER, UNRESTRICTED ) );
    }

    private static PortalRequest onVhost( final PortalRequest request, final VirtualHostIdProvidersMapping.Builder served )
    {
        request.setVirtualHost( new VirtualHostMapping( "m", "admin.example.com", "/", "/", served.build(), 0, Map.of(),
                                                        DispatchConstants.WEB_CONNECTOR, PrincipalKeys.empty(), Set.of() ) );
        return request;
    }

    private void onlySystemHasThePage()
    {
        when( idProviderControllerService.hasFunction( any(), eq( OAuthHandler.CONSENT_FUNCTION ) ) ).thenAnswer(
            i -> IdProviderKey.system().equals( i.getArgument( 0 ) ) );
    }

    @Test
    void an_id_provider_without_the_page_gets_the_system_id_providers_page()
        throws Exception
    {
        onlySystemHasThePage();
        final JsonNode issued = body( handler.handle(
            onVhost( request( OTHER, HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), ASSETS_ONLY ),
            OTHER, "device/code", UNRESTRICTED ) );
        final String userCode = issued.get( "user_code" ).asText();
        assertThat( issued.get( "verification_uri" ).asText() ).isEqualTo( "https://admin.example.com/_/idprovider/other/device" );
        assertThat( issued.get( "verification_uri_complete" ).asText() ).isEqualTo(
            "https://admin.example.com/_/idprovider/other/device?user_code=" + userCode );

        asUser( BOB, () -> {
            final PortalRequest page = onVhost( request( OTHER, HttpMethod.GET, "device", Map.of( "user_code", userCode ) ), ASSETS_ONLY );
            final PortalResponse response = handler.handle( page, OTHER, "device", UNRESTRICTED );

            assertThat( response.getBody() ).isEqualTo( "page:confirm" );
            final ArgumentCaptor<IdProviderControllerExecutionParams> params =
                ArgumentCaptor.forClass( IdProviderControllerExecutionParams.class );
            verify( idProviderControllerService ).execute( params.capture() );
            assertThat( params.getValue().getIdProviderKey() ).isEqualTo( IdProviderKey.system() );
            assertThat( params.getValue().getFunctionName() ).isEqualTo( OAuthHandler.CONSENT_FUNCTION );
            assertThat( params.getValue().getPortalRequest() ).isSameAs( page );
            assertThat( lastContext ).containsEntry( "idProvider", "other" );
            assertThat( user( lastContext ) ).containsEntry( "key", "user:other:bob" );

            final PortalResponse done = handler.handle( onVhost(
                request( OTHER, HttpMethod.POST, "device", Map.of( "user_code", userCode, "approve", "true", "_csrf",
                                                            (String) lastContext.get( "csrf" ) ) ), ASSETS_ONLY ),
                                                        OTHER, "device", UNRESTRICTED );
            assertThat( done.getBody() ).isEqualTo( "page:done" );
            assertThat( lastContext ).containsEntry( "approved", true );
            return null;
        } );

        handler.handle( onVhost( request( OTHER, HttpMethod.POST, "token",
                                                 Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                         issued.get( "device_code" ).asText(), "client_id", "cli" ) ), ASSETS_ONLY ), OTHER, "token", UNRESTRICTED );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getSubject() ).isEqualTo( BOB );
    }

    @Test
    void the_system_id_providers_page_is_no_default_on_a_vhost_without_the_system_id_provider()
        throws Exception
    {
        onlySystemHasThePage();

        assertThatThrownBy( () -> handler.handle(
            onVhostWithoutSystem( request( OTHER, HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ) ), OTHER, "device/code",
            UNRESTRICTED ) ).isInstanceOf( WebException.class )
            .extracting( e -> ( (WebException) e ).getStatus() )
            .isEqualTo( HttpStatus.NOT_FOUND );
        asUser( BOB, () -> {
            assertThatThrownBy(
                () -> handler.handle( onVhostWithoutSystem( request( OTHER, HttpMethod.GET, "device", Map.of() ) ), OTHER, "device",
                                      UNRESTRICTED ) ).isInstanceOf( WebException.class )
                .hasMessageContaining( "'other' id provider has no consent page" );
            return null;
        } );
        verify( idProviderControllerService, never() ).execute( any() );
    }

    @Test
    void the_system_id_providers_page_is_the_default_where_its_flows_are_not_restricted()
        throws Exception
    {
        onlySystemHasThePage();

        asUser( BOB, () -> {
            final PortalResponse response = handler.handle(
                onVhost( request( OTHER, HttpMethod.GET, "device", Map.of() ), VirtualHostIdProvider.create().build() ), OTHER, "device",
                UNRESTRICTED );
            assertThat( response.getBody() ).isEqualTo( "page:enter" );
            return null;
        } );
    }

    @Test
    void without_the_page_on_the_system_id_provider_either_there_is_none()
        throws Exception
    {
        when( idProviderControllerService.hasFunction( any(), any() ) ).thenReturn( false );

        asUser( BOB, () -> {
            assertThatThrownBy( () -> handler.handle(
                onVhost( request( OTHER, HttpMethod.GET, "authorize", Map.of() ), ASSETS_ONLY ), OTHER, "authorize",
                UNRESTRICTED ) ).isInstanceOf( WebException.class )
                .extracting( e -> ( (WebException) e ).getStatus() )
                .isEqualTo( HttpStatus.NOT_FOUND );
            return null;
        } );
        verify( idProviderControllerService, never() ).execute( any() );
    }

    @Test
    void sign_in_stays_the_id_providers_own_when_the_page_is_the_system_id_providers()
        throws Exception
    {
        onlySystemHasThePage();
        final PortalRequest page = onVhost( request( OTHER, HttpMethod.GET, "device", Map.of() ), ASSETS_ONLY );

        final PortalResponse response = handler.handle( page, OTHER, "device", UNRESTRICTED );

        assertThat( response.getBody() ).isEqualTo( "login" );
        final ArgumentCaptor<IdProviderControllerExecutionParams> params = ArgumentCaptor.forClass( IdProviderControllerExecutionParams.class );
        verify( idProviderControllerService ).execute( params.capture() );
        assertThat( params.getValue().getFunctionName() ).isEqualTo( OAuthHandler.LOGIN_FUNCTION );
        assertThat( params.getValue().getIdProviderKey() ).isEqualTo( OTHER );
    }

    @Test
    void a_signed_in_user_of_another_id_provider_is_told_so_on_the_system_id_providers_page()
        throws Exception
    {
        onlySystemHasThePage();

        asAlice( () -> {
            final PortalResponse response = handler.handle(
                onVhost( request( OTHER, HttpMethod.GET, "device", Map.of() ), ASSETS_ONLY ), OTHER, "device",
                UNRESTRICTED );
            assertThat( response.getBody() ).isEqualTo( "page:wrongAccount" );
            assertThat( lastContext ).containsEntry( "idProvider", "other" );
            return null;
        } );
    }

    @Test
    void not_signed_in_gets_the_id_providers_login_page()
        throws Exception
    {
        final PortalRequest page = request( HttpMethod.GET, "device", Map.of() );
        final PortalResponse response = handler.handle( page, IDP, "device", UNRESTRICTED );

        assertThat( response.getStatus() ).isEqualTo( HttpStatus.UNAUTHORIZED );
        assertThat( response.getBody() ).isEqualTo( "login" );
        final ArgumentCaptor<IdProviderControllerExecutionParams> params = ArgumentCaptor.forClass( IdProviderControllerExecutionParams.class );
        verify( idProviderControllerService ).execute( params.capture() );
        assertThat( params.getValue().getFunctionName() ).isEqualTo( "handle401" );
        assertThat( params.getValue().getIdProviderKey() ).isEqualTo( IDP );
        assertThat( params.getValue().getPortalRequest() ).isSameAs( page );
        assertThat( page.getRawRequest().getAttribute( "error.handled" ) ).isEqualTo( Boolean.TRUE );
    }

    @Test
    void not_signed_in_where_login_is_not_served_gets_a_bare_401()
        throws Exception
    {
        final VirtualHostIdProvider deviceOnly = VirtualHostIdProvider.create().flows( Set.of( "device" ) ).build();
        final PortalRequest page = request( HttpMethod.GET, "device", Map.of() );
        final PortalResponse response = handler.handle( page, IDP, "device", deviceOnly );

        assertThat( response.getStatus() ).isEqualTo( HttpStatus.UNAUTHORIZED );
        assertThat( response.getBody() ).isNull();
        verify( idProviderControllerService, never() ).execute( any() );
        assertThat( page.getRawRequest().getAttribute( "error.handled" ) ).isNull();
    }

    @Test
    void not_signed_in_without_a_login_page_gets_a_bare_401()
        throws Exception
    {
        doAnswer( i -> null ).when( idProviderControllerService )
            .execute( argThat( p -> OAuthHandler.LOGIN_FUNCTION.equals( p.getFunctionName() ) ) );
        final PortalRequest page = request( HttpMethod.GET, "device", Map.of() );
        final PortalResponse response = handler.handle( page, IDP, "device", UNRESTRICTED );

        assertThat( response.getStatus() ).isEqualTo( HttpStatus.UNAUTHORIZED );
        assertThat( response.getBody() ).isNull();
        assertThat( page.getRawRequest().getAttribute( "error.handled" ) ).isNull();
    }

    @Test
    void page_function_is_called_with_the_id_provider_and_the_request()
        throws Exception
    {
        asAlice( () -> {
            final PortalRequest page = request( HttpMethod.GET, "device", Map.of() );
            handler.handle( page, IDP, "device", UNRESTRICTED );
            final ArgumentCaptor<IdProviderControllerExecutionParams> params =
                ArgumentCaptor.forClass( IdProviderControllerExecutionParams.class );
            verify( idProviderControllerService ).execute( params.capture() );
            assertThat( params.getValue().getFunctionName() ).isEqualTo( "oauthConsent" );
            assertThat( params.getValue().getIdProviderKey() ).isEqualTo( IDP );
            assertThat( params.getValue().getPortalRequest() ).isSameAs( page );
            return null;
        } );
    }

    @Test
    void client_id_mismatch_on_redeem()
        throws Exception
    {
        final JsonNode issued = body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP,
                                                      "device/code", UNRESTRICTED ) );
        approve( issued.get( "user_code" ).asText() );
        final PortalResponse polled = handler.handle( request( HttpMethod.POST, "token",
                                                               Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                       issued.get( "device_code" ).asText(), "client_id", "other" ) ),
                                                      IDP, "token", UNRESTRICTED );
        assertThat( body( polled ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
        verify( grantService, never() ).create( any() );

        final PortalResponse retried = handler.handle( request( HttpMethod.POST, "token",
                                                                Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                        issued.get( "device_code" ).asText(), "client_id", "cli" ) ),
                                                       IDP, "token", UNRESTRICTED );
        assertThat( retried.getStatus() ).as( "the wrong client's attempt did not consume the approval" ).isEqualTo( HttpStatus.OK );
        assertThat( body( retried ).get( "access_token" ).asText() ).isEqualTo( "access-1" );
    }

    @Test
    void client_id_is_required_on_every_request_and_trimmed()
        throws Exception
    {
        final String odd = "a client id with spaces";
        registered( cli().id( odd ) );
        final JsonNode issued = body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", " " + odd + " " ) ), IDP,
                                                      "device/code", UNRESTRICTED ) );
        approve( issued.get( "user_code" ).asText() );

        for ( Map<String, String> params : List.of( Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                            issued.get( "device_code" ).asText() ),
                                                    Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                            issued.get( "device_code" ).asText(), "client_id", " " ),
                                                    Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1" ),
                                                    Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "" ),
                                                    Map.of( "client_id", "" ) ) )
        {
            final String endpoint = params.containsKey( "grant_type" ) ? "token" : "device/code";
            final PortalResponse refused = handler.handle( request( HttpMethod.POST, endpoint, params ), IDP, endpoint, UNRESTRICTED );
            assertThat( refused.getStatus() ).as( "%s", params ).isEqualTo( HttpStatus.BAD_REQUEST );
            assertThat( body( refused ).get( "error" ).asText() ).as( "%s", params ).isEqualTo( "invalid_request" );
            assertThat( body( refused ).get( "error_description" ).asText() ).as( "%s", params ).isEqualTo( "Missing client_id" );
        }
        verify( grantService, never() ).redeem( any() );
        verify( grantService, never() ).create( any() );

        final PortalResponse polled = handler.handle( request( HttpMethod.POST, "token",
                                                               Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                       issued.get( "device_code" ).asText(), "client_id", odd ) ), IDP,
                                                      "token", UNRESTRICTED );
        assertThat( polled.getStatus() ).as( "the refused polls left the approval for the client" ).isEqualTo( HttpStatus.OK );
        final ArgumentCaptor<CreateGrantParams> created = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( created.capture() );
        assertThat( created.getValue().getClientId() ).as( "trimmed, otherwise as the client said it" ).isEqualTo( odd );
    }

    @Test
    void refresh()
        throws Exception
    {
        final Grant grant = Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "cli" )
            .grantedScopes( Set.of( "content:read" ).stream().map( GrantedScope::of ).toList() )
            .audience( Set.of( "api" ) )
            .restriction( RoleRestriction.to( RoleKeys.ADMIN_LOGIN ) )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .build();
        when( grantService.redeem( argThat( p -> p != null && "refresh-1".equals( p.getRefreshToken() ) && IDP.equals( p.getIdProvider() ) &&
            "cli".equals( p.getClientId() ) ) ) ).thenReturn( Optional.of( new GrantWithRefreshToken( grant, "refresh-2" ) ) );

        final PortalResponse ok = handler.handle(
            request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" ) ),
            IDP, "token", UNRESTRICTED );
        assertThat( ok.getStatus() ).isEqualTo( HttpStatus.OK );
        assertThat( body( ok ).get( "refresh_token" ).asText() ).isEqualTo( "refresh-2" );
        assertThat( body( ok ).get( "access_token" ).asText() ).isEqualTo( "access-1" );

        final ArgumentCaptor<IssueAccessTokenParams> token = ArgumentCaptor.forClass( IssueAccessTokenParams.class );
        verify( accessTokenService ).issue( token.capture() );
        assertThat( token.getValue().getAudience() ).containsExactly( "api" );
        assertThat( token.getValue().getScope() ).containsExactly( "content:read" );
        assertThat( token.getValue().getGrantId() ).isEqualTo( "grant-1" );

        final PortalResponse bad = handler.handle(
            request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "bad", "client_id", "cli" ) ), IDP,
            "token", UNRESTRICTED );
        assertThat( bad.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( bad ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );

        final PortalResponse mismatch = handler.handle(
            request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "x" ) ),
            IDP, "token", UNRESTRICTED );
        assertThat( body( mismatch ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );

        final PortalResponse otherIdp = handler.handle(
            request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" ) ),
            IdProviderKey.from( "other" ), "token", UNRESTRICTED );
        assertThat( body( otherIdp ).get( "error" ).asText() ).as( "a grant of another id provider's user" ).isEqualTo( "invalid_grant" );
    }

    @Test
    void device_login_with_a_proof_binds_the_grant_and_its_tokens_to_the_key()
        throws Exception
    {
        final DpopTestKey key = new DpopTestKey();
        final JsonNode issued = body(
            handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "my-cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        final Map<String, String> poll = Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", issued.get( "device_code" ).asText(),
                                                 "client_id", "my-cli" );

        final PortalResponse pending =
            handler.handle( withProofs( request( HttpMethod.POST, "token", poll ), tokenProof( key ) ), IDP, "token", UNRESTRICTED );
        assertThat( body( pending ).get( "error" ).asText() ).isEqualTo( "authorization_pending" );

        approve( issued.get( "user_code" ).asText() );
        now = now.plusSeconds( 10 );

        final String forAnotherUrl = key.proof( "POST", "https://admin.example.com/_/idprovider/other/token", now.getEpochSecond() );
        final PortalResponse refused =
            handler.handle( withProofs( request( HttpMethod.POST, "token", poll ), forAnotherUrl ), IDP, "token", UNRESTRICTED );
        assertThat( refused.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_dpop_proof" );
        assertThat( body( refused ).get( "error_description" ).asText() ).isEqualTo( "The DPoP proof is for another URL" );
        final PortalResponse two =
            handler.handle( withProofs( request( HttpMethod.POST, "token", poll ), tokenProof( key ), tokenProof( key ) ), IDP, "token", UNRESTRICTED );
        assertThat( body( two ).get( "error" ).asText() ).isEqualTo( "invalid_dpop_proof" );
        verify( grantService, never() ).create( any() );

        final PortalResponse tokens =
            handler.handle( withProofs( request( HttpMethod.POST, "token", poll ), tokenProof( key ) ), IDP, "token", UNRESTRICTED );
        assertThat( tokens.getStatus() ).as( "a refused proof left the device code to be redeemed" ).isEqualTo( HttpStatus.OK );
        assertThat( body( tokens ).get( "token_type" ).asText() ).isEqualTo( "DPoP" );
        assertThat( body( tokens ).get( "access_token" ).asText() ).isEqualTo( "access-1" );
        assertThat( body( tokens ).get( "refresh_token" ).asText() ).isEqualTo( "refresh-1" );

        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getKeyThumbprint() ).isEqualTo( key.thumbprint() );
        final ArgumentCaptor<IssueAccessTokenParams> token = ArgumentCaptor.forClass( IssueAccessTokenParams.class );
        verify( accessTokenService ).issue( token.capture() );
        assertThat( token.getValue().getKeyThumbprint() ).isEqualTo( key.thumbprint() );
    }

    @Test
    void a_proof_is_counted_as_used_only_with_credentials_that_hold()
        throws Exception
    {
        final DpopTestKey key = new DpopTestKey();
        final String proof = tokenProof( key );
        final JsonNode issued = body(
            handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "my-cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        final Map<String, String> poll = Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", issued.get( "device_code" ).asText(),
                                                 "client_id", "my-cli" );
        final Map<Map<String, String>, String> withoutCredentials = new LinkedHashMap<>();
        withoutCredentials.put( Map.of( "grant_type", "password", "client_id", "my-cli" ), "unsupported_grant_type" );
        withoutCredentials.put( Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", "no-such-code", "client_id", "my-cli" ),
                                "expired_token" );
        withoutCredentials.put( poll, "authorization_pending" );
        withoutCredentials.put( Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code", "no-such-code", "client_id", "cli",
                                        "redirect_uri", "http://127.0.0.1:51234/callback", "code_verifier", VERIFIER ), "invalid_grant" );
        withoutCredentials.put( Map.of( "grant_type", "refresh_token", "refresh_token", "no-such-token", "client_id", "cli" ), "invalid_grant" );

        for ( int round = 0; round < 2; round++ )
        {
            for ( Map.Entry<Map<String, String>, String> refused : withoutCredentials.entrySet() )
            {
                final PortalResponse response =
                    handler.handle( withProofs( request( HttpMethod.POST, "token", refused.getKey() ), proof ), IDP, "token", UNRESTRICTED );
                assertThat( body( response ).get( "error" ).asText() ).as( "round %d of %s", round, refused.getKey() )
                    .isIn( refused.getValue(), "slow_down" );
            }
        }

        approve( issued.get( "user_code" ).asText() );
        now = now.plusSeconds( 10 );
        final PortalResponse tokens = handler.handle( withProofs( request( HttpMethod.POST, "token", poll ), proof ), IDP, "token", UNRESTRICTED );
        assertThat( tokens.getStatus() ).as( "the proof was left to be used with credentials that hold" ).isEqualTo( HttpStatus.OK );
        assertThat( body( tokens ).get( "token_type" ).asText() ).isEqualTo( "DPoP" );

        final Grant grant = Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "cli" )
            .audience( Set.of( "api" ) )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .keyThumbprint( key.thumbprint() )
            .build();
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( grant ) );
        final PortalResponse again = handler.handle( withProofs( request( HttpMethod.POST, "token",
                                                                          Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1",
                                                                                  "client_id", "cli" ) ), proof ), IDP, "token", UNRESTRICTED );
        assertThat( again.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( again ).get( "error" ).asText() ).isEqualTo( "invalid_dpop_proof" );
        assertThat( body( again ).get( "error_description" ).asText() ).isEqualTo( "The DPoP proof was used before" );
        verify( grantService, never() ).redeem( argThat( p -> p != null && "refresh-1".equals( p.getRefreshToken() ) ) );
    }

    @Test
    void a_replayed_refresh_does_not_reach_the_grant_once_its_token_is_retired()
        throws Exception
    {
        final DpopTestKey key = new DpopTestKey();
        final Grant grant = Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "cli" )
            .audience( Set.of( "api" ) )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .keyThumbprint( key.thumbprint() )
            .build();
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( grant ) );
        when( grantService.redeem( any() ) ).thenReturn( Optional.of( new GrantWithRefreshToken( grant, "refresh-1" ) ) );
        final Map<String, String> refresh = Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-0", "client_id", "cli" );
        final String proof = tokenProof( key );

        final PortalResponse rotated =
            handler.handle( withProofs( request( HttpMethod.POST, "token", refresh ), proof ), IDP, "token", UNRESTRICTED );
        assertThat( rotated.getStatus() ).isEqualTo( HttpStatus.OK );
        assertThat( body( rotated ).get( "refresh_token" ).asText() ).isEqualTo( "refresh-1" );

        now = now.plusSeconds( 31 );
        when( grantService.lookup( any() ) ).thenReturn( Optional.empty() );
        when( grantService.redeem( any() ) ).thenReturn( Optional.empty() );
        final PortalResponse replayed =
            handler.handle( withProofs( request( HttpMethod.POST, "token", refresh ), proof ), IDP, "token", UNRESTRICTED );

        assertThat( replayed.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( replayed ).get( "error" ).asText() ).isEqualTo( "invalid_dpop_proof" );
        verify( grantService, times( 1 ) ).redeem( any() );
        verify( grantService, never() ).revoke( any(), any() );

        final PortalResponse byTheClient =
            handler.handle( withProofs( request( HttpMethod.POST, "token", refresh ), tokenProof( key ) ), IDP, "token", UNRESTRICTED );
        assertThat( body( byTheClient ).get( "error" ).asText() ).as( "a retired token with a proof of its own is the grant's to judge" )
            .isEqualTo( "invalid_grant" );
        verify( grantService, times( 2 ) ).redeem( any() );
    }

    @Test
    void a_refresh_takes_its_proof_whatever_becomes_of_it()
        throws Exception
    {
        final DpopTestKey key = new DpopTestKey();
        final Grant grant = Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "cli" )
            .audience( Set.of( "api" ) )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .keyThumbprint( key.thumbprint() )
            .build();
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( grant ) );
        when( securityService.authenticate( any() ) ).thenReturn( AuthenticationInfo.unAuthenticated() );
        final Map<String, String> refresh = Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-0", "client_id", "cli" );
        final String proof = tokenProof( key );

        final PortalResponse refused =
            handler.handle( withProofs( request( HttpMethod.POST, "token", refresh ), proof ), IDP, "token", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).as( "the user may not sign in" ).isEqualTo( "invalid_grant" );

        when( grantService.lookup( any() ) ).thenReturn( Optional.empty() );
        final PortalResponse replayed =
            handler.handle( withProofs( request( HttpMethod.POST, "token", refresh ), proof ), IDP, "token", UNRESTRICTED );
        assertThat( body( replayed ).get( "error" ).asText() ).as( "replayed once the token is retired" ).isEqualTo( "invalid_dpop_proof" );
        verify( grantService, never() ).redeem( any() );
    }

    @Test
    void duplicate_polls_with_one_proof_end_in_one_login()
        throws Exception
    {
        final DpopTestKey key = new DpopTestKey();
        final String proof = tokenProof( key );
        final JsonNode issued = body(
            handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "my-cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        final Map<String, String> poll = Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", issued.get( "device_code" ).asText(),
                                                 "client_id", "my-cli" );

        final PortalResponse pending = handler.handle( withProofs( request( HttpMethod.POST, "token", poll ), proof ), IDP, "token", UNRESTRICTED );
        assertThat( body( pending ).get( "error" ).asText() ).isEqualTo( "authorization_pending" );
        approve( issued.get( "user_code" ).asText() );
        now = now.plusSeconds( 10 );

        final PortalResponse tokens = handler.handle( withProofs( request( HttpMethod.POST, "token", poll ), proof ), IDP, "token", UNRESTRICTED );
        assertThat( tokens.getStatus() ).as( "the poll that finds the approval takes it with the proof" ).isEqualTo( HttpStatus.OK );
        assertThat( body( tokens ).get( "token_type" ).asText() ).isEqualTo( "DPoP" );

        final PortalResponse duplicate = handler.handle( withProofs( request( HttpMethod.POST, "token", poll ), proof ), IDP, "token", UNRESTRICTED );
        assertThat( body( duplicate ).get( "error" ).asText() ).isEqualTo( "expired_token" );
        verify( grantService, times( 1 ) ).create( any() );
    }

    @Test
    void a_proof_used_before_leaves_the_device_approval_to_be_taken()
        throws Exception
    {
        final DpopTestKey key = new DpopTestKey();
        final String used = tokenProof( key );
        final Grant grant = Grant.create()
            .id( "grant-0" )
            .subject( ALICE )
            .clientId( "cli" )
            .audience( Set.of( "api" ) )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .keyThumbprint( key.thumbprint() )
            .build();
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( grant ) );
        when( grantService.redeem( any() ) ).thenReturn( Optional.of( new GrantWithRefreshToken( grant, "refresh-1" ) ) );
        assertThat( handler.handle( withProofs( request( HttpMethod.POST, "token",
                                                         Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-0", "client_id",
                                                                 "cli" ) ), used ), IDP, "token", UNRESTRICTED ).getStatus() ).isEqualTo( HttpStatus.OK );

        final JsonNode issued = body(
            handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "my-cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        final Map<String, String> poll = Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", issued.get( "device_code" ).asText(),
                                                 "client_id", "my-cli" );
        approve( issued.get( "user_code" ).asText() );

        final PortalResponse replayed = handler.handle( withProofs( request( HttpMethod.POST, "token", poll ), used ), IDP, "token", UNRESTRICTED );
        assertThat( body( replayed ).get( "error" ).asText() ).isEqualTo( "invalid_dpop_proof" );
        verify( grantService, never() ).create( any() );

        final PortalResponse tokens =
            handler.handle( withProofs( request( HttpMethod.POST, "token", poll ), tokenProof( key ) ), IDP, "token", UNRESTRICTED );
        assertThat( tokens.getStatus() ).as( "the approval was left to a poll with a proof of its own" ).isEqualTo( HttpStatus.OK );
        verify( grantService, times( 1 ) ).create( any() );
    }

    @Test
    void a_proof_used_before_leaves_the_authorization_code_to_be_redeemed()
        throws Exception
    {
        final DpopTestKey key = new DpopTestKey();
        final String redirectUri = "http://127.0.0.1:51234/callback";
        final String used = tokenProof( key );
        final Map<String, String> first = Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code",
                                                  query( decide( authorizeParams( redirectUri ), true ) ).get( "code" ), "client_id", "cli",
                                                  "redirect_uri", redirectUri, "code_verifier", VERIFIER );
        assertThat( handler.handle( withProofs( request( HttpMethod.POST, "token", first ), used ), IDP, "token", UNRESTRICTED ).getStatus() )
            .isEqualTo( HttpStatus.OK );

        final Map<String, String> second = Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code",
                                                   query( decide( authorizeParams( redirectUri ), true ) ).get( "code" ), "client_id", "cli",
                                                   "redirect_uri", redirectUri, "code_verifier", VERIFIER );
        final PortalResponse replayed =
            handler.handle( withProofs( request( HttpMethod.POST, "token", second ), used ), IDP, "token", UNRESTRICTED );
        assertThat( body( replayed ).get( "error" ).asText() ).isEqualTo( "invalid_dpop_proof" );

        final PortalResponse tokens =
            handler.handle( withProofs( request( HttpMethod.POST, "token", second ), tokenProof( key ) ), IDP, "token", UNRESTRICTED );
        assertThat( tokens.getStatus() ).as( "the code was left to be redeemed with a proof of its own" ).isEqualTo( HttpStatus.OK );
        assertThat( body( tokens ).get( "token_type" ).asText() ).isEqualTo( "DPoP" );
    }

    @Test
    void the_code_exchange_with_a_proof_binds_the_grant_to_the_key()
        throws Exception
    {
        final DpopTestKey key = new DpopTestKey();
        final String redirectUri = "http://127.0.0.1:51234/callback";
        final Map<String, String> query = query( decide( authorizeParams( redirectUri ), true ) );

        final PortalResponse tokens = handler.handle( withProofs( request( HttpMethod.POST, "token",
                                                                           Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code",
                                                                                   query.get( "code" ), "client_id", "cli", "redirect_uri",
                                                                                   redirectUri, "code_verifier", VERIFIER ) ), tokenProof( key ) ),
                                                      IDP, "token", UNRESTRICTED );

        assertThat( tokens.getStatus() ).isEqualTo( HttpStatus.OK );
        assertThat( body( tokens ).get( "token_type" ).asText() ).isEqualTo( "DPoP" );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getKeyThumbprint() ).isEqualTo( key.thumbprint() );
    }

    @Test
    void a_refresh_of_a_grant_bound_to_a_key_takes_a_proof_by_that_key()
        throws Exception
    {
        final DpopTestKey key = new DpopTestKey();
        final Grant grant = Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "cli" )
            .audience( Set.of( "api" ) )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .keyThumbprint( key.thumbprint() )
            .build();
        when( grantService.lookup( argThat( p -> p != null && "refresh-1".equals( p.getRefreshToken() ) ) ) ).thenReturn( Optional.of( grant ) );
        when( grantService.redeem( argThat( p -> p != null && "refresh-1".equals( p.getRefreshToken() ) &&
            key.thumbprint().equals( p.getKeyThumbprint() ) ) ) ).thenReturn( Optional.of( new GrantWithRefreshToken( grant, "refresh-2" ) ) );
        final Map<String, String> refresh = Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" );

        final PortalResponse withoutProof = handler.handle( request( HttpMethod.POST, "token", refresh ), IDP, "token", UNRESTRICTED );
        assertThat( withoutProof.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( withoutProof ).get( "error" ).asText() ).isEqualTo( "invalid_dpop_proof" );

        final PortalResponse byAnotherKey =
            handler.handle( withProofs( request( HttpMethod.POST, "token", refresh ), tokenProof( new DpopTestKey() ) ), IDP, "token", UNRESTRICTED );
        assertThat( body( byAnotherKey ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
        verify( grantService, never() ).redeem( any() );
        verify( grantService, never() ).revoke( any(), any() );

        final PortalResponse ok =
            handler.handle( withProofs( request( HttpMethod.POST, "token", refresh ), tokenProof( key ) ), IDP, "token", UNRESTRICTED );
        assertThat( ok.getStatus() ).isEqualTo( HttpStatus.OK );
        assertThat( body( ok ).get( "token_type" ).asText() ).isEqualTo( "DPoP" );
        assertThat( body( ok ).get( "refresh_token" ).asText() ).isEqualTo( "refresh-2" );
        final ArgumentCaptor<IssueAccessTokenParams> token = ArgumentCaptor.forClass( IssueAccessTokenParams.class );
        verify( accessTokenService ).issue( token.capture() );
        assertThat( token.getValue().getKeyThumbprint() ).isEqualTo( key.thumbprint() );
    }

    @Test
    void a_refresh_with_a_proof_is_refused_for_a_grant_bound_to_no_key()
        throws Exception
    {
        final Grant grant = Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "cli" )
            .audience( Set.of( "api" ) )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .build();
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( grant ) );
        when( grantService.redeem( argThat( p -> p != null && p.getKeyThumbprint() == null ) ) ).thenReturn(
            Optional.of( new GrantWithRefreshToken( grant, "refresh-2" ) ) );
        final Map<String, String> refresh = Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" );

        final PortalResponse withProof =
            handler.handle( withProofs( request( HttpMethod.POST, "token", refresh ), tokenProof( new DpopTestKey() ) ), IDP, "token", UNRESTRICTED );

        assertThat( withProof.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( withProof ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
        verify( grantService, never() ).redeem( any() );
        verify( grantService, never() ).revoke( any(), any() );
        verify( accessTokenService, never() ).issue( any() );

        final PortalResponse withoutProof = handler.handle( request( HttpMethod.POST, "token", refresh ), IDP, "token", UNRESTRICTED );
        assertThat( withoutProof.getStatus() ).as( "the grant is left as it was" ).isEqualTo( HttpStatus.OK );
        assertThat( body( withoutProof ).get( "token_type" ).asText() ).isEqualTo( "Bearer" );
        assertThat( body( withoutProof ).get( "refresh_token" ).asText() ).isEqualTo( "refresh-2" );
    }

    @Test
    void revoking_needs_no_proof_for_a_grant_bound_to_a_key()
    {
        final Grant grant = Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "cli" )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .keyThumbprint( new DpopTestKey().thumbprint() )
            .build();
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( grant ) );

        final PortalResponse revoked =
            handler.handle( request( HttpMethod.POST, "revoke", Map.of( "token", "refresh-1", "client_id", "cli" ) ), IDP, "revoke", UNRESTRICTED );

        assertThat( revoked.getStatus() ).isEqualTo( HttpStatus.OK );
        verify( grantService ).revoke( ALICE, "grant-1" );
    }

    @Test
    void a_refresh_for_a_user_who_may_not_sign_in_is_refused_and_keeps_the_grant()
        throws Exception
    {
        final Grant grant = Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "cli" )
            .grantedScopes( Set.of() )
            .audience( Set.of( "api" ) )
            .restriction( RoleRestriction.none() )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .build();
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( grant ) );
        when( grantService.redeem( any() ) ).thenReturn( Optional.of( new GrantWithRefreshToken( grant, "refresh-2" ) ) );
        when( securityService.authenticate( any() ) ).thenReturn( AuthenticationInfo.unAuthenticated() );
        final PortalRequest refresh =
            request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" ) );

        final PortalResponse refused = handler.handle( refresh, IDP, "token", UNRESTRICTED );

        assertThat( refused.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
        final ArgumentCaptor<AuthenticationToken> asked = ArgumentCaptor.forClass( AuthenticationToken.class );
        verify( securityService ).authenticate( asked.capture() );
        assertThat( asked.getValue() ).isInstanceOfSatisfying( VerifiedUserKeyAuthToken.class,
                                                               token -> assertThat( token.getUserKey() ).isEqualTo( ALICE ) );
        verify( grantService, never() ).redeem( any() );
        verify( grantService, never() ).revoke( any(), any() );
        verify( accessTokenService, never() ).issue( any() );

        when( securityService.authenticate( any() ) ).thenReturn(
            AuthenticationInfo.create().user( User.create().key( ALICE ).login( "alice" ).build() ).principals( RoleKeys.AUTHENTICATED ).build() );
        assertThat( handler.handle( refresh, IDP, "token", UNRESTRICTED ).getStatus() ).as( "the same refresh token, once the user may sign in" )
            .isEqualTo( HttpStatus.OK );
    }

    @Test
    void a_refresh_token_once_redeemed_is_answered_with_its_successor_whatever_becomes_of_the_user()
        throws Exception
    {
        final Grant grant = Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "cli" )
            .grantedScopes( Set.of() )
            .audience( Set.of( "api" ) )
            .restriction( RoleRestriction.none() )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .build();
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( grant ) );
        final AuthenticationInfo alice =
            AuthenticationInfo.create().user( User.create().key( ALICE ).login( "alice" ).build() ).principals( RoleKeys.AUTHENTICATED ).build();
        final AtomicBoolean disabled = new AtomicBoolean();
        when( securityService.authenticate( any() ) ).thenAnswer( i -> disabled.get() ? AuthenticationInfo.unAuthenticated() : alice );
        when( grantService.redeem( any() ) ).thenAnswer( i -> {
            disabled.set( true );
            return Optional.of( new GrantWithRefreshToken( grant, "refresh-2" ) );
        } );

        final PortalResponse answered = handler.handle(
            request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" ) ),
            IDP, "token", UNRESTRICTED );

        assertThat( answered.getStatus() ).isEqualTo( HttpStatus.OK );
        assertThat( body( answered ).get( "refresh_token" ).asText() ).isEqualTo( "refresh-2" );
    }

    @Test
    void a_device_code_approved_by_a_user_who_may_no_longer_sign_in_gets_no_grant()
        throws Exception
    {
        final JsonNode issued = body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP,
                                                      "device/code", UNRESTRICTED ) );
        approve( issued.get( "user_code" ).asText() );
        when( securityService.authenticate( any() ) ).thenReturn( AuthenticationInfo.unAuthenticated() );

        final PortalResponse polled = handler.handle( request( HttpMethod.POST, "token",
                                                               Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                       issued.get( "device_code" ).asText(), "client_id", "cli" ) ),
                                                      IDP, "token", UNRESTRICTED );

        assertThat( polled.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( polled ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
        verify( grantService, never() ).create( any() );
        verify( accessTokenService, never() ).issue( any() );
    }

    @Test
    void a_code_issued_to_a_user_who_may_no_longer_sign_in_gets_no_grant()
        throws Exception
    {
        final String redirectUri = "http://127.0.0.1:51234/callback";
        final String code = query( decide( authorizeParams( redirectUri ), true ) ).get( "code" );
        when( securityService.authenticate( any() ) ).thenReturn( AuthenticationInfo.unAuthenticated() );

        final PortalResponse exchanged = handler.handle( request( HttpMethod.POST, "token",
                                                                  Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code", code,
                                                                          "client_id", "cli", "redirect_uri", redirectUri, "code_verifier",
                                                                          VERIFIER ) ), IDP, "token", UNRESTRICTED );

        assertThat( exchanged.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( exchanged ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
        verify( grantService, never() ).create( any() );
        verify( accessTokenService, never() ).issue( any() );
    }

    @Test
    void a_token_may_be_asked_for_some_of_the_grants_audiences()
        throws Exception
    {
        final Grant grant = Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "cli" )
            .grantedScopes( Set.of() )
            .audience( Set.of( "api", "mgmt", "https://x.example.com/api/mcp" ) )
            .restriction( RoleRestriction.none() )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .build();
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( grant ) );
        when( grantService.redeem( any() ) ).thenReturn( Optional.of( new GrantWithRefreshToken( grant, "refresh-2" ) ) );

        final PortalRequest some = request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" ) );
        some.getParams().put( "resource", "api" );
        final PortalResponse ok = handler.handle( some, IDP, "token", UNRESTRICTED );
        assertThat( ok.getStatus() ).isEqualTo( HttpStatus.OK );
        final ArgumentCaptor<IssueAccessTokenParams> token = ArgumentCaptor.forClass( IssueAccessTokenParams.class );
        verify( accessTokenService ).issue( token.capture() );
        assertThat( token.getValue().getAudience() ).as( "the token is for what was asked" ).containsExactly( "api" );
        assertThat( token.getValue().getNotAfter() ).as( "and ends with the grant at the latest" ).isEqualTo( grant.getExpiresAt() );

        final PortalRequest under = request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" ) );
        under.getParams().put( "resource", "https://x.example.com/api/mcp/tools" );
        assertThat( body( handler.handle( under, IDP, "token", UNRESTRICTED ) ).get( "error" ).asText() ).as(
            "a URL under one the grant holds" ).isEqualTo( "invalid_target" );
        verify( accessTokenService ).issue( any() );

        final PortalRequest beyond = request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" ) );
        beyond.getParams().put( "resource", "api" );
        beyond.getParams().put( "resource", "https://x.example.com/api/mcpx" );
        final PortalResponse refused = handler.handle( beyond, IDP, "token", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_target" );
        verify( grantService, never() ).revoke( any(), any() );
        verify( grantService, never() ).update( any() );
        verify( grantService ).redeem( any() );
    }

    @Test
    void a_grant_changed_between_the_lookup_and_the_redeem_is_checked_again()
        throws Exception
    {
        final java.util.function.BiFunction<Set<String>, Set<String>, Grant> scoped = ( audience, scope ) -> Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "cli" )
            .grantedScopes( scope.stream().map( GrantedScope::of ).toList() )
            .audience( audience )
            .restriction( RoleRestriction.none() )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .build();
        final java.util.function.Function<Set<String>, Grant> grant = audience -> scoped.apply( audience, Set.of() );
        registered( cli().scope( Set.of( "content:read" ) ) );
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( scoped.apply( Set.of( "api" ), Set.of( "content:read" ) ) ) );
        when( grantService.redeem( any() ) ).thenReturn( Optional.of(
            new GrantWithRefreshToken( scoped.apply( Set.of( "api" ), Set.of( "content:read", "content:write" ) ), "refresh-2" ) ) );
        final PortalResponse widened = handler.handle(
            request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" ) ), IDP,
            "token", UNRESTRICTED );
        assertThat( body( widened ).get( "error" ).asText() ).as( "widened beyond the client meanwhile" ).isEqualTo( "invalid_grant" );
        verify( grantService ).revoke( ALICE, "grant-1" );
        verify( accessTokenService, never() ).issue( any() );

        registered( cli() );
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( grant.apply( Set.of( "api", "mgmt" ) ) ) );
        when( grantService.redeem( any() ) ).thenReturn( Optional.of( new GrantWithRefreshToken( grant.apply( Set.of( "mgmt" ) ), "refresh-2" ) ) );
        final PortalRequest forApi =
            request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" ) );
        forApi.getParams().put( "resource", "api" );
        final PortalResponse narrowed = handler.handle( forApi, IDP, "token", UNRESTRICTED );
        assertThat( body( narrowed ).get( "error" ).asText() ).as( "narrowed meanwhile" ).isEqualTo( "invalid_target" );
        verify( accessTokenService, never() ).issue( any() );
    }

    @Test
    void a_token_ends_with_its_grant_and_a_client_without_refresh_gets_no_refresh_token()
        throws Exception
    {
        registered( Client.create().id( "cli" ).grantTypes( List.of( GrantTypes.DEVICE_CODE ) ).grantTtl( Duration.ofSeconds( 30 ) ) );
        final JsonNode issued =
            body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        approve( issued.get( "user_code" ).asText() );
        final JsonNode tokens = body( handler.handle( request( HttpMethod.POST, "token",
                                                               Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                       issued.get( "device_code" ).asText(), "client_id", "cli" ) ), IDP, "token",
                                                      UNRESTRICTED ) );
        assertThat( tokens.get( "access_token" ).asText() ).isEqualTo( "access-1" );
        assertThat( tokens.get( "expires_in" ).asLong() ).as( "no longer than the grant lives" ).isEqualTo( 30 );
        assertThat( tokens.has( "refresh_token" ) ).as( "a refresh token the client may not use is not offered" ).isFalse();
    }

    @Test
    void consent_counts_only_for_the_user_it_was_shown_to()
        throws Exception
    {
        final PrincipalKey bob = PrincipalKey.ofUser( IDP, "bob" );
        final JsonNode issued =
            body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        final String userCode = issued.get( "user_code" ).asText();
        final SessionMock browser = new SessionMock();
        final String csrf = asUser( ALICE, RoleRestriction.none(), browser, () -> {
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", userCode ) ), IDP, "device", UNRESTRICTED );
            return (String) lastContext.get( "csrf" );
        } );
        final PortalRequest alicesForm = request( HttpMethod.POST, "device", Map.of( "user_code", userCode, "approve", "true", "_csrf", csrf ) );
        assertThatThrownBy( () -> asUser( bob, RoleRestriction.none(), browser, () -> handler.handle( alicesForm, IDP, "device", UNRESTRICTED ) ) )
            .as( "the form was rendered for Alice; the session's secret alone is not a token" ).isInstanceOf( WebException.class )
            .hasMessageContaining( "form token" );
        final PortalRequest poll = request( HttpMethod.POST, "token", Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                            issued.get( "device_code" ).asText(), "client_id", "cli" ) );
        assertThat( body( handler.handle( poll, IDP, "token", UNRESTRICTED ) ).get( "error" ).asText() ).isEqualTo( "authorization_pending" );

        final String bobsToken = asUser( bob, RoleRestriction.none(), browser, () -> {
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", userCode ) ), IDP, "device", UNRESTRICTED );
            return (String) lastContext.get( "csrf" );
        } );
        assertThat( bobsToken ).isNotEqualTo( csrf );
        assertThatThrownBy( () -> asUser( bob, RoleRestriction.none(), browser, () -> handler.handle( alicesForm, IDP, "device", UNRESTRICTED ) ) )
            .as( "showing Bob the page does not make Alice's form his" ).isInstanceOf( WebException.class );
        final PortalRequest bobsForm = request( HttpMethod.POST, "device", Map.of( "user_code", userCode, "approve", "true", "_csrf", bobsToken ) );
        final PortalResponse done = asUser( bob, RoleRestriction.none(), browser, () -> handler.handle( bobsForm, IDP, "device", UNRESTRICTED ) );
        assertThat( done.getBody() ).isEqualTo( "page:done" );
        now = now.plusSeconds( 6 );
        assertThat( body( handler.handle( poll, IDP, "token", UNRESTRICTED ) ).has( "access_token" ) ).isTrue();
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getSubject() ).isEqualTo( bob );
    }

    @Test
    void a_page_shown_to_another_user_meanwhile_is_shown_afresh_before_a_decision_counts()
        throws Exception
    {
        final PrincipalKey bob = PrincipalKey.ofUser( IDP, "bob" );
        final JsonNode issued =
            body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        final String userCode = issued.get( "user_code" ).asText();
        final SessionMock alicesBrowser = new SessionMock();
        final String alicesToken = asUser( ALICE, RoleRestriction.none(), alicesBrowser, () -> {
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", userCode ) ), IDP, "device", UNRESTRICTED );
            return (String) lastContext.get( "csrf" );
        } );
        asUser( bob, () -> handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", userCode ) ), IDP, "device", UNRESTRICTED ) );

        final PortalRequest approval = request( HttpMethod.POST, "device", Map.of( "user_code", userCode, "approve", "true", "_csrf", alicesToken ) );
        final PortalResponse again = asUser( ALICE, RoleRestriction.none(), alicesBrowser, () -> handler.handle( approval, IDP, "device", UNRESTRICTED ) );
        assertThat( again.getBody() ).as( "shown to Bob since; Alice sees it afresh" ).isEqualTo( "page:confirm" );
        assertThat( user( lastContext ) ).containsEntry( "key", ALICE.toString() );
        final PortalResponse done = asUser( ALICE, RoleRestriction.none(), alicesBrowser, () -> handler.handle( approval, IDP, "device", UNRESTRICTED ) );
        assertThat( done.getBody() ).isEqualTo( "page:done" );
        now = now.plusSeconds( 6 );
        handler.handle( request( HttpMethod.POST, "token", Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                   issued.get( "device_code" ).asText(), "client_id", "cli" ) ), IDP, "token",
                        UNRESTRICTED );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getSubject() ).isEqualTo( ALICE );
    }

    @Test
    void device_code_grant_needs_the_device_flow_but_refresh_does_not()
        throws Exception
    {
        final PortalResponse refused = handler.handle(
            request( HttpMethod.POST, "token", Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", "x" ) ), IDP,
            "token", withFlows( "native" ) );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "unauthorized_client" );

        when( grantService.redeem( any() ) ).thenReturn( Optional.empty() );
        final PortalResponse refresh = handler.handle(
            request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "bad", "client_id", "cli" ) ), IDP,
            "token", withFlows( "native" ) );
        assertThat( body( refresh ).get( "error" ).asText() ).as( "reaches the grant service" ).isEqualTo( "invalid_grant" );
    }

    @Test
    void without_scopes_no_scope_may_be_asked_for()
        throws Exception
    {
        final PortalResponse refused = handler.handle(
            request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli", "scope", "content:read" ) ), IDP, "device/code",
            UNRESTRICTED );
        assertThat( refused.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_scope" );
        assertThat( body( refused ).get( "error_description" ).asText() ).contains( "No scopes are declared for" );
    }

    @Test
    void known_scopes_are_required_and_recorded_on_the_grant()
        throws Exception
    {
        final VirtualHostIdProvider settings = withScopes(
            Map.of( "content:read", PrincipalKeys.from( "role:cms.cm.app", "role:cms.project.site.viewer" ), "profile",
                    PrincipalKeys.empty() ) );
        final String self = selfRegistered( cli() ).getId();

        final PortalResponse omitted =
            handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", self ) ), IDP, "device/code", settings );
        assertThat( omitted.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( omitted ).get( "error" ).asText() ).isEqualTo( "invalid_scope" );
        assertThat( body( omitted ).get( "error_description" ).asText() ).contains( "content:read" ).contains( "profile" );

        final PortalResponse refused = handler.handle(
            request( HttpMethod.POST, "device/code", Map.of( "client_id", self, "scope", "content:read content:write" ) ), IDP,
            "device/code", settings );
        assertThat( refused.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_scope" );
        assertThat( body( refused ).get( "error_description" ).asText() ).startsWith( "Unknown scope [content:write]" );

        final JsonNode issued = body( handler.handle(
            request( HttpMethod.POST, "device/code", Map.of( "client_id", self, "scope", "content:read profile" ) ), IDP, "device/code",
            settings ) );
        approve( settings, issued.get( "user_code" ).asText(), "content:read", "profile", "admin" );
        assertThat( lastContextOfConfirm ).containsEntry( "unrestricted", false );
        @SuppressWarnings("unchecked") final List<Map<String, Object>> shown = (List<Map<String, Object>>) lastContextOfConfirm.get( "scope" );
        assertThat( shown ).hasSize( 2 );
        assertThat( shown.getFirst() ).containsEntry( "id", "content:read" )
            .containsEntry( "title", "content:read" )
            .doesNotContainKey( "description" )
            .doesNotContainKey( "roles" )
            .containsEntry( "required", false );
        assertThat( shown.get( 1 ) ).containsEntry( "id", "profile" );

        handler.handle( request( HttpMethod.POST, "token",
                                 Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", issued.get( "device_code" ).asText(),
                                         "client_id", self ) ), IDP, "token", UNRESTRICTED );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getRestriction() ).as( "scopes limit a token in their API, not the grant" )
            .isEqualTo( RoleRestriction.none() );
        assertThat( grant.getValue().getScope() ).containsExactly( "content:read", "profile" );
    }

    @Test
    void a_restricted_sign_in_grants_no_more_than_its_own_roles()
        throws Exception
    {
        final VirtualHostIdProvider settings =
            withScopes( Map.of( "content:read", PrincipalKeys.from( "role:cms.cm.app", "role:cms.project.site.viewer" ) ) );
        final JsonNode issued = body( handler.handle(
            request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli", "scope", "content:read" ) ), IDP, "device/code",
            settings ) );
        final String userCode = issued.get( "user_code" ).asText();
        asUser( ALICE, RoleRestriction.to( PrincipalKey.ofRole( "cms.cm.app" ) ), () -> {
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", userCode ) ), IDP, "device", settings );
            return handler.handle( request( HttpMethod.POST, "device",
                                            Map.of( "user_code", userCode, "approve", "true", "scope", "content:read", "_csrf",
                                                    (String) lastContext.get( "csrf" ) ) ), IDP, "device", settings );
        } );
        handler.handle( request( HttpMethod.POST, "token",
                                 Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", issued.get( "device_code" ).asText(),
                                         "client_id", "cli" ) ), IDP, "token", settings );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getScope() ).containsExactly( "content:read" );
        assertThat( grant.getValue().getRestriction() ).as( "the grant carries on what limits the sign-in" )
            .isEqualTo( RoleRestriction.to( PrincipalKey.ofRole( "cms.cm.app" ) ) );
    }

    @Test
    void a_restricted_sign_in_without_scopes_grants_its_own_roles_not_everything()
        throws Exception
    {
        final JsonNode issued =
            body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        final String userCode = issued.get( "user_code" ).asText();
        asUser( ALICE, RoleRestriction.to( RoleKeys.ADMIN_LOGIN ), () -> {
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", userCode ) ), IDP, "device", UNRESTRICTED );
            return handler.handle( request( HttpMethod.POST, "device", Map.of( "user_code", userCode, "approve", "true", "_csrf",
                                                                               (String) lastContext.get( "csrf" ) ) ), IDP, "device",
                                   UNRESTRICTED );
        } );
        handler.handle( request( HttpMethod.POST, "token",
                                 Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", issued.get( "device_code" ).asText(),
                                         "client_id", "cli" ) ), IDP, "token", UNRESTRICTED );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getRestriction() ).isEqualTo( RoleRestriction.to( RoleKeys.ADMIN_LOGIN ) );
    }

    @Test
    void the_consent_page_marks_the_scopes_a_login_of_the_client_already_holds()
        throws Exception
    {
        declared( Scopes.from( Scope.create().id( "content:write" ).includes( Set.of( "content:read" ) ).build(),
                               Scope.create().id( "content:read" ).build(), Scope.create().id( "repo" ).build(),
                               Scope.create().id( "system" ).build(), Scope.create().id( "app" ).build() ) );
        final Map<String, String> ask = Map.of( "client_id", "cli", "scope", "content:write content:read repo system app" );
        final JsonNode first = body( handler.handle( request( HttpMethod.POST, "device/code", ask ), IDP, "device/code", UNRESTRICTED ) );
        approve( first.get( "user_code" ).asText(), "repo" );
        assertThat( shownScopes() ).as( "a first login holds nothing yet" ).containsOnlyKeys( ask.get( "scope" ).split( " " ) )
            .containsValues( false );
        @SuppressWarnings("unchecked") final Set<String> audience = Set.copyOf( (List<String>) lastContextOfConfirm.get( "audience" ) );
        assertThat( audience ).containsExactly( "https://admin.example.com" );

        when( grantService.list( ALICE ) ).thenReturn(
            Grants.from( held( "g1", "cli", audience, "content:write" ), held( "g2", "other", audience, "repo" ),
                         held( "g3", "cli", Set.of( "elsewhere" ), "system" ), held( "g4", "cli", Set.of( "https://admin.example.com/api" ), "app" ) ) );
        final JsonNode second = body( handler.handle( request( HttpMethod.POST, "device/code", ask ), IDP, "device/code", UNRESTRICTED ) );
        approve( second.get( "user_code" ).asText(), "repo" );

        assertThat( shownScopes() ).containsEntry( "content:write", true )
            .containsEntry( "content:read", true )
            .containsEntry( "app", false )
            .containsEntry( "repo", false )
            .containsEntry( "system", false );
    }

    private Map<Object, Object> shownScopes()
    {
        @SuppressWarnings("unchecked") final List<Map<String, Object>> shown = (List<Map<String, Object>>) lastContextOfConfirm.get( "scope" );
        final Map<Object, Object> granted = new LinkedHashMap<>();
        shown.forEach( scope -> granted.put( scope.get( "id" ), scope.get( "granted" ) ) );
        return granted;
    }

    private Grant held( final String id, final String clientId, final Set<String> audience, final String... scope )
    {
        return Grant.create()
            .id( id )
            .subject( ALICE )
            .clientId( clientId )
            .grantedScopes( Set.of( scope ).stream().map( GrantedScope::of ).toList() )
            .audience( audience )
            .restriction( RoleRestriction.none() )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .build();
    }

    @Test
    void revoking_a_refresh_token_ends_its_grant()
        throws Exception
    {
        when( grantService.lookup( argThat( p -> p != null && "refresh-1".equals( p.getRefreshToken() ) && IDP.equals( p.getIdProvider() ) &&
            "cli".equals( p.getClientId() ) ) ) ).thenReturn( Optional.of( held( "grant-1", "cli", Set.of( "api" ), "repo" ) ) );

        final PortalResponse revoked =
            handler.handle( request( HttpMethod.POST, "revoke", Map.of( "token", " refresh-1 ", "client_id", "cli" ) ), IDP, "revoke",
                            UNRESTRICTED );
        assertThat( revoked.getStatus() ).isEqualTo( HttpStatus.OK );
        assertThat( revoked.getBody() ).isNull();
        verify( grantService ).revoke( ALICE, "grant-1" );
    }

    @Test
    void revoking_a_token_that_is_unknown_or_another_clients_answers_the_same_and_ends_nothing()
        throws Exception
    {
        when( grantService.lookup( any() ) ).thenReturn( Optional.empty() );
        for ( final Map<String, String> params : List.of( Map.of( "token", "bad", "client_id", "cli" ),
                                                         Map.of( "token", "refresh-1", "client_id", "other", "token_type_hint", "access_token" ) ) )
        {
            assertThat( handler.handle( request( HttpMethod.POST, "revoke", params ), IDP, "revoke", UNRESTRICTED ).getStatus() ).isEqualTo(
                HttpStatus.OK );
        }
        verify( grantService, never() ).revoke( any(), any() );
    }

    @Test
    void revocation_refuses_a_token_or_client_named_in_the_url()
        throws Exception
    {
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( held( "grant-1", "cli", Set.of( "api" ), "repo" ) ) );
        for ( final String query : List.of( "token=refresh-1", "client_id=cli", "token_type_hint=refresh_token" ) )
        {
            final PortalRequest request = request( HttpMethod.POST, "revoke", Map.of( "token", "refresh-1", "client_id", "cli" ) );
            when( request.getRawRequest().getQueryString() ).thenReturn( query );
            final PortalResponse refused = handler.handle( request, IDP, "revoke", UNRESTRICTED );
            assertThat( refused.getStatus() ).as( query ).isEqualTo( HttpStatus.BAD_REQUEST );
            assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_request" );
        }
        verify( grantService, never() ).revoke( any(), any() );
    }

    @Test
    void revocation_needs_a_token_a_client_and_a_post()
        throws Exception
    {
        for ( final Map<String, String> params : List.of( Map.of( "client_id", "cli" ), Map.of( "token", "refresh-1" ) ) )
        {
            final PortalResponse refused = handler.handle( request( HttpMethod.POST, "revoke", params ), IDP, "revoke", UNRESTRICTED );
            assertThat( refused.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
            assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_request" );
        }
        assertThatThrownBy( () -> handler.handle( request( HttpMethod.GET, "revoke", Map.of( "token", "refresh-1", "client_id", "cli" ) ), IDP,
                                                  "revoke", UNRESTRICTED ) ).isInstanceOf( WebException.class )
            .extracting( e -> ( (WebException) e ).getStatus() )
            .isEqualTo( HttpStatus.METHOD_NOT_ALLOWED );
        verify( grantService, never() ).revoke( any(), any() );
    }

    @Test
    void a_grant_records_the_application_of_each_scope_an_application_defines()
        throws Exception
    {
        final ApplicationKey orders = ApplicationKey.from( "com.example.orders" );
        declared( Scopes.from( Scope.create().id( "cms.read" ).application( ApplicationKey.SYSTEM ).build(),
                               Scope.create().id( "read" ).application( orders ).build() ) );
        final JsonNode issued = body(
            handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli", "scope", "read cms.read" ) ), IDP,
                            "device/code", UNRESTRICTED ) );
        approve( UNRESTRICTED, issued.get( "user_code" ).asText(), "read", "cms.read" );

        handler.handle( request( HttpMethod.POST, "token",
                                 Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", issued.get( "device_code" ).asText(),
                                         "client_id", "cli" ) ), IDP, "token", UNRESTRICTED );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getScope() ).containsExactlyInAnyOrder( "read", "cms.read" );
        assertThat( grant.getValue().getGrantedScopes() ).containsOnly( GrantedScope.of( "read", orders ),
                                                                        GrantedScope.of( "cms.read", ApplicationKey.SYSTEM ) );
    }

    @Test
    void required_scopes_cannot_be_dropped()
        throws Exception
    {
        declared(
            Scopes.from( Scope.create().id( "content:read" ).required( true ).build(),
                     Scope.create().id( "content:write" ).build() ) );
        final VirtualHostIdProvider settings = UNRESTRICTED;
        final JsonNode issued = body( handler.handle(
            request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli", "scope", "content:write content:read" ) ), IDP,
            "device/code", settings ) );
        approve( settings, issued.get( "user_code" ).asText() );
        @SuppressWarnings("unchecked") final List<Map<String, Object>> shown = (List<Map<String, Object>>) lastContextOfConfirm.get( "scope" );
        assertThat( shown ).extracting( s -> s.get( "id" ), s -> s.get( "required" ) )
            .containsExactly( org.assertj.core.groups.Tuple.tuple( "content:write", false ),
                              org.assertj.core.groups.Tuple.tuple( "content:read", true ) );

        handler.handle( request( HttpMethod.POST, "token",
                                 Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", issued.get( "device_code" ).asText(),
                                         "client_id", "cli" ) ), IDP, "token", UNRESTRICTED );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getScope() ).containsExactly( "content:read" );
        assertThat( grant.getValue().getRestriction() ).isEqualTo( RoleRestriction.none() );
    }

    @Test
    void a_scope_is_worded_in_the_language_the_browser_prefers()
        throws Exception
    {
        final ApplicationKey app = ApplicationKey.from( "com.example.orders" );
        declared( Scopes.from( Scope.create()
                                                                      .id( "com.example.orders:orders:read" )
                                                                      .application( app )
                                                                      .title( "Read orders" )
                                                                      .titleI18nKey( "scope.read.title" )
                                                                      .description( "See orders" )
                                                                      .descriptionI18nKey( "scope.read.missing" )
                                                                      .build() ) );
        final MessageBundle bundle = mock( MessageBundle.class );
        when( bundle.localize( "scope.read.title" ) ).thenReturn( "Les ordrer" );
        when( localeService.getBundle( org.mockito.ArgumentMatchers.eq( app ), any() ) ).thenReturn( bundle );

        final JsonNode issued = body( handler.handle(
            request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli", "scope", "com.example.orders:orders:read" ) ), IDP,
            "device/code", UNRESTRICTED ) );
        approve( UNRESTRICTED, issued.get( "user_code" ).asText(), "com.example.orders:orders:read" );

        @SuppressWarnings("unchecked") final List<Map<String, Object>> shown = (List<Map<String, Object>>) lastContextOfConfirm.get( "scope" );
        assertThat( shown.getFirst() ).containsEntry( "title", "Les ordrer" )
            .as( "a phrase the application lacks leaves the descriptor's text" )
            .containsEntry( "description", "See orders" );
    }

    @Test
    void a_scope_of_xp_is_worded_by_the_system_application()
        throws Exception
    {
        declared( XpScopes.all() );
        final MessageBundle bundle = mock( MessageBundle.class );
        when( bundle.localize( "system.scope.cms.read.title" ) ).thenReturn( "Les innhold" );
        when( localeService.getBundle( eq( ApplicationKey.SYSTEM ), any() ) ).thenReturn( bundle );

        final JsonNode issued = body( handler.handle(
            request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli", "scope", "cms.read" ) ), IDP, "device/code",
            UNRESTRICTED ) );
        approve( UNRESTRICTED, issued.get( "user_code" ).asText(), "cms.read" );

        @SuppressWarnings("unchecked") final List<Map<String, Object>> shown = (List<Map<String, Object>>) lastContextOfConfirm.get( "scope" );
        assertThat( shown.getFirst() ).containsEntry( "id", "cms.read" )
            .containsEntry( "title", "Les innhold" )
            .as( "a phrase the language lacks leaves the English text" )
            .containsEntry( "description", "Read content and projects" );
    }

    @Test
    void dropping_every_scope_denies_the_request()
        throws Exception
    {
        final VirtualHostIdProvider settings = withScopes( Map.of( "content:read", PrincipalKeys.from( "role:cms.cm.app" ) ) );
        final JsonNode issued = body( handler.handle(
            request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli", "scope", "content:read" ) ), IDP, "device/code",
            settings ) );
        approve( settings, issued.get( "user_code" ).asText() );
        assertThat( lastContext ).as( "a token with no permission is no token" ).containsEntry( "approved", false );
        final PortalResponse denied = handler.handle( request( HttpMethod.POST, "token",
                                                               Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                       issued.get( "device_code" ).asText(), "client_id", "cli" ) ), IDP,
                                                      "token", UNRESTRICTED );
        assertThat( body( denied ).get( "error" ).asText() ).isEqualTo( "access_denied" );
        verify( grantService, never() ).create( any() );
    }

    @Test
    void a_stored_client_without_a_scope_list_may_ask_for_none_and_gets_full_membership()
        throws Exception
    {
        final VirtualHostIdProvider settings = withScopes( Map.of( "content:read", PrincipalKeys.from( "role:cms.cm.app" ) ) );
        registered( cli() );
        final JsonNode issued =
            body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", settings ) );
        approve( settings, issued.get( "user_code" ).asText() );
        assertThat( lastContextOfConfirm ).containsEntry( "unrestricted", true );
        assertThat( scopeIds( lastContextOfConfirm ) ).isEmpty();
        final JsonNode token = body( handler.handle( request( HttpMethod.POST, "token",
                                                              Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                      issued.get( "device_code" ).asText(), "client_id", "cli" ) ), IDP, "token",
                                                     UNRESTRICTED ) );
        assertThat( token.has( "scope" ) ).isFalse();
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getScope() ).isEmpty();
        assertThat( grant.getValue().getRestriction() ).isEqualTo( RoleRestriction.none() );
    }

    private static VirtualHost mapping( final String host, final String source, final Set<String> audience )
    {
        return new VirtualHostMapping( "m", host, source, "/", VirtualHostIdProvidersMapping.create().build(), 0, Map.of(),
                                       DispatchConstants.WEB_CONNECTOR, PrincipalKeys.empty(), audience );
    }

    @Test
    void a_request_for_scopes_is_denied_once_the_id_provider_has_none()
        throws Exception
    {
        final VirtualHostIdProvider settings = withScopes( Map.of( "content:read", PrincipalKeys.from( "role:cms.cm.app" ) ) );
        final JsonNode issued = body( handler.handle(
            request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli", "scope", "content:read" ) ), IDP, "device/code",
            settings ) );
        declared( Scopes.empty() );

        approve( settings, issued.get( "user_code" ).asText(), "content:read" );

        assertThat( lastContext ).as( "the page showed a choice that no longer exists" ).containsEntry( "approved", false );
        final JsonNode token = body( handler.handle( request( HttpMethod.POST, "token",
                                                              Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                      issued.get( "device_code" ).asText(), "client_id", "cli" ) ), IDP, "token",
                                                     UNRESTRICTED ) );
        assertThat( token.get( "error" ).asText() ).isEqualTo( "access_denied" );
        verify( grantService, never() ).create( any() );
    }

    private static VirtualHost mappingServing( final String name, final String host, final Set<String> audience, final String... flows )
    {
        final VirtualHostIdProvidersMapping.Builder idProviders = VirtualHostIdProvidersMapping.create();
        idProviders.addIdProviderWithSettings( IDP, VirtualHostIdProvider.create().flows( Set.of( flows ) ).build() );
        return new VirtualHostMapping( name, host, "/", "/", idProviders.build(), 0, Map.of(), DispatchConstants.WEB_CONNECTOR,
                                       PrincipalKeys.empty(), audience );
    }

    private static VirtualHost issuing( final String host, final String... issuesFor )
    {
        final VirtualHostIdProvidersMapping.Builder idProviders = VirtualHostIdProvidersMapping.create();
        idProviders.addIdProviderWithSettings( IDP, VirtualHostIdProvider.create().allFlows().issuesFor( Set.of( issuesFor ) ).build() );
        return new VirtualHostMapping( "issuing", host, "/", "/", idProviders.build(), 0, Map.of(), DispatchConstants.WEB_CONNECTOR,
                                       PrincipalKeys.empty(), Set.of() );
    }

    private PortalResponse deviceCode( final VirtualHost issuing, final String resource )
        throws Exception
    {
        clearInvocations( scopeService );
        final PortalRequest request = request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) );
        request.setVirtualHost( issuing );
        request.getParams().put( "resource", resource );
        return handler.handle( request, IDP, "device/code", UNRESTRICTED );
    }

    @Test
    void a_url_that_a_nested_mapping_declares_reaches_that_mapping_only_where_it_is_listed()
        throws Exception
    {
        final VirtualHost nested = mappingServing( "nested", "admin.example.com", Set.of( "https://admin.example.com/api" ), "autologin" );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( nested ) );
        @SuppressWarnings("unchecked") final ArgumentCaptor<Iterable<VirtualHost>> mappings = ArgumentCaptor.forClass( Iterable.class );

        deviceCode( issuing( "admin.example.com" ), "https://admin.example.com/other" );
        verify( scopeService ).getScopes( mappings.capture(), anyBoolean() );
        assertThat( mappings.getValue() ).as( "a URL below the issuing mapping is the mapping itself" )
            .extracting( VirtualHost::getName )
            .containsExactly( "issuing" );

        final PortalResponse refused = deviceCode( issuing( "admin.example.com" ), "https://admin.example.com/api" );
        assertThat( body( refused ).get( "error" ).asText() ).as( "another mapping declares the URL, and it is not listed" )
            .isEqualTo( "invalid_target" );

        deviceCode( issuing( "admin.example.com", "https://admin.example.com/api" ), "https://admin.example.com/api" );
        verify( scopeService ).getScopes( mappings.capture(), anyBoolean() );
        assertThat( mappings.getValue() ).extracting( VirtualHost::getName ).containsExactly( "nested" );
    }

    @Test
    void the_scopes_offered_are_those_of_the_mappings_that_would_accept_the_token()
        throws Exception
    {
        final VirtualHost api = mappingServing( "api", "api.example.com", Set.of( "api" ), "autologin" );
        final VirtualHost other = mappingServing( "other", "other.example.com", Set.of( "other" ), "autologin" );
        final VirtualHost noTokens = mappingServing( "login", "login.example.com", Set.of( "api" ), "login" );
        final VirtualHost open = mappingServing( "open", "open.example.com", Set.of(), "autologin" );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( api, other, noTokens, open ) );
        @SuppressWarnings("unchecked") final ArgumentCaptor<Iterable<VirtualHost>> mappings = ArgumentCaptor.forClass( Iterable.class );

        deviceCode( issuing( "admin.example.com", "api" ), "api" );
        verify( scopeService ).getScopes( mappings.capture(), org.mockito.ArgumentMatchers.anyBoolean() );
        assertThat( mappings.getValue() ).extracting( VirtualHost::getName ).containsExactly( "api" );

        assertThat( body( deviceCode( issuing( "admin.example.com", "api" ), "https://other.example.com/api/x" ) ).get( "error" )
                        .asText() ).as( "no mapping is found by its URL" ).isEqualTo( "invalid_target" );
        assertThat( body( deviceCode( issuing( "admin.example.com", "api" ), "other" ) ).get( "error" ).asText() ).as(
            "an audience of another mapping that is not listed" ).isEqualTo( "invalid_target" );

        org.mockito.Mockito.clearInvocations( scopeService );
        final PortalRequest unnamed = request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) );
        unnamed.setVirtualHost( open );
        unnamed.setHost( "open.example.com" );
        handler.handle( unnamed, IDP, "device/code", UNRESTRICTED );
        verify( scopeService ).getScopes( mappings.capture(), org.mockito.ArgumentMatchers.anyBoolean() );
        assertThat( mappings.getValue() ).as( "a token asked for without a resource is for the mapping the request came to" )
            .extracting( VirtualHost::getName )
            .containsExactly( "open" );
    }

    private @Nullable Boolean managementByDefault( final @Nullable String resource )
        throws Exception
    {
        org.mockito.Mockito.clearInvocations( scopeService );
        final PortalRequest request = request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) );
        request.setVirtualHost( mappingServing( "web", "shop.example.com", Set.of(), "autologin", "device" ) );
        request.setScheme( "https" );
        request.setHost( "shop.example.com" );
        request.setPort( 443 );
        if ( resource != null )
        {
            request.getParams().put( "resource", resource );
        }
        if ( body( handler.handle( request, IDP, "device/code", UNRESTRICTED ) ).has( "error" ) )
        {
            return null;
        }
        final ArgumentCaptor<Boolean> management = ArgumentCaptor.forClass( Boolean.class );
        verify( scopeService ).getScopes( any(), management.capture() );
        return management.getValue();
    }

    @Test
    void the_management_endpoint_is_issued_for_by_default_only_while_virtual_hosts_are_off()
        throws Exception
    {
        when( virtualHostService.isEnabled() ).thenReturn( false );

        assertThat( managementByDefault( null ) ).as( "no resource: the mapping the request came to" ).isFalse();
        assertThat( managementByDefault( "http://shop.example.com:4848" ) ).as( "the host of the request on another port" ).isTrue();
        assertThat( managementByDefault( "https://shop.example.com/api/com.example.orders:orders" ) ).as( "a URL of the web endpoint" )
            .isFalse();
        assertThat( managementByDefault( "https://shop.example.com" ) ).isFalse();
        assertThat( managementByDefault( "http://other.example.com:4848" ) ).as( "another host" ).isNull();

        when( virtualHostService.isEnabled() ).thenReturn( true );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of() );
        assertThat( managementByDefault( "http://shop.example.com:4848" ) ).as( "with virtual hosts on, a mapping declares the audience" )
            .isNull();
    }

    private @Nullable Boolean listedManagement( final String resource )
        throws Exception
    {
        if ( body( deviceCode( issuing( "admin.example.com", "http://localhost:4848", "management" ), resource ) ).has( "error" ) )
        {
            return null;
        }
        final ArgumentCaptor<Boolean> management = ArgumentCaptor.forClass( Boolean.class );
        verify( scopeService ).getScopes( any(), management.capture() );
        return management.getValue();
    }

    @Test
    void a_listed_url_is_the_management_endpoint_while_that_endpoint_has_no_mapping()
        throws Exception
    {
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( mapping( "api.example.com", "/", Set.of( "api" ) ) ) );

        assertThat( listedManagement( "http://localhost:4848" ) ).isTrue();
        assertThat( listedManagement( "http://localhost:4849" ) ).as( "a URL that is not listed" ).isNull();
        assertThat( listedManagement( "management" ) ).as( "a listed name that no mapping declares" ).isNull();

        final VirtualHost mgmt = new VirtualHostMapping( "mgmt", "mgmt.example.com", "/", "/", VirtualHostIdProvidersMapping.create().build(), 0,
                                                         Map.of(), DispatchConstants.MANAGEMENT_CONNECTOR );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( mgmt ) );
        assertThat( listedManagement( "http://localhost:4848" ) ).as( "the management endpoint has a mapping" ).isNull();

        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of() );
        final PortalRequest other = request( IdProviderKey.from( "other" ), HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) );
        other.setVirtualHost( issuing( "admin.example.com", "http://localhost:4848" ) );
        other.getParams().put( "resource", "http://localhost:4848" );
        assertThat( body( handler.handle( other, IdProviderKey.from( "other" ), "device/code", UNRESTRICTED ) ).get( "error" ).asText() ).as(
            "only the system id provider" ).isEqualTo( "invalid_target" );
    }

    @Test
    void a_resource_is_a_url_of_the_issuing_mapping_or_a_listed_audience()
        throws Exception
    {
        final VirtualHost api = mapping( "api.example.com", "/", Set.of( "api", "https://api.example.com" ) );
        final VirtualHost mgmt = new VirtualHostMapping( "mgmt", "mgmt.example.com", "/", "/", VirtualHostIdProvidersMapping.create().build(), 0,
                                                         Map.of(), DispatchConstants.MANAGEMENT_CONNECTOR, PrincipalKeys.empty(),
                                                         Set.of( "management" ) );
        final VirtualHost status = new VirtualHostMapping( "status", "status.example.com", "/", "/",
                                                           VirtualHostIdProvidersMapping.create().build(), 0, Map.of(),
                                                           DispatchConstants.STATISTICS_CONNECTOR, PrincipalKeys.empty(), Set.of( "status" ) );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( api, mgmt, status ) );
        final VirtualHost issuing = issuing( "admin.example.com", "api", "management", "status" );

        for ( String unknown : List.of( "other", "xp", "https://api.example.com", "https://mgmt.example.com", "ftp://admin.example.com",
                                        "https://admin.example.com.evil.org", "https://elsewhere.org", "status" ) )
        {
            final PortalResponse refused = deviceCode( issuing, unknown );
            assertThat( body( refused ).get( "error" ).asText() ).as( unknown ).isEqualTo( "invalid_target" );
            assertThat( body( refused ).get( "error_description" ).asText() ).contains( unknown );
        }

        final PortalRequest several = request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) );
        several.setVirtualHost( issuing );
        several.getParams().put( "resource", "api" );
        several.getParams().put( "resource", "management" );
        several.getParams().put( "resource", "https://admin.example.com/api/mcp" );
        several.getParams().put( "resource", "https://admin.example.com" );
        final JsonNode issued = body( handler.handle( several, IDP, "device/code", UNRESTRICTED ) );
        asAlice( () -> {
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", issued.get( "user_code" ).asText() ) ), IDP, "device",
                            UNRESTRICTED );
            @SuppressWarnings("unchecked") final List<String> audience = (List<String>) lastContext.get( "audience" );
            assertThat( audience ).as( "a resource is kept as asked" )
                .containsExactlyInAnyOrder( "api", "management", "https://admin.example.com/api/mcp", "https://admin.example.com" );
            return null;
        } );
    }

    @Test
    void the_mapping_the_request_came_through_is_a_resource_where_nothing_is_configured()
        throws Exception
    {
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of() );
        final PortalRequest request = request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) );
        request.setVirtualHost( mapping( "admin.example.com", "/", Set.of() ) );
        request.getParams().put( "resource", "https://admin.example.com/api/mcp" );

        final PortalResponse issued = handler.handle( request, IDP, "device/code", UNRESTRICTED );

        assertThat( issued.getStatus() ).isEqualTo( HttpStatus.OK );
    }

    @Test
    void naming_no_resource_gets_the_mapping_the_request_came_through()
        throws Exception
    {
        final PortalRequest outside = request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) );
        final JsonNode issuedOutside = body( handler.handle( outside, IDP, "device/code", UNRESTRICTED ) );

        final PortalRequest viaMapping = request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) );
        viaMapping.setVirtualHost( mapping( "admin.example.com", "/admin", Set.of() ) );
        viaMapping.setPort( 443 );
        final JsonNode issuedViaMapping = body( handler.handle( viaMapping, IDP, "device/code", UNRESTRICTED ) );

        final PortalRequest viaConfigured = request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) );
        viaConfigured.setVirtualHost( mapping( "admin.example.com", "/", Set.of( "management", "ops" ) ) );
        final JsonNode issuedViaConfigured = body( handler.handle( viaConfigured, IDP, "device/code", UNRESTRICTED ) );

        asAlice( () -> {
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", issuedOutside.get( "user_code" ).asText() ) ), IDP,
                            "device", UNRESTRICTED );
            assertThat( lastContext ).containsEntry( "audience", List.of( "https://admin.example.com" ) );
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", issuedViaMapping.get( "user_code" ).asText() ) ), IDP,
                            "device", UNRESTRICTED );
            @SuppressWarnings("unchecked") final List<String> own = (List<String>) lastContext.get( "audience" );
            assertThat( own ).containsExactly( "https://admin.example.com/admin" );
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", issuedViaConfigured.get( "user_code" ).asText() ) ), IDP,
                            "device", UNRESTRICTED );
            @SuppressWarnings("unchecked") final List<String> configured = (List<String>) lastContext.get( "audience" );
            assertThat( configured ).containsExactlyInAnyOrder( "management", "ops" );
            return null;
        } );

        final PortalRequest withoutMapping = request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) );
        withoutMapping.setVirtualHost( null );
        assertThat( body( handler.handle( withoutMapping, IDP, "device/code", UNRESTRICTED ) ).get( "error" ).asText() ).isEqualTo(
            "invalid_target" );
    }

    private Client registered( final Client.Builder client )
    {
        final Client built = client.idProvider( IDP ).build();
        when( securityService.getClient( IDP, built.getId() ) ).thenReturn( Optional.of( built ) );
        return built;
    }

    private Client selfRegistered( final Client.Builder client )
    {
        final Client built = client.id( "eyJhbGciOiJIUzI1NiJ9.self.registered" ).idProvider( IDP ).build();
        when( accessTokenService.isSelfRegisteredClientId( built.getId() ) ).thenReturn( true );
        when( accessTokenService.getRegisteredClient( IDP, built.getId() ) ).thenReturn( Optional.of( built ) );
        return built;
    }

    private static Client.Builder cli()
    {
        return Client.create().id( "cli" ).grantTypes( List.of( GrantTypes.DEVICE_CODE, GrantTypes.REFRESH_TOKEN ) );
    }

    @Test
    void a_registered_clients_record_supplies_the_name_and_links_the_page_shows()
        throws Exception
    {
        registered( cli().displayName( "Enonic CLI" ).uri( "https://enonic.com/cli" ).policyUri( "https://enonic.com/privacy" ) );
        final JsonNode issued =
            body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", UNRESTRICTED ) );

        approve( issued.get( "user_code" ).asText() );

        assertThat( lastContextOfConfirm ).containsEntry( "clientId", "cli" );
        @SuppressWarnings("unchecked") final Map<String, Object> client = (Map<String, Object>) lastContextOfConfirm.get( "client" );
        assertThat( client ).containsEntry( "id", "cli" )
            .containsEntry( "displayName", "Enonic CLI" )
            .containsEntry( "uri", "https://enonic.com/cli" )
            .containsEntry( "policyUri", "https://enonic.com/privacy" )
            .doesNotContainKey( "logoUri" )
            .containsEntry( "registered", true );
    }

    @Test
    void an_unknown_client_is_refused_at_every_step()
        throws Exception
    {
        final String stranger = "stranger";

        PortalResponse refused =
            handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", stranger ) ), IDP, "device/code", UNRESTRICTED );
        assertThat( refused.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_client" );
        assertThat( body( refused ).get( "error_description" ).asText() ).startsWith( "Unknown client" );

        final Map<String, String> authorize = authorizeParams( "http://127.0.0.1:7/cb" );
        authorize.put( "client_id", stranger );
        refused = handler.handle( request( HttpMethod.GET, "authorize", authorize ), IDP, "authorize", UNRESTRICTED );
        assertThat( refused.getStatus() ).as( "not redirected, even to a loopback address" ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_client" );

        refused = handler.handle( request( HttpMethod.POST, "token", Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code", "c",
                                                                             "client_id", stranger, "redirect_uri", "http://127.0.0.1:7/cb",
                                                                             "code_verifier", VERIFIER ) ), IDP, "token", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_client" );

        refused = handler.handle( request( HttpMethod.POST, "token", Map.of( "grant_type", OAuthHandler.REFRESH_TOKEN_GRANT, "refresh_token", "r",
                                                                             "client_id", stranger ) ), IDP, "token", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_client" );
        verifyNoInteractions( grantService );
    }

    @Test
    void the_default_cli_client_is_known_on_every_id_provider_unless_one_registers_its_own()
        throws Exception
    {
        for ( IdProviderKey idProvider : List.of( IDP, IdProviderKey.from( "corporate-oidc" ) ) )
        {
            final PortalResponse issued = handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "enonic-cli" ) ),
                                                          idProvider, "device/code", UNRESTRICTED );
            assertThat( issued.getStatus() ).as( "%s", idProvider ).isEqualTo( HttpStatus.OK );
        }
        final Map<String, String> authorize = authorizeParams( "http://127.0.0.1:7/cb" );
        authorize.put( "client_id", "enonic-cli" );
        assertThat( handler.handle( request( HttpMethod.GET, "authorize", authorize ), IDP, "authorize", UNRESTRICTED ).getStatus() )
            .as( "the code flow too" ).isEqualTo( HttpStatus.UNAUTHORIZED );

        final JsonNode issued = body(
            handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "enonic-cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        approve( issued.get( "user_code" ).asText() );
        @SuppressWarnings("unchecked") final Map<String, Object> client = (Map<String, Object>) lastContextOfConfirm.get( "client" );
        assertThat( client ).containsEntry( "displayName", "Enonic CLI" ).containsEntry( "registered", true );

        registered( Client.create().id( "enonic-cli" ).grantTypes( List.of( GrantTypes.DEVICE_CODE ) ).enabled( false ) );
        final PortalResponse refused =
            handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "enonic-cli" ) ), IDP, "device/code", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).as( "the id provider's own registration overrides XP's" ).isEqualTo( "unauthorized_client" );
    }

    @Test
    void without_the_default_cli_client_the_cli_is_known_only_where_registered()
        throws Exception
    {
        System.setProperty( OAuthHandler.DEFAULT_CLI_CLIENT_PROPERTY, "false" );
        try
        {
            final OAuthHandler strict =
                new OAuthHandler( grantService, accessTokenService, securityService, scopeService, localeService, virtualHostService, idProviderControllerService,
                                  new InMemorySharedMapService(), Clock.systemUTC() );
            final PortalResponse refused =
                strict.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "enonic-cli" ) ), IDP, "device/code", UNRESTRICTED );
            assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_client" );

            registered( Client.create().id( "enonic-cli" ).grantTypes( List.of( GrantTypes.DEVICE_CODE ) ) );
            final PortalResponse issued =
                strict.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "enonic-cli" ) ), IDP, "device/code", UNRESTRICTED );
            assertThat( issued.getStatus() ).isEqualTo( HttpStatus.OK );
        }
        finally
        {
            System.clearProperty( OAuthHandler.DEFAULT_CLI_CLIENT_PROPERTY );
        }
    }

    @Test
    void a_device_code_of_a_client_removed_since_cannot_be_approved()
        throws Exception
    {
        final Client client = registered( cli() );
        final JsonNode issued =
            body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        when( securityService.getClient( IDP, client.getId() ) ).thenReturn( Optional.empty() );

        asUser( ALICE, () -> {
            handler.handle( request( HttpMethod.GET, "device", Map.of( "user_code", issued.get( "user_code" ).asText() ) ), IDP, "device",
                            UNRESTRICTED );
            return null;
        } );
        assertThat( lastContext ).containsEntry( "action", "enter" ).containsEntry( "error", OAuthConsentContext.INVALID_CODE );

        final PortalResponse refused = handler.handle( request( HttpMethod.POST, "token",
                                                                Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                        issued.get( "device_code" ).asText(), "client_id", "cli" ) ),
                                                       IDP, "token", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isIn( "invalid_client", "authorization_pending" );
    }

    @Test
    void a_self_registered_client_is_shown_as_naming_itself()
        throws Exception
    {
        final Client registered = cli().id( "eyJhbGciOiJIUzI1NiJ9.x.y" ).displayName( "Claude" ).idProvider( IDP ).build();
        when( accessTokenService.isSelfRegisteredClientId( registered.getId() ) ).thenReturn( true );
        when( accessTokenService.getRegisteredClient( IDP, registered.getId() ) ).thenReturn( Optional.of( registered ) );
        final JsonNode issued = body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", registered.getId() ) ), IDP,
                                                      "device/code", UNRESTRICTED ) );

        approve( issued.get( "user_code" ).asText() );

        @SuppressWarnings("unchecked") final Map<String, Object> client = (Map<String, Object>) lastContextOfConfirm.get( "client" );
        assertThat( client ).containsEntry( "displayName", "Claude" )
            .as( "the name is the client's own claim, not the administrators'" )
            .containsEntry( "registered", false );
    }

    @Test
    void a_disabled_or_unentitled_client_is_refused_at_every_step()
        throws Exception
    {
        registered( cli().enabled( false ) );
        PortalResponse refused =
            handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", UNRESTRICTED );
        assertThat( refused.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "unauthorized_client" );
        assertThat( body( refused ).get( "error_description" ).asText() ).contains( "disabled" );

        refused = handler.handle( request( HttpMethod.POST, "token", Map.of( "grant_type", OAuthHandler.REFRESH_TOKEN_GRANT,
                                                                             "refresh_token", "r", "client_id", "cli" ) ), IDP, "token",
                                  UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "unauthorized_client" );
        verify( grantService, Mockito.never() ).redeem( any() );

        registered( Client.create().id( "cli" ).grantTypes( List.of( GrantTypes.REFRESH_TOKEN ) ) );
        refused = handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "unauthorized_client" );
        assertThat( body( refused ).get( "error_description" ).asText() ).contains( GrantTypes.DEVICE_CODE );
    }

    @Test
    void a_self_registered_id_whose_registration_ran_out_names_no_client()
        throws Exception
    {
        final String ranOut = "eyJhbGciOiJIUzI1NiJ9.x.y";
        when( accessTokenService.isSelfRegisteredClientId( ranOut ) ).thenReturn( true );
        when( accessTokenService.getRegisteredClient( IDP, ranOut ) ).thenReturn( Optional.empty() );

        PortalResponse refused =
            handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", ranOut ) ), IDP, "device/code", UNRESTRICTED );
        assertThat( refused.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_client" );
        assertThat( body( refused ).get( "error_description" ).asText() ).contains( "register again" );

        final Map<String, String> authorize = authorizeParams( "http://127.0.0.1:7/cb" );
        authorize.put( "client_id", ranOut );
        refused = handler.handle( request( HttpMethod.GET, "authorize", authorize ), IDP, "authorize", UNRESTRICTED );
        assertThat( refused.getStatus() ).as( "no redirect to a client nobody vouches for" ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_client" );

        refused = handler.handle( request( HttpMethod.POST, "token", Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code", "c",
                                                                             "client_id", ranOut, "redirect_uri", "http://127.0.0.1:7/cb",
                                                                             "code_verifier", VERIFIER ) ), IDP, "token", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_client" );

        refused = handler.handle( request( HttpMethod.POST, "token", Map.of( "grant_type", OAuthHandler.REFRESH_TOKEN_GRANT, "refresh_token", "r",
                                                                             "client_id", ranOut ) ), IDP, "token", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_client" );
        verifyNoInteractions( grantService );
        verify( securityService, never() ).getClient( IDP, ranOut );
    }

    @Test
    void a_self_registered_client_must_ask_for_scopes_once_there_are_any()
        throws Exception
    {
        final VirtualHostIdProvider settings = withScopes( Map.of( "content:read", PrincipalKeys.from( "role:cms.cm.app" ) ) );
        final Client registered = cli().id( "eyJhbGciOiJIUzI1NiJ9.x.y" ).idProvider( IDP ).build();
        when( accessTokenService.isSelfRegisteredClientId( registered.getId() ) ).thenReturn( true );
        when( accessTokenService.getRegisteredClient( IDP, registered.getId() ) ).thenReturn( Optional.of( registered ) );

        final PortalResponse refused = handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", registered.getId() ) ),
                                                       IDP, "device/code", settings );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_scope" );
        assertThat( body( refused ).get( "error_description" ).asText() ).startsWith( "scope is required" );

        final JsonNode issued = body( handler.handle(
            request( HttpMethod.POST, "device/code", Map.of( "client_id", registered.getId(), "scope", "content:read" ) ), IDP, "device/code",
            settings ) );
        assertThat( issued.has( "user_code" ) ).isTrue();
    }

    @Test
    void a_registration_that_runs_out_after_approval_gets_no_grant()
        throws Exception
    {
        final Client registered = cli().id( "eyJhbGciOiJIUzI1NiJ9.x.y" ).idProvider( IDP ).build();
        when( accessTokenService.isSelfRegisteredClientId( registered.getId() ) ).thenReturn( true );
        when( accessTokenService.getRegisteredClient( IDP, registered.getId() ) ).thenReturn( Optional.of( registered ) );
        final JsonNode issued = body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", registered.getId() ) ), IDP,
                                                      "device/code", UNRESTRICTED ) );
        approve( issued.get( "user_code" ).asText() );
        when( accessTokenService.getRegisteredClient( IDP, registered.getId() ) ).thenReturn( Optional.empty() );

        final PortalResponse refused = handler.handle( request( HttpMethod.POST, "token",
                                                                Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                        issued.get( "device_code" ).asText(), "client_id", registered.getId() ) ),
                                                       IDP, "token", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_client" );
        verify( grantService, never() ).create( any() );
    }

    @Test
    void a_client_disabled_after_approval_gets_no_grant()
        throws Exception
    {
        registered( cli() );
        final JsonNode issued =
            body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        approve( issued.get( "user_code" ).asText() );
        registered( cli().enabled( false ) );

        final PortalResponse refused = handler.handle( request( HttpMethod.POST, "token",
                                                                Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                        issued.get( "device_code" ).asText(), "client_id", "cli" ) ), IDP,
                                                       "token", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "unauthorized_client" );
        verify( grantService, Mockito.never() ).create( any() );
    }

    @Test
    void a_client_given_a_scope_list_after_approval_gets_no_grant()
        throws Exception
    {
        registered( cli() );
        final JsonNode issued =
            body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        approve( issued.get( "user_code" ).asText() );
        registered( cli().scope( Set.of( "content:read" ) ) );

        final PortalResponse refused = handler.handle( request( HttpMethod.POST, "token",
                                                                Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code",
                                                                        issued.get( "device_code" ).asText(), "client_id", "cli" ) ), IDP,
                                                       "token", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
        verify( grantService, Mockito.never() ).create( any() );
    }

    @Test
    void a_refresh_beyond_the_clients_scope_list_ends_the_grant()
        throws Exception
    {
        final Grant grant = Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "cli" )
            .grantedScopes( Set.of( "content:read" ).stream().map( GrantedScope::of ).toList() )
            .audience( Set.of( "api" ) )
            .restriction( RoleRestriction.none() )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .build();
        when( grantService.lookup( any() ) ).thenReturn( Optional.of( grant ) );
        when( grantService.redeem( any() ) ).thenReturn( Optional.of( new GrantWithRefreshToken( grant, "refresh-2" ) ) );
        registered( cli().scope( Set.of( "content:write" ) ) );

        final PortalResponse refused = handler.handle(
            request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" ) ),
            IDP, "token", UNRESTRICTED );
        assertThat( refused.getStatus() ).isEqualTo( HttpStatus.BAD_REQUEST );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
        verify( grantService ).revoke( ALICE, "grant-1" );
        verify( accessTokenService, Mockito.never() ).issue( any() );
        verify( grantService, never() ).redeem( any() );

        registered( cli().scope( Set.of( "content:read", "content:write" ) ) );
        final PortalResponse ok = handler.handle(
            request( HttpMethod.POST, "token", Map.of( "grant_type", "refresh_token", "refresh_token", "refresh-1", "client_id", "cli" ) ),
            IDP, "token", UNRESTRICTED );
        assertThat( ok.getStatus() ).isEqualTo( HttpStatus.OK );
    }

    @Test
    void a_clients_scope_list_caps_and_defaults_what_it_asks_for()
        throws Exception
    {
        withScopes( Map.of( "content:read", PrincipalKeys.from( "role:cms.cm.app" ), "content:write", PrincipalKeys.from( "role:cms.cm.app" ),
                            "admin", PrincipalKeys.from( "role:system.admin" ) ) );
        final VirtualHost api = mock( VirtualHost.class );
        when( api.getAudience() ).thenReturn( Set.of( "api" ) );
        when( api.getConnector() ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( api ) );
        registered( cli().scope( List.of( "content:read", "content:write" ) ) );

        final PortalRequest beyondScope = request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli", "scope", "content:read admin" ) );
        PortalResponse refused = handler.handle( beyondScope, IDP, "device/code", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_scope" );
        assertThat( body( refused ).get( "error_description" ).asText() ).contains( "beyond the client's" );

        final JsonNode defaults =
            body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        approve( defaults.get( "user_code" ).asText(), "content:read", "content:write" );
        assertThat( scopeIds( lastContextOfConfirm ) ).as( "nothing asked: the client's list" ).containsExactly( "content:read", "content:write" );
        assertThat( lastContextOfConfirm ).containsEntry( "audience", List.of( "https://admin.example.com" ) );

        final PortalRequest subset = request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli", "scope", "content:read" ) );
        subset.setVirtualHost( issuing( "admin.example.com", "api" ) );
        subset.getParams().put( "resource", "api" );
        final JsonNode issued = body( handler.handle( subset, IDP, "device/code", UNRESTRICTED ) );
        approve( issued.get( "user_code" ).asText(), "content:read" );
        assertThat( scopeIds( lastContextOfConfirm ) ).containsExactly( "content:read" );
    }

    @Test
    void a_clients_lifetime_reaches_its_grant()
        throws Exception
    {
        registered( cli().grantTtl( Duration.ofDays( 7 ) ) );
        final PortalRequest forXp = request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) );
        forXp.getParams().put( "resource", "https://admin.example.com" );
        final JsonNode issued = body( handler.handle( forXp, IDP, "device/code", UNRESTRICTED ) );
        approve( issued.get( "user_code" ).asText() );
        assertThat( lastContextOfConfirm ).containsEntry( "audience", List.of( "https://admin.example.com" ) );

        handler.handle( request( HttpMethod.POST, "token",
                                 Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", issued.get( "device_code" ).asText(),
                                         "client_id", "cli" ) ), IDP, "token", UNRESTRICTED );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getTtl() ).isEqualTo( Duration.ofDays( 7 ) );
        assertThat( grant.getValue().getAudience() ).containsExactly( "https://admin.example.com" );
    }

    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";

    private static String challenge( final String verifier )
    {
        final MessageDigest digest = MessageDigests.sha256();
        digest.update( verifier.getBytes( StandardCharsets.US_ASCII ) );
        return Base64.getUrlEncoder().withoutPadding().encodeToString( digest.digest() );
    }

    private static Map<String, String> authorizeParams( final String redirectUri )
    {
        final Map<String, String> params = new HashMap<>();
        params.put( "response_type", "code" );
        params.put( "client_id", "cli" );
        params.put( "redirect_uri", redirectUri );
        params.put( "code_challenge", challenge( VERIFIER ) );
        params.put( "code_challenge_method", "S256" );
        params.put( "state", "xyz" );
        return params;
    }

    private static Map<String, String> query( final PortalResponse redirect )
    {
        assertThat( redirect.getStatus() ).isEqualTo( HttpStatus.FOUND );
        final String location = redirect.getHeaders().get( "Location" );
        final Map<String, String> query = new LinkedHashMap<>();
        for ( String pair : location.substring( location.indexOf( '?' ) + 1 ).split( "&" ) )
        {
            final int eq = pair.indexOf( '=' );
            query.put( URLDecoder.decode( pair.substring( 0, eq ), StandardCharsets.UTF_8 ),
                       URLDecoder.decode( pair.substring( eq + 1 ), StandardCharsets.UTF_8 ) );
        }
        return query;
    }

    @Test
    void a_code_request_for_scopes_is_denied_once_the_id_provider_has_none()
    {
        withScopes( Map.of( "content:read", PrincipalKeys.from( "role:cms.cm.app" ) ) );
        final Map<String, String> params = authorizeParams( "http://127.0.0.1:51234/callback" );
        params.put( "scope", "content:read" );

        final PortalResponse back = asAlice( () -> {
            handler.handle( request( HttpMethod.GET, "authorize", params ), IDP, "authorize", UNRESTRICTED );
            declared( Scopes.empty() );
            final PortalRequest decision = request( HttpMethod.POST, "authorize",
                                                    Map.of( "request", (String) lastContext.get( "requestId" ), "approve", "true", "_csrf",
                                                            (String) lastContext.get( "csrf" ), "scope", "content:read" ) );
            return handler.handle( decision, IDP, "authorize", UNRESTRICTED );
        } );

        assertThat( query( back ) ).containsEntry( "error", "access_denied" ).containsEntry( "state", "xyz" ).doesNotContainKey( "code" );
    }

    /**
     * Shows the consent page for the authorization request and posts the decision; the redirect back.
     */
    private PortalResponse decide( final Map<String, String> authorizeParams, final boolean approve, final String... keptScopes )
    {
        return asAlice( () -> {
            final PortalResponse page = handler.handle( request( HttpMethod.GET, "authorize", authorizeParams ), IDP, "authorize", UNRESTRICTED );
            assertThat( page.getBody() ).isEqualTo( "page:confirm" );
            lastContextOfConfirm = lastContext;
            final PortalRequest decision = request( HttpMethod.POST, "authorize",
                                                    Map.of( "request", (String) lastContext.get( "requestId" ), "approve",
                                                            String.valueOf( approve ), "_csrf", (String) lastContext.get( "csrf" ) ) );
            for ( String scope : keptScopes )
            {
                decision.getParams().put( "scope", scope );
            }
            return handler.handle( decision, IDP, "authorize", UNRESTRICTED );
        } );
    }

    @Test
    void the_code_exchange_may_ask_for_some_of_the_grants_audiences()
        throws Exception
    {
        final String redirectUri = "http://127.0.0.1:51234/callback";
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( mapping( "api.example.com", "/", Set.of( "api" ) ) ) );
        final Callable<Map<String, String>> consentToBoth = () -> asAlice( () -> {
            final PortalRequest authorize = request( HttpMethod.GET, "authorize", authorizeParams( redirectUri ) );
            authorize.setVirtualHost( issuing( "admin.example.com", "api" ) );
            authorize.getParams().put( "resource", "api" );
            authorize.getParams().put( "resource", "https://admin.example.com" );
            handler.handle( authorize, IDP, "authorize", UNRESTRICTED );
            return query( handler.handle( request( HttpMethod.POST, "authorize",
                                                   Map.of( "request", (String) lastContext.get( "requestId" ), "approve", "true", "_csrf",
                                                           (String) lastContext.get( "csrf" ) ) ), IDP, "authorize", UNRESTRICTED ) );
        } );
        final PortalRequest exchange = request( HttpMethod.POST, "token",
                                                Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code", consentToBoth.call().get( "code" ),
                                                        "client_id", "cli", "redirect_uri", redirectUri, "code_verifier", VERIFIER ) );
        exchange.getParams().put( "resource", "api" );
        assertThat( handler.handle( exchange, IDP, "token", UNRESTRICTED ).getStatus() ).isEqualTo( HttpStatus.OK );
        final ArgumentCaptor<IssueAccessTokenParams> token = ArgumentCaptor.forClass( IssueAccessTokenParams.class );
        verify( accessTokenService ).issue( token.capture() );
        assertThat( token.getValue().getAudience() ).as( "the token is for what was asked" ).containsExactly( "api" );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getAudience() ).as( "the grant keeps everything consented to" ).containsExactlyInAnyOrder( "api", "https://admin.example.com" );

        final PortalRequest beyond = request( HttpMethod.POST, "token",
                                              Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code", consentToBoth.call().get( "code" ),
                                                      "client_id", "cli", "redirect_uri", redirectUri, "code_verifier", VERIFIER ) );
        beyond.getParams().put( "resource", "https://elsewhere.org" );
        assertThat( body( handler.handle( beyond, IDP, "token", UNRESTRICTED ) ).get( "error" ).asText() ).isEqualTo( "invalid_target" );
        verify( grantService ).create( any() );
    }

    @Test
    void code_consent_counts_only_for_the_user_it_was_shown_to()
        throws Exception
    {
        final PrincipalKey bob = PrincipalKey.ofUser( IDP, "bob" );
        final String redirectUri = "http://127.0.0.1:51234/callback";
        final SessionMock browser = new SessionMock();
        final Map<String, Object> shownToAlice = asUser( ALICE, RoleRestriction.none(), browser, () -> {
            handler.handle( request( HttpMethod.GET, "authorize", authorizeParams( redirectUri ) ), IDP, "authorize", UNRESTRICTED );
            return lastContext;
        } );
        final PortalRequest alicesForm = request( HttpMethod.POST, "authorize",
                                                  Map.of( "request", (String) shownToAlice.get( "requestId" ), "approve", "true", "_csrf",
                                                          (String) shownToAlice.get( "csrf" ) ) );
        assertThatThrownBy( () -> asUser( bob, RoleRestriction.none(), browser, () -> handler.handle( alicesForm, IDP, "authorize", UNRESTRICTED ) ) )
            .as( "the form was rendered for Alice" ).isInstanceOf( WebException.class ).hasMessageContaining( "form token" );

        final Map<String, Object> shownToBob = asUser( bob, RoleRestriction.none(), browser, () -> {
            handler.handle( request( HttpMethod.GET, "authorize", authorizeParams( redirectUri ) ), IDP, "authorize", UNRESTRICTED );
            return lastContext;
        } );
        assertThat( shownToBob.get( "csrf" ) ).isNotEqualTo( shownToAlice.get( "csrf" ) );
        assertThatThrownBy( () -> asUser( bob, RoleRestriction.none(), browser, () -> handler.handle( alicesForm, IDP, "authorize", UNRESTRICTED ) ) )
            .as( "still Alice's form" ).isInstanceOf( WebException.class );
        final PortalRequest bobsForm = request( HttpMethod.POST, "authorize",
                                                Map.of( "request", (String) shownToBob.get( "requestId" ), "approve", "true", "_csrf",
                                                        (String) shownToBob.get( "csrf" ) ) );
        final PortalResponse back = asUser( bob, RoleRestriction.none(), browser, () -> handler.handle( bobsForm, IDP, "authorize", UNRESTRICTED ) );
        final Map<String, String> query = query( back );
        assertThat( query ).containsKey( "code" );
        handler.handle( request( HttpMethod.POST, "token",
                                 Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code", query.get( "code" ), "client_id", "cli",
                                         "redirect_uri", redirectUri, "code_verifier", VERIFIER ) ), IDP, "token", UNRESTRICTED );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getSubject() ).isEqualTo( bob );
    }

    @Test
    void an_authorization_request_shown_to_another_user_meanwhile_is_shown_afresh_before_a_decision_counts()
        throws Exception
    {
        final PrincipalKey bob = PrincipalKey.ofUser( IDP, "bob" );
        final String redirectUri = "http://127.0.0.1:51234/callback";
        final SessionMock alicesBrowser = new SessionMock();
        final SessionMock bobsBrowser = new SessionMock();
        final Map<String, Object> shownToAlice = asUser( ALICE, RoleRestriction.none(), alicesBrowser, () -> {
            handler.handle( request( HttpMethod.GET, "authorize", authorizeParams( redirectUri ) ), IDP, "authorize", UNRESTRICTED );
            return lastContext;
        } );
        final String requestId = (String) shownToAlice.get( "requestId" );
        final String bobsToken = asUser( bob, RoleRestriction.none(), bobsBrowser, () -> {
            handler.handle( request( HttpMethod.GET, "authorize", authorizeParams( redirectUri ) ), IDP, "authorize", UNRESTRICTED );
            return (String) lastContext.get( "csrf" );
        } );
        final PortalRequest bobDecidesAlices =
            request( HttpMethod.POST, "authorize", Map.of( "request", requestId, "approve", "true", "_csrf", bobsToken ) );
        final PortalResponse shownToBob =
            asUser( bob, RoleRestriction.none(), bobsBrowser, () -> handler.handle( bobDecidesAlices, IDP, "authorize", UNRESTRICTED ) );
        assertThat( shownToBob.getBody() ).as( "shown to Alice, so Bob sees it first" ).isEqualTo( "page:confirm" );
        assertThat( lastContext ).containsEntry( "requestId", requestId );
        assertThat( user( lastContext ) ).containsEntry( "key", bob.toString() );

        final PortalRequest alicesForm = request( HttpMethod.POST, "authorize", Map.of( "request", requestId, "approve", "true", "_csrf",
                                                                                        (String) shownToAlice.get( "csrf" ) ) );
        final PortalResponse shownToAliceAgain =
            asUser( ALICE, RoleRestriction.none(), alicesBrowser, () -> handler.handle( alicesForm, IDP, "authorize", UNRESTRICTED ) );
        assertThat( shownToAliceAgain.getBody() ).as( "shown to Bob since" ).isEqualTo( "page:confirm" );
        final PortalResponse back =
            asUser( ALICE, RoleRestriction.none(), alicesBrowser, () -> handler.handle( alicesForm, IDP, "authorize", UNRESTRICTED ) );
        assertThat( query( back ) ).containsKey( "code" );
        handler.handle( request( HttpMethod.POST, "token",
                                 Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code", query( back ).get( "code" ), "client_id",
                                         "cli", "redirect_uri", redirectUri, "code_verifier", VERIFIER ) ), IDP, "token", UNRESTRICTED );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getSubject() ).isEqualTo( ALICE );
    }

    @Test
    void a_client_given_a_scope_list_after_the_code_was_issued_gets_no_grant()
        throws Exception
    {
        final String redirectUri = "http://127.0.0.1:51234/callback";
        final Map<String, String> query = query( decide( authorizeParams( redirectUri ), true ) );
        registered( Client.create().id( "cli" ).grantTypes( List.of( GrantTypes.AUTHORIZATION_CODE ) ).scope( Set.of( "content:read" ) ) );

        final PortalResponse refused = handler.handle( request( HttpMethod.POST, "token",
                                                                Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code",
                                                                        query.get( "code" ), "client_id", "cli", "redirect_uri", redirectUri,
                                                                        "code_verifier", VERIFIER ) ), IDP, "token", UNRESTRICTED );
        assertThat( body( refused ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
        verify( grantService, Mockito.never() ).create( any() );
    }

    @Test
    void full_authorization_code_flow()
        throws Exception
    {
        final String redirectUri = "http://127.0.0.1:51234/callback";
        final PortalRequest anonymous = request( HttpMethod.GET, "authorize", authorizeParams( redirectUri ) );
        final PortalResponse login = handler.handle( anonymous, IDP, "authorize", UNRESTRICTED );
        assertThat( login.getStatus() ).isEqualTo( HttpStatus.UNAUTHORIZED );
        assertThat( login.getBody() ).isEqualTo( "login" );

        final PortalResponse back = decide( authorizeParams( redirectUri ), true );

        assertThat( lastContextOfConfirm ).containsEntry( "flow", "code" )
            .containsEntry( "clientId", "cli" )
            .containsEntry( "audience", List.of( "https://admin.example.com" ) )
            .containsEntry( "unrestricted", true )
            .containsEntry( "redirectOrigin", "http://127.0.0.1:51234" )
            .doesNotContainKey( "userCode" );
        assertThat( (String) lastContextOfConfirm.get( "requestId" ) ).hasSize( 43 );
        final Map<String, String> query = query( back );
        assertThat( back.getHeaders().get( "Location" ) ).startsWith( redirectUri + "?" );
        assertThat( back.getHeaders() ).containsEntry( "Cache-Control", "no-store" );
        assertThat( query ).containsEntry( "state", "xyz" ).containsKey( "code" ).doesNotContainKey( "error" );

        final PortalResponse wrongVerifier = handler.handle( request( HttpMethod.POST, "token",
                                                                      Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code",
                                                                              query.get( "code" ), "client_id", "cli", "redirect_uri", redirectUri,
                                                                              "code_verifier", VERIFIER + "x" ) ), IDP, "token", UNRESTRICTED );
        assertThat( body( wrongVerifier ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
        verify( grantService, Mockito.never() ).create( any() );

        final PortalResponse spent = handler.handle( request( HttpMethod.POST, "token",
                                                              Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code",
                                                                      query.get( "code" ), "client_id", "cli", "redirect_uri", redirectUri,
                                                                      "code_verifier", VERIFIER ) ), IDP, "token", UNRESTRICTED );
        assertThat( body( spent ).get( "error" ).asText() ).as( "a wrong attempt spends the code" ).isEqualTo( "invalid_grant" );

        final Map<String, String> again = query( decide( authorizeParams( redirectUri ), true ) );
        final PortalResponse tokens = handler.handle( request( HttpMethod.POST, "token",
                                                               Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code",
                                                                       again.get( "code" ), "client_id", "cli", "redirect_uri", redirectUri,
                                                                       "code_verifier", VERIFIER ) ), IDP, "token", UNRESTRICTED );
        assertThat( tokens.getStatus() ).isEqualTo( HttpStatus.OK );
        assertThat( body( tokens ).get( "access_token" ).asText() ).isEqualTo( "access-1" );
        assertThat( body( tokens ).get( "refresh_token" ).asText() ).isEqualTo( "refresh-1" );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getSubject() ).isEqualTo( ALICE );
        assertThat( grant.getValue().getClientId() ).isEqualTo( "cli" );
        assertThat( grant.getValue().getAudience() ).containsExactly( "https://admin.example.com" );
        assertThat( grant.getValue().getRestriction() ).isEqualTo( RoleRestriction.none() );

        final PortalResponse replay = handler.handle( request( HttpMethod.POST, "token",
                                                               Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code",
                                                                       again.get( "code" ), "client_id", "cli", "redirect_uri", redirectUri,
                                                                       "code_verifier", VERIFIER ) ), IDP, "token", UNRESTRICTED );
        assertThat( body( replay ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
    }

    @Test
    void a_denied_or_stale_authorization_sends_an_error_back()
        throws Exception
    {
        final Map<String, String> denied = query( decide( authorizeParams( "http://localhost:8/cb?app=1" ), false ) );
        assertThat( denied ).containsEntry( "error", "access_denied" ).containsEntry( "state", "xyz" ).containsEntry( "app", "1" );

        asAlice( () -> {
            handler.handle( request( HttpMethod.GET, "authorize", authorizeParams( "http://localhost:8/cb" ) ), IDP, "authorize", UNRESTRICTED );
            final String csrf = (String) lastContext.get( "csrf" );
            final String requestId = (String) lastContext.get( "requestId" );
            assertThatThrownBy( () -> handler.handle( request( HttpMethod.POST, "authorize", Map.of( "request", requestId, "approve", "true" ) ),
                                                      IDP, "authorize", UNRESTRICTED ) ).isInstanceOf( WebException.class )
                .hasMessageContaining( "form token" );
            assertThatThrownBy( () -> handler.handle( request( HttpMethod.POST, "authorize",
                                                               Map.of( "request", "nope", "approve", "true", "_csrf", csrf ) ), IDP, "authorize",
                                                      UNRESTRICTED ) ).isInstanceOf( WebException.class ).hasMessageContaining( "unknown" );
            final PortalRequest viaLink = request( HttpMethod.POST, "authorize", Map.of( "request", requestId, "approve", "false", "_csrf", csrf ) );
            when( viaLink.getRawRequest().getQueryString() ).thenReturn( "approve=true" );
            assertThatThrownBy( () -> handler.handle( viaLink, IDP, "authorize", UNRESTRICTED ) ).isInstanceOf( WebException.class )
                .hasMessageContaining( "form fields" );
            final PortalRequest otherRequest = request( HttpMethod.POST, "authorize", Map.of( "request", requestId, "approve", "true", "_csrf", csrf ) );
            when( otherRequest.getRawRequest().getQueryString() ).thenReturn( "request=someone-elses" );
            assertThatThrownBy( () -> handler.handle( otherRequest, IDP, "authorize", UNRESTRICTED ) ).as( "a request id in the query is not the one the page showed" )
                .isInstanceOf( WebException.class )
                .hasMessageContaining( "form fields" );
            handler.handle( request( HttpMethod.POST, "authorize", Map.of( "request", requestId, "approve", "true", "_csrf", csrf ) ), IDP,
                            "authorize", UNRESTRICTED );
            assertThatThrownBy( () -> handler.handle( request( HttpMethod.POST, "authorize",
                                                               Map.of( "request", requestId, "approve", "true", "_csrf", csrf ) ), IDP,
                                                      "authorize", UNRESTRICTED ) ).as( "decided once" ).isInstanceOf( WebException.class );
            return null;
        } );
    }

    @Test
    void the_browser_goes_only_to_a_loopback_or_a_registered_redirect_uri()
        throws Exception
    {
        for ( String refused : List.of( "https://evil.example.com/cb", "http://evil.example.com/cb", "http://127.0.0.1/cb#x", "cb", "" ) )
        {
            final PortalResponse answered = handler.handle( request( HttpMethod.GET, "authorize", authorizeParams( refused ) ), IDP, "authorize",
                                                            UNRESTRICTED );
            assertThat( answered.getStatus() ).as( refused ).isEqualTo( HttpStatus.BAD_REQUEST );
            assertThat( body( answered ).get( "error" ).asText() ).isEqualTo( "invalid_request" );
        }
        for ( String allowed : List.of( "http://127.0.0.1:7/cb", "http://[::1]:7/cb", "http://LOCALHOST/cb" ) )
        {
            assertThat( query( decide( authorizeParams( allowed ), false ) ) ).as( allowed ).containsEntry( "error", "access_denied" );
        }

        registered( Client.create()
                        .id( "cli" )
                        .grantTypes( List.of( GrantTypes.AUTHORIZATION_CODE, GrantTypes.REFRESH_TOKEN ) )
                        .redirectUris( List.of( "https://claude.ai/api/mcp/auth_callback" ) ) );
        assertThat( query( decide( authorizeParams( "https://claude.ai/api/mcp/auth_callback" ), false ) ) ).containsEntry( "error",
                                                                                                                             "access_denied" );
        final PortalResponse nearMiss =
            handler.handle( request( HttpMethod.GET, "authorize", authorizeParams( "https://claude.ai/api/mcp/auth_callback/" ) ), IDP,
                            "authorize", UNRESTRICTED );
        assertThat( nearMiss.getStatus() ).as( "matched exactly" ).isEqualTo( HttpStatus.BAD_REQUEST );
        final PortalResponse loopback =
            handler.handle( request( HttpMethod.GET, "authorize", authorizeParams( "http://127.0.0.1:7/cb" ) ), IDP, "authorize", UNRESTRICTED );
        assertThat( loopback.getStatus() ).as( "a client with only HTTPS callbacks cannot use loopback" ).isEqualTo( HttpStatus.BAD_REQUEST );
    }

    @Test
    void a_registered_loopback_redirect_uri_matches_on_any_port()
    {
        final Client client = Client.create()
            .idProvider( IDP )
            .id( "native" )
            .grantTypes( List.of( GrantTypes.AUTHORIZATION_CODE ) )
            .redirectUris( List.of( "https://app.example.com/cb", "http://127.0.0.1/cb?x=1" ) )
            .build();

        for ( String allowed : List.of( "http://127.0.0.1/cb?x=1", "http://127.0.0.1:51234/cb?x=1", "https://app.example.com/cb" ) )
        {
            assertThat( OAuthHandler.redirectAllowed( allowed, client ) ).as( allowed ).isTrue();
        }
        for ( String refused : List.of( "http://127.0.0.1:51234/cb", "http://127.0.0.1:51234/other?x=1", "http://localhost:51234/cb?x=1",
                                        "http://[::1]:51234/cb?x=1", "http://user@127.0.0.1:51234/cb?x=1", "https://127.0.0.1:51234/cb?x=1",
                                        "https://app.example.com:8443/cb" ) )
        {
            assertThat( OAuthHandler.redirectAllowed( refused, client ) ).as( refused ).isFalse();
        }

        final Client others = Client.create()
            .idProvider( IDP )
            .id( "native" )
            .grantTypes( List.of( GrantTypes.AUTHORIZATION_CODE ) )
            .redirectUris( List.of( "http://localhost:8080/cb", "http://[::1]/cb" ) )
            .build();

        for ( String allowed : List.of( "http://localhost:8080/cb", "http://localhost:51234/cb", "http://localhost/cb", "http://LOCALHOST:7/cb",
                                        "http://[::1]/cb", "http://[::1]:51234/cb" ) )
        {
            assertThat( OAuthHandler.redirectAllowed( allowed, others ) ).as( allowed ).isTrue();
        }
        for ( String refused : List.of( "http://127.0.0.1:8080/cb", "http://localhost:8080/other", "http://[::1]:51234/other" ) )
        {
            assertThat( OAuthHandler.redirectAllowed( refused, others ) ).as( refused ).isFalse();
        }
    }

    @Test
    void faults_in_an_authorization_request_are_reported_at_the_redirect_uri()
        throws Exception
    {
        final String redirectUri = "http://127.0.0.1:7/cb";
        final Map<String, String> noPkce = authorizeParams( redirectUri );
        noPkce.remove( "code_challenge" );
        assertThat( query( handler.handle( request( HttpMethod.GET, "authorize", noPkce ), IDP, "authorize", UNRESTRICTED ) ) )
            .containsEntry( "error", "invalid_request" ).containsEntry( "state", "xyz" );
        final Map<String, String> plain = authorizeParams( redirectUri );
        plain.put( "code_challenge_method", "plain" );
        assertThat( query( handler.handle( request( HttpMethod.GET, "authorize", plain ), IDP, "authorize", UNRESTRICTED ) ) )
            .containsEntry( "error", "invalid_request" );
        final Map<String, String> token = authorizeParams( redirectUri );
        token.put( "response_type", "token" );
        assertThat( query( handler.handle( request( HttpMethod.GET, "authorize", token ), IDP, "authorize", UNRESTRICTED ) ) )
            .containsEntry( "error", "unsupported_response_type" );
        final Map<String, String> scoped = authorizeParams( redirectUri );
        scoped.put( "scope", "content:read" );
        assertThat( query( handler.handle( request( HttpMethod.GET, "authorize", scoped ), IDP, "authorize", UNRESTRICTED ) ) )
            .containsEntry( "error", "invalid_scope" );
        final PortalRequest resource = request( HttpMethod.GET, "authorize", authorizeParams( redirectUri ) );
        resource.getParams().put( "resource", "https://elsewhere.org" );
        assertThat( query( handler.handle( resource, IDP, "authorize", UNRESTRICTED ) ) ).containsEntry( "error", "invalid_target" );

        registered( Client.create().id( "cli" ).grantTypes( List.of( GrantTypes.DEVICE_CODE ) ) );
        assertThat( query( handler.handle( request( HttpMethod.GET, "authorize", authorizeParams( redirectUri ) ), IDP, "authorize", UNRESTRICTED ) ) )
            .containsEntry( "error", "unauthorized_client" ).containsEntry( "error_description", "The client may not use " + GrantTypes.AUTHORIZATION_CODE );
        verify( idProviderControllerService, Mockito.never() ).execute( any() );
    }

    @Test
    void dropping_every_scope_in_the_code_flow_sends_the_client_a_denial()
        throws Exception
    {
        withScopes( Map.of( "content:read", PrincipalKeys.from( "role:cms.cm.app" ) ) );
        final Map<String, String> params = authorizeParams( "http://127.0.0.1:7/cb" );
        params.put( "scope", "content:read" );
        assertThat( query( decide( params, true ) ) ).containsEntry( "error", "access_denied" )
            .containsEntry( "error_description", "No permission was kept" ).containsEntry( "state", "xyz" ).doesNotContainKey( "code" );
    }

    @Test
    void the_code_is_bound_to_the_client_and_the_redirect_uri_and_the_flow_to_the_vhost()
        throws Exception
    {
        final String redirectUri = "http://127.0.0.1:7/cb";
        withScopes( Map.of( "content:read", PrincipalKeys.from( "role:cms.cm.app" ), "content:write", PrincipalKeys.from( "role:cms.project.site.editor" ) ) );
        final Map<String, String> params = authorizeParams( redirectUri );
        params.put( "scope", "content:read content:write" );
        final Map<String, String> query = query( decide( params, true, "content:read" ) );
        assertThat( scopeIds( lastContextOfConfirm ) ).containsExactly( "content:read", "content:write" );

        final Map<String, String> exchange = new HashMap<>( Map.of( "grant_type", OAuthHandler.AUTHORIZATION_CODE_GRANT, "code",
                                                                    query.get( "code" ), "client_id", "cli", "redirect_uri", redirectUri,
                                                                    "code_verifier", VERIFIER ) );
        final PortalResponse disabled = handler.handle( request( HttpMethod.POST, "token", exchange ), IDP, "token", withFlows( "device" ) );
        assertThat( body( disabled ).get( "error" ).asText() ).isEqualTo( "unauthorized_client" );

        final Map<String, String> otherClient = new HashMap<>( exchange );
        otherClient.put( "client_id", "other" );
        final PortalResponse mismatch = handler.handle( request( HttpMethod.POST, "token", otherClient ), IDP, "token", UNRESTRICTED );
        assertThat( body( mismatch ).get( "error" ).asText() ).isEqualTo( "invalid_grant" );
        verify( grantService, Mockito.never() ).create( any() );

        final Map<String, String> fresh = query( decide( params, true, "content:read" ) );
        final Map<String, String> otherRedirect = new HashMap<>( exchange );
        otherRedirect.put( "code", fresh.get( "code" ) );
        otherRedirect.put( "redirect_uri", "http://127.0.0.1:8/cb" );
        assertThat( body( handler.handle( request( HttpMethod.POST, "token", otherRedirect ), IDP, "token", UNRESTRICTED ) ).get( "error" ).asText() )
            .isEqualTo( "invalid_grant" );

        final Map<String, String> good = new HashMap<>( exchange );
        good.put( "code", query( decide( params, true, "content:read" ) ).get( "code" ) );
        assertThat( handler.handle( request( HttpMethod.POST, "token", good ), IDP, "token", UNRESTRICTED ).getStatus() ).isEqualTo( HttpStatus.OK );
        final ArgumentCaptor<CreateGrantParams> grant = ArgumentCaptor.forClass( CreateGrantParams.class );
        verify( grantService ).create( grant.capture() );
        assertThat( grant.getValue().getScope() ).containsExactly( "content:read" );
        assertThat( grant.getValue().getRestriction() ).isEqualTo( RoleRestriction.none() );

        final Map<String, String> missing = new HashMap<>( exchange );
        missing.remove( "code_verifier" );
        assertThat( body( handler.handle( request( HttpMethod.POST, "token", missing ), IDP, "token", UNRESTRICTED ) ).get( "error" ).asText() )
            .isEqualTo( "invalid_request" );
    }

    @Test
    void the_device_confirm_names_its_flow_and_code()
        throws Exception
    {
        final JsonNode issued =
            body( handler.handle( request( HttpMethod.POST, "device/code", Map.of( "client_id", "cli" ) ), IDP, "device/code", UNRESTRICTED ) );
        approve( issued.get( "user_code" ).asText() );
        assertThat( lastContextOfConfirm ).containsEntry( "flow", "device" ).containsKey( "userCode" ).doesNotContainKey( "requestId" );
        assertThat( lastContext ).containsEntry( "action", "done" ).containsEntry( "flow", "device" );
    }

    private static PortalRequest registration( final String json )
    {
        final PortalRequest request = request( HttpMethod.POST, "register", Map.of() );
        request.setBody( json );
        return request;
    }

    @Test
    void a_client_registers_itself_and_gets_an_id_that_carries_its_record()
        throws Exception
    {
        when( accessTokenService.registerClient( any() ) ).thenAnswer( i -> {
            final Client declared = i.<RegisterClientParams>getArgument( 0 ).getClient();
            return Client.create()
                .idProvider( declared.getIdProvider() )
                .id( "eyJ.signed.record" )
                .displayName( declared.getDisplayName() )
                .uri( declared.getUri() )
                .grantTypes( declared.getGrantTypes() )
                .redirectUris( declared.getRedirectUris() )
                .scope( declared.getScope() )
                    .build();
        } );

        final PortalResponse created = handler.handle( registration( """
            {"client_name": "Claude", "client_uri": "https://claude.ai", "redirect_uris": ["https://claude.ai/api/mcp/auth_callback"],
             "grant_types": ["authorization_code", "refresh_token"], "scope": "content:read profile",
             "resource": ["https://example.com/api/mcp"], "token_endpoint_auth_method": "none", "response_types": ["code"]}
            """ ), IDP, "register", UNRESTRICTED );

        assertThat( created.getStatus() ).isEqualTo( HttpStatus.CREATED );
        assertThat( created.getHeaders() ).containsEntry( "Cache-Control", "no-store" );
        final JsonNode body = body( created );
        assertThat( body.get( "client_id" ).asText() ).isEqualTo( "eyJ.signed.record" );
        assertThat( body.get( "client_id_issued_at" ).asLong() ).isEqualTo( now.getEpochSecond() );
        assertThat( body.get( "token_endpoint_auth_method" ).asText() ).isEqualTo( "none" );
        assertThat( body.get( "client_name" ).asText() ).isEqualTo( "Claude" );
        assertThat( body.get( "client_uri" ).asText() ).isEqualTo( "https://claude.ai" );
        assertThat( body.get( "redirect_uris" ).get( 0 ).asText() ).isEqualTo( "https://claude.ai/api/mcp/auth_callback" );
        assertThat( body.get( "scope" ).asText() ).isEqualTo( "content:read profile" );
        assertThat( body.has( "resource" ) ).as( "a client has no list of resources" ).isFalse();
        assertThat( body.has( "client_secret" ) ).isFalse();

        final ArgumentCaptor<RegisterClientParams> params = ArgumentCaptor.forClass( RegisterClientParams.class );
        verify( accessTokenService ).registerClient( params.capture() );
        assertThat( params.getValue().getClient().getIdProvider() ).isEqualTo( IDP );
        assertThat( params.getValue().getClient().getScope() ).containsExactly( "content:read", "profile" );
    }

    @Test
    void registration_defaults_and_refusals()
        throws Exception
    {
        when( accessTokenService.registerClient( any() ) ).thenAnswer( i -> {
            final Client declared = i.<RegisterClientParams>getArgument( 0 ).getClient();
            final String name = declared.getDisplayName().equals( declared.getId() ) ? null : declared.getDisplayName();
            return Client.create().idProvider( IDP ).id( "eyJ.x.y" ).displayName( name ).grantTypes( declared.getGrantTypes() ).build();
        } );

        final JsonNode minimal = body( handler.handle( registration( "{}" ), IDP, "register", UNRESTRICTED ) );
        assertThat( minimal.get( "grant_types" ).get( 0 ).asText() ).as( "RFC 7591 default" ).isEqualTo( GrantTypes.AUTHORIZATION_CODE );
        assertThat( minimal.get( "client_name" ).asText() ).as( "named after its id" ).isEqualTo( "eyJ.x.y" );

        for ( String refused : List.of( "not json", "[]", "{\"token_endpoint_auth_method\": \"client_secret_basic\"}",
                                        "{\"grant_types\": [\"password\"]}", "{\"client_uri\": \"not a uri\"}" ) )
        {
            final PortalResponse response = handler.handle( registration( refused ), IDP, "register", UNRESTRICTED );
            assertThat( response.getStatus() ).as( refused ).isEqualTo( HttpStatus.BAD_REQUEST );
            assertThat( body( response ).get( "error" ).asText() ).as( refused ).isEqualTo( "invalid_client_metadata" );
        }
        final PortalResponse badRedirect =
            handler.handle( registration( "{\"redirect_uris\": [\"https://a/cb#x\"]}" ), IDP, "register", UNRESTRICTED );
        assertThat( body( badRedirect ).get( "error" ).asText() ).isEqualTo( "invalid_redirect_uri" );

        assertThatThrownBy( () -> handler.handle( request( HttpMethod.GET, "register", Map.of() ), IDP, "register", UNRESTRICTED ) )
            .isInstanceOf( WebException.class );
    }

    @Test
    void protocol_errors()
        throws Exception
    {
        assertThat( body( handler.handle( request( HttpMethod.POST, "device/code", Map.of() ), IDP, "device/code", UNRESTRICTED ) ).get( "error" )
                        .asText() ).isEqualTo( "invalid_request" );
        assertThat( body( handler.handle( request( HttpMethod.POST, "token", Map.of( "grant_type", "password" ) ), IDP, "token", UNRESTRICTED ) )
                        .get( "error" )
                        .asText() ).isEqualTo( "unsupported_grant_type" );
        assertThat( body( handler.handle( request( HttpMethod.POST, "token", Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT ) ),
                                          IDP, "token", UNRESTRICTED ) ).get( "error" ).asText() ).isEqualTo( "invalid_request" );
        assertThat( body( handler.handle( request( HttpMethod.POST, "token",
                                                   Map.of( "grant_type", OAuthHandler.DEVICE_CODE_GRANT, "device_code", "nope",
                                                           "client_id", "cli" ) ), IDP, "token", UNRESTRICTED ) ).get( "error" ).asText() )
            .isEqualTo( "expired_token" );

        assertThatThrownBy( () -> handler.handle( request( HttpMethod.GET, "device/code", Map.of() ), IDP, "device/code", UNRESTRICTED ) )
            .isInstanceOf( WebException.class )
            .extracting( e -> ( (WebException) e ).getStatus() )
            .isEqualTo( HttpStatus.METHOD_NOT_ALLOWED );
        assertThatThrownBy( () -> handler.handle( request( HttpMethod.GET, "token", Map.of() ), IDP, "token", UNRESTRICTED ) )
            .isInstanceOf( WebException.class );
        assertThatThrownBy( () -> handler.handle( request( HttpMethod.DELETE, "device", Map.of() ), IDP, "device", UNRESTRICTED ) )
            .isInstanceOf( WebException.class );
    }
}
