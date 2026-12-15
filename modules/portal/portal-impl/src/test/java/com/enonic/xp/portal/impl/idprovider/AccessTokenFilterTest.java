package com.enonic.xp.portal.impl.idprovider;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.portal.impl.api.ScopeRegistry;
import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.security.RoleRestriction;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.SecurityService;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AccessTokenInfo;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.security.auth.AuthenticationToken;
import com.enonic.xp.security.auth.VerifiedUserKeyAuthToken;
import com.enonic.xp.security.token.AccessTokenClaims;
import com.enonic.xp.security.token.AccessTokenService;
import com.enonic.xp.security.token.AccessTokenVerification;
import com.enonic.xp.security.token.Grant;
import com.enonic.xp.security.token.GrantService;
import com.enonic.xp.security.token.VerifyAccessTokenParams;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.IdProviderFlow;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostHelper;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;
import com.enonic.xp.web.vhost.VirtualHostService;
import com.enonic.xp.web.vhost.impl.mapping.VirtualHostIdProvidersMapping;
import com.enonic.xp.web.vhost.impl.mapping.VirtualHostMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccessTokenFilterTest
{
    private static final PrincipalKey ALICE = PrincipalKey.ofUser( IdProviderKey.system(), "alice" );

    private final AccessTokenService accessTokenService = mock( AccessTokenService.class );

    private final GrantService grantService = mock( GrantService.class );

    private final SecurityService securityService = mock( SecurityService.class );

    private final ScopeRegistry scopeRegistry = mock( ScopeRegistry.class );

    private final VirtualHostService virtualHostService = mock( VirtualHostService.class );

    private final HttpServletRequest request = mock( HttpServletRequest.class );

    private final HttpServletResponse response = mock( HttpServletResponse.class );

    private final FilterChain chain = mock( FilterChain.class );

    private final Instant now = Instant.parse( "2026-10-14T12:00:00Z" );

    private AccessTokenFilter filter;

    private final AccessTokenClaims claims = AccessTokenClaims.create()
        .issuer( "xp" )
        .subject( ALICE )
        .audience( Set.of( "api" ) )
        .scope( Set.of( "content:read" ) )
        .clientId( "my-cli" )
        .grantId( "grant-1" )
        .issuedAt( now )
        .expiresAt( now.plusSeconds( 3600 ) )
        .tokenId( "jti" )
        .build();

    @BeforeEach
    void setUp()
    {
        filter = new AccessTokenFilter( accessTokenService, grantService, securityService, scopeRegistry, virtualHostService,
                                        new InMemorySharedMapService(),
                                        Clock.fixed( now, ZoneOffset.UTC ) );
        when( accessTokenService.getIssuer() ).thenReturn( "xp" );
        when( request.getHeader( "Authorization" ) ).thenReturn( "Bearer xp-token" );
        when( accessTokenService.verify( token( "xp-token" ) ) ).thenReturn( new AccessTokenVerification.Verified( claims ) );
        when( grantService.get( ALICE, "grant-1" ) ).thenReturn( Optional.of( grant( RoleRestriction.to( RoleKeys.ADMIN_LOGIN ) ) ) );
        final User user = User.create().key( ALICE ).login( "alice" ).displayName( "Alice" ).build();
        when( securityService.authenticate( any() ) ).thenReturn(
            AuthenticationInfo.create().user( user ).principals( RoleKeys.ADMIN_LOGIN ).build() );
        vhost( Map.of( IdProviderKey.system(), Set.of( IdProviderFlow.AUTOLOGIN ) ), Set.of( "api" ) );
    }

    private Grant grant( final RoleRestriction restriction )
    {
        return grant( restriction, Set.of( "api" ) );
    }

    private Grant grant( final RoleRestriction restriction, final Set<String> audience )
    {
        return grant( restriction, audience, Set.of( "content:read" ) );
    }

    private Grant grant( final RoleRestriction restriction, final Set<String> audience, final Set<String> scope )
    {
        return Grant.create()
            .id( "grant-1" )
            .subject( ALICE )
            .clientId( "my-cli" )
            .scope( scope )
            .audience( audience )
            .restriction( restriction )
            .createdAt( now )
            .rotatedAt( now )
            .expiresAt( now.plusSeconds( 3600 ) )
            .build();
    }

    private void vhost( final Map<IdProviderKey, Set<String>> idProviders, final Set<String> audience )
    {
        final VirtualHostIdProvidersMapping.Builder mapped = VirtualHostIdProvidersMapping.create();
        idProviders.forEach( ( key, flows ) -> mapped.addIdProviderWithSettings( key, VirtualHostIdProvider.create().flows( flows ).build() ) );
        final VirtualHost virtualHost =
            new VirtualHostMapping( "test", "admin.example.com", "/admin", "/", mapped.build(), 0, Map.of(), DispatchConstants.WEB_CONNECTOR,
                                    PrincipalKeys.empty(), audience );
        when( request.getScheme() ).thenReturn( "https" );
        when( request.getServerName() ).thenReturn( "admin.example.com" );
        when( request.getServerPort() ).thenReturn( 443 );
        final Map<String, Object> attributes = new HashMap<>();
        doAnswer( i -> attributes.put( i.getArgument( 0 ), i.getArgument( 1 ) ) ).when( request ).setAttribute( any(), any() );
        when( request.getAttribute( any() ) ).thenAnswer( i -> attributes.get( i.<String>getArgument( 0 ) ) );
        VirtualHostHelper.setVirtualHost( request, virtualHost );
        VirtualHostHelper.setRequestedPath( request, "/admin/tool" );
    }

    private void run()
        throws Exception
    {
        ContextBuilder.create().build().callWith( () -> {
            filter.doHandle( request, response, chain );
            return null;
        } );
    }

    @Test
    void a_scope_two_applications_served_here_define_is_not_carried()
        throws Exception
    {
        when( grantService.get( ALICE, "grant-1" ) ).thenReturn(
            Optional.of( grant( RoleRestriction.to( RoleKeys.ADMIN_LOGIN ), Set.of( "api" ), Set.of( "read", "orders", "cms.read" ) ) ) );
        when( scopeRegistry.getConflicts( any(), anyBoolean() ) ).thenReturn( Set.of( "read" ) );
        final AuthenticationInfo[] seen = new AuthenticationInfo[1];
        org.mockito.Mockito.doAnswer( i -> {
            seen[0] = ContextAccessor.current().getAuthInfo();
            return null;
        } ).when( chain ).doFilter( any(), any() );

        run();

        assertThat( seen[0].getAccessToken().getScope() ).containsExactlyInAnyOrder( "orders", "cms.read" );
    }

    @Test
    void a_token_for_fewer_audiences_than_its_grant_keeps_a_scope_that_is_ambiguous_elsewhere()
        throws Exception
    {
        when( grantService.get( ALICE, "grant-1" ) ).thenReturn(
            Optional.of( grant( RoleRestriction.to( RoleKeys.ADMIN_LOGIN ), Set.of( "api", "bookings" ), Set.of( "read" ) ) ) );
        final VirtualHost here = VirtualHostHelper.getVirtualHost( request );
        final VirtualHost bookings =
            new VirtualHostMapping( "bookings", "bookings.example.com", "/", "/",
                                    VirtualHostIdProvidersMapping.create()
                                        .addIdProviderWithSettings( IdProviderKey.system(), VirtualHostIdProvider.create()
                                            .flows( Set.of( IdProviderFlow.AUTOLOGIN ) )
                                            .build() )
                                        .build(), 0, Map.of(),
                                    DispatchConstants.WEB_CONNECTOR, PrincipalKeys.empty(), Set.of( "bookings" ) );
        when( virtualHostService.isEnabled() ).thenReturn( true );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( here, bookings ) );
        when( scopeRegistry.getConflicts( argThat( mappings -> mappings.spliterator().getExactSizeIfKnown() > 1 ),
                                          anyBoolean() ) ).thenReturn( Set.of( "read" ) );
        final AuthenticationInfo[] seen = new AuthenticationInfo[1];
        org.mockito.Mockito.doAnswer( i -> {
            seen[0] = ContextAccessor.current().getAuthInfo();
            return null;
        } ).when( chain ).doFilter( any(), any() );

        run();

        assertThat( seen[0].getAccessToken().getScope() ).containsExactly( "read" );
    }

    @Test
    void valid_token_authenticates_the_request()
        throws Exception
    {
        final AuthenticationInfo[] seen = new AuthenticationInfo[1];
        org.mockito.Mockito.doAnswer( i -> {
            seen[0] = ContextAccessor.current().getAuthInfo();
            return null;
        } ).when( chain ).doFilter( any(), any() );

        run();

        verify( chain ).doFilter( request, response );
        assertThat( seen[0].isAuthenticated() ).isTrue();
        assertThat( seen[0].getUser().getKey() ).isEqualTo( ALICE );
        assertThat( seen[0].getAccessToken() ).isEqualTo(
            AccessTokenInfo.create().issuer( "xp" ).clientId( "my-cli" ).grantId( "grant-1" ).scope( Set.of( "content:read" ) ).audience( Set.of( "api" ) ).build() );

        final ArgumentCaptor<AuthenticationToken> token = ArgumentCaptor.forClass( AuthenticationToken.class );
        verify( securityService ).authenticate( token.capture() );
        assertThat( token.getValue() ).isInstanceOf( VerifiedUserKeyAuthToken.class );
        assertThat( ( (VerifiedUserKeyAuthToken) token.getValue() ).getUserKey() ).isEqualTo( ALICE );
        assertThat( token.getValue().getRestriction() ).isEqualTo( RoleRestriction.to( RoleKeys.ADMIN_LOGIN ) );
        verify( response, never() ).sendError( anyInt() );
    }

    @Test
    void token_actor_becomes_the_authentication_actor()
        throws Exception
    {
        final PrincipalKey service = PrincipalKey.from( "user:system:automation" );
        when( accessTokenService.verify( token( "xp-token" ) ) ).thenReturn( new AccessTokenVerification.Verified( AccessTokenClaims.create()
                                                                                       .issuer( "xp" )
                                                                                       .subject( ALICE )
                                                                                       .audience( Set.of( "api" ) )
                                                                                       .clientId( "my-cli" )
                                                                                       .grantId( "grant-1" )
                                                                                       .actor( service )
                                                                                       .issuedAt( now )
                                                                                       .expiresAt( now.plusSeconds( 3600 ) )
                                                                                       .tokenId( "jti" )
                                                                                       .build() ) );
        final AuthenticationInfo[] seen = new AuthenticationInfo[1];
        org.mockito.Mockito.doAnswer( i -> {
            seen[0] = ContextAccessor.current().getAuthInfo();
            return null;
        } ).when( chain ).doFilter( any(), any() );

        run();

        assertThat( seen[0].getUser().getKey() ).isEqualTo( ALICE );
        assertThat( seen[0].getActor() ).isEqualTo( service );
        assertThat( seen[0].getPrincipals() ).as( "the actor is no principal" ).doesNotContain( service );
    }

    @Test
    void no_bearer_or_foreign_bearer_passes_through()
        throws Exception
    {
        when( request.getHeader( "Authorization" ) ).thenReturn( null );
        run();
        verify( chain ).doFilter( request, response );

        when( request.getHeader( "Authorization" ) ).thenReturn( "Basic abc" );
        run();

        when( request.getHeader( "Authorization" ) ).thenReturn( "Bearer upstream-jwt" );
        when( accessTokenService.verify( token( "upstream-jwt" ) ) ).thenReturn( new AccessTokenVerification.InvalidIssuer() );
        run();

        verify( chain, org.mockito.Mockito.times( 3 ) ).doFilter( request, response );
        verify( accessTokenService, never() ).verify( token( "xp-token" ) );
        verify( accessTokenService ).verify( token( "upstream-jwt" ) );
        verify( response, never() ).sendError( anyInt() );
    }

    @Test
    void already_authenticated_request_is_left_alone()
        throws Exception
    {
        final User user = User.create().key( ALICE ).login( "alice" ).build();
        ContextBuilder.create().authInfo( AuthenticationInfo.create().user( user ).build() ).build().callWith( () -> {
            filter.doHandle( request, response, chain );
            return null;
        } );
        verify( chain ).doFilter( request, response );
        verify( accessTokenService, never() ).verify( any() );
    }

    @Test
    void the_grants_audience_as_it_is_now_must_name_the_vhost_too()
        throws Exception
    {
        when( grantService.get( ALICE, "grant-1" ) ).thenReturn(
            Optional.of( grant( RoleRestriction.to( RoleKeys.ADMIN_LOGIN ), Set.of( "admin" ) ) ) );
        run();
        verify( response ).sendError( HttpServletResponse.SC_UNAUTHORIZED );
        verify( chain, never() ).doFilter( any(), any() );

        vhost( Map.of( IdProviderKey.system(), Set.of( IdProviderFlow.AUTOLOGIN ) ), Set.of( "admin" ) );
        run();
        verify( response, times( 2 ) ).sendError( HttpServletResponse.SC_UNAUTHORIZED );
        verify( chain, never() ).doFilter( any(), any() );
    }

    @Test
    void invalid_xp_token_is_rejected_not_passed_on()
        throws Exception
    {
        when( accessTokenService.verify( token( "xp-token" ) ) ).thenReturn( new AccessTokenVerification.Invalid() );
        run();
        final ArgumentCaptor<String> challenge = ArgumentCaptor.forClass( String.class );
        verify( response ).setHeader( eq( "WWW-Authenticate" ), challenge.capture() );
        assertThat( challenge.getValue() ).startsWith( "Bearer error=\"invalid_token\"" )
            .contains( "resource_metadata=\"https://admin.example.com/.well-known/oauth-protected-resource/admin/tool\"" );
        verify( response ).sendError( HttpServletResponse.SC_UNAUTHORIZED );
        verify( chain, never() ).doFilter( any(), any() );
    }

    @Test
    void token_flow_and_audience_gate_acceptance()
        throws Exception
    {
        vhost( Map.of( IdProviderKey.system(), Set.of( IdProviderFlow.LOGIN ) ), Set.of( "api" ) );
        run();
        verify( response ).sendError( HttpServletResponse.SC_UNAUTHORIZED );

        vhost( Map.of( IdProviderKey.from( "other" ), Set.of() ), Set.of( "api" ) );
        run();
        verify( response, org.mockito.Mockito.times( 2 ) ).sendError( HttpServletResponse.SC_UNAUTHORIZED );

        vhost( Map.of( IdProviderKey.system(), Set.of() ), Set.of( "admin" ) );
        run();
        verify( response, org.mockito.Mockito.times( 3 ) ).sendError( HttpServletResponse.SC_UNAUTHORIZED );

        verify( chain, never() ).doFilter( any(), any() );

        vhost( Map.of( IdProviderKey.system(), Set.of() ), Set.of( "admin", "api" ) );
        run();
        verify( chain ).doFilter( request, response );
    }

    @Test
    void a_request_whose_path_is_not_canonical_gets_no_token_accepted()
        throws Exception
    {
        VirtualHostHelper.setRequestedPath( request, null );
        run();
        verify( response ).sendError( HttpServletResponse.SC_UNAUTHORIZED );
        verify( chain, never() ).doFilter( any(), any() );
    }

    @Test
    void the_resource_is_the_path_as_the_client_sent_it()
        throws Exception
    {
        VirtualHostHelper.setRequestedPath( request, "/admin/caf%C3%A9" );
        when( accessTokenService.verify( token( "xp-token" ) ) ).thenReturn( new AccessTokenVerification.Invalid() );
        run();
        final ArgumentCaptor<String> challenge = ArgumentCaptor.forClass( String.class );
        verify( response ).setHeader( eq( "WWW-Authenticate" ), challenge.capture() );
        assertThat( challenge.getValue() ).contains( "resource_metadata=\"https://admin.example.com/.well-known/oauth-protected-resource/admin/caf%C3%A9\"" );

        final String encoded = "https://admin.example.com/admin/caf%C3%A9";
        final AccessTokenClaims forEncoded = AccessTokenClaims.create()
            .issuer( "xp" )
            .subject( ALICE )
            .audience( Set.of( encoded ) )
            .clientId( "cli" )
            .issuedAt( now )
            .expiresAt( now.plusSeconds( 10 ) )
            .tokenId( "j9" )
            .build();
        assertThat( AccessTokenFilter.refusal( forEncoded, vhostServing( Set.of() ), encoded ) ).as( "compared as sent, never decoded" ).isNull();
    }

    @Test
    void a_token_for_xp_itself_is_accepted_only_on_a_vhost_declaring_no_audience()
    {
        final AccessTokenClaims forXp = AccessTokenClaims.create()
            .issuer( "xp" )
            .subject( ALICE )
            .audience( Set.of( "xp" ) )
            .clientId( "cli" )
            .issuedAt( now )
            .expiresAt( now.plusSeconds( 10 ) )
            .tokenId( "j" )
            .build();
        final String here = "https://admin.example.com/admin";
        final VirtualHost served = vhostServing( Set.of( "api" ) );
        assertThat( AccessTokenFilter.refusal( forXp, served, here ) ).as( "a declared list is matched alone" ).isNotNull();

        final VirtualHost unnamed = vhostServing( Set.of() );
        assertThat( AccessTokenFilter.refusal( forXp, unnamed, here ) ).isNull();
        assertThat( AccessTokenFilter.refusal( claims, unnamed, here ) ).as( "a token for an audience needs a vhost serving it" )
            .isNotNull()
            .contains( "names neither this XP" );
        final AccessTokenClaims forHere = AccessTokenClaims.create()
            .issuer( "xp" )
            .subject( ALICE )
            .audience( Set.of( here ) )
            .clientId( "cli" )
            .issuedAt( now )
            .expiresAt( now.plusSeconds( 10 ) )
            .tokenId( "j3" )
            .build();
        assertThat( AccessTokenFilter.refusal( forHere, unnamed, here ) ).as( "a token for this host alone" ).isNull();
        assertThat( AccessTokenFilter.refusal( forHere, unnamed, here + "/tool" ) ).as( "and for anything under it" ).isNull();
        assertThat( AccessTokenFilter.refusal( forHere, unnamed, "https://other.example.com/admin" ) ).isNotNull();
        assertThat( AccessTokenFilter.refusal( forHere, served, here ) ).as( "a configured list adds names; the host stays its own URL" ).isNull();
        final AccessTokenClaims forBoth = AccessTokenClaims.create()
            .issuer( "xp" )
            .subject( ALICE )
            .audience( Set.of( "xp", "api" ) )
            .clientId( "cli" )
            .issuedAt( now )
            .expiresAt( now.plusSeconds( 10 ) )
            .tokenId( "j2" )
            .build();
        assertThat( AccessTokenFilter.refusal( forBoth, served, here ) ).as( "a token for everything is good on both" ).isNull();
        assertThat( AccessTokenFilter.refusal( forBoth, unnamed, here ) ).isNull();
    }

    private static VirtualHost vhostServing( final Set<String> audience )
    {
        final VirtualHostIdProvidersMapping idProviders =
            VirtualHostIdProvidersMapping.create().addIdProviderWithSettings( IdProviderKey.system(), VirtualHostIdProvider.create().build() ).build();
        return new VirtualHostMapping( "test", "admin.example.com", "/admin", "/", idProviders, 0, Map.of(), DispatchConstants.WEB_CONNECTOR,
                                       PrincipalKeys.empty(), audience );
    }

    @Test
    void token_needs_a_live_grant_and_runs_with_its_restriction()
        throws Exception
    {
        when( grantService.get( ALICE, "grant-1" ) ).thenReturn( Optional.empty() );
        run();
        verify( response ).sendError( HttpServletResponse.SC_UNAUTHORIZED );

        when( accessTokenService.verify( token( "xp-token" ) ) ).thenReturn(
            new AccessTokenVerification.Verified( AccessTokenClaims.create()
                                                      .issuer( "xp" )
                                                      .subject( ALICE )
                                                      .audience( Set.of( "api" ) )
                                                      .clientId( "my-cli" )
                                                      .issuedAt( now )
                                                      .expiresAt( now.plusSeconds( 3600 ) )
                                                      .tokenId( "jti-no-grant" )
                                                      .build() ) );
        run();
        verify( response, times( 2 ) ).sendError( HttpServletResponse.SC_UNAUTHORIZED );
        verify( chain, never() ).doFilter( any(), any() );
        verify( securityService, never() ).authenticate( any() );

        when( accessTokenService.verify( token( "xp-token" ) ) ).thenReturn( new AccessTokenVerification.Verified( claims ) );
        when( grantService.get( ALICE, "grant-1" ) ).thenReturn( Optional.of( grant( RoleRestriction.none() ) ) );
        run();
        verify( chain ).doFilter( request, response );

        final ArgumentCaptor<AuthenticationToken> token = ArgumentCaptor.forClass( AuthenticationToken.class );
        verify( securityService ).authenticate( token.capture() );
        assertThat( token.getValue().getRestriction() ).as( "the grant's current restriction, not the token's" )
            .isEqualTo( RoleRestriction.none() );
    }

    @Test
    void user_gone_or_disabled()
        throws Exception
    {
        when( securityService.authenticate( any() ) ).thenReturn( AuthenticationInfo.unAuthenticated() );
        run();
        verify( response ).sendError( HttpServletResponse.SC_UNAUTHORIZED );
        verify( chain, never() ).doFilter( any(), any() );
    }

    @Test
    void a_token_bound_to_a_key_is_accepted_with_a_proof_for_the_request()
        throws Exception
    {
        final DpopTestKey key = bound();
        dpop( key.proof( "GET", "https://admin.example.com/admin/tool", now.getEpochSecond(), "xp-token" ) );

        run();

        verify( chain ).doFilter( request, response );
        verify( securityService ).authenticate( any() );
        verify( response, never() ).sendError( anyInt() );
    }

    @Test
    void a_proof_is_good_for_one_request()
        throws Exception
    {
        final DpopTestKey key = bound();
        dpop( key.proof( "GET", "https://admin.example.com/admin/tool", now.getEpochSecond(), "xp-token" ) );

        run();
        run();

        verify( chain ).doFilter( request, response );
        assertThat( challenge() ).startsWith( "DPoP error=\"invalid_dpop_proof\"" );
    }

    @Test
    void a_token_bound_to_a_key_is_refused_as_a_bearer_token()
        throws Exception
    {
        bound();

        run();

        assertThat( challenge() ).startsWith( "DPoP error=\"invalid_token\"" )
            .contains( "algs=\"ES256\"" )
            .contains( "resource_metadata=\"https://admin.example.com/.well-known/oauth-protected-resource/admin/tool\"" );
        verify( response ).sendError( HttpServletResponse.SC_UNAUTHORIZED );
        verify( chain, never() ).doFilter( any(), any() );
        verify( securityService, never() ).authenticate( any() );
    }

    @Test
    void a_token_bound_to_a_key_is_refused_without_a_proof_that_holds()
        throws Exception
    {
        final DpopTestKey key = bound();
        final long issuedAt = now.getEpochSecond();
        final String url = "https://admin.example.com/admin/tool";
        final List<String> refused = List.of( "not-a-proof", new DpopTestKey().proof( "GET", url, issuedAt, "xp-token" ),
                                              key.proof( "POST", url, issuedAt, "xp-token" ),
                                              key.proof( "GET", "https://admin.example.com/admin/other", issuedAt, "xp-token" ),
                                              key.proof( "GET", url, issuedAt, "another-token" ), key.proof( "GET", url, issuedAt ),
                                              key.proof( "GET", url, issuedAt - 3600, "xp-token" ) );

        when( request.getHeader( "Authorization" ) ).thenReturn( "DPoP xp-token" );
        when( request.getMethod() ).thenReturn( "GET" );
        run();
        for ( String proof : refused )
        {
            dpop( proof );
            run();
        }

        final ArgumentCaptor<String> challenge = ArgumentCaptor.forClass( String.class );
        verify( response, times( refused.size() + 1 ) ).setHeader( eq( "WWW-Authenticate" ), challenge.capture() );
        assertThat( challenge.getAllValues() ).allSatisfy(
            value -> assertThat( value ).startsWith( "DPoP error=\"invalid_dpop_proof\"" ).contains( "algs=\"ES256\"" ) );
        verify( response, times( refused.size() + 1 ) ).sendError( HttpServletResponse.SC_UNAUTHORIZED );
        verify( chain, never() ).doFilter( any(), any() );
        verify( securityService, never() ).authenticate( any() );
    }

    @Test
    void a_token_must_be_bound_to_the_key_its_grant_is()
        throws Exception
    {
        final DpopTestKey key = bound();
        when( grantService.get( ALICE, "grant-1" ) ).thenReturn( Optional.of( grant( RoleRestriction.none() ) ) );
        dpop( key.proof( "GET", "https://admin.example.com/admin/tool", now.getEpochSecond(), "xp-token" ) );

        run();

        assertThat( challenge() ).startsWith( "DPoP error=\"invalid_token\"" );
        verify( chain, never() ).doFilter( any(), any() );
    }

    @Test
    void a_bearer_token_is_refused_under_the_dpop_scheme()
        throws Exception
    {
        dpop( new DpopTestKey().proof( "GET", "https://admin.example.com/admin/tool", now.getEpochSecond(), "xp-token" ) );

        run();

        assertThat( challenge() ).startsWith( "DPoP error=\"invalid_token\"" );
        verify( response ).sendError( HttpServletResponse.SC_UNAUTHORIZED );
        verify( chain, never() ).doFilter( any(), any() );
    }

    @Test
    void an_invalid_or_foreign_token_under_the_dpop_scheme()
        throws Exception
    {
        when( request.getHeader( "Authorization" ) ).thenReturn( "dpop upstream-jwt" );
        when( accessTokenService.verify( token( "upstream-jwt" ) ) ).thenReturn( new AccessTokenVerification.InvalidIssuer() );
        run();
        verify( chain ).doFilter( request, response );
        verify( response, never() ).sendError( anyInt() );

        when( request.getHeader( "Authorization" ) ).thenReturn( "DPoP xp-token" );
        when( accessTokenService.verify( token( "xp-token" ) ) ).thenReturn( new AccessTokenVerification.Invalid() );
        run();
        assertThat( challenge() ).startsWith( "DPoP error=\"invalid_token\"" );
    }

    /**
     * Binds the token and its grant to a new key, which is returned.
     */
    private DpopTestKey bound()
    {
        final DpopTestKey key = new DpopTestKey();
        when( accessTokenService.verify( token( "xp-token" ) ) ).thenReturn( new AccessTokenVerification.Verified( AccessTokenClaims.create()
                                                                                       .issuer( "xp" )
                                                                                       .subject( ALICE )
                                                                                       .audience( Set.of( "api" ) )
                                                                                       .scope( Set.of( "content:read" ) )
                                                                                       .clientId( "my-cli" )
                                                                                       .grantId( "grant-1" )
                                                                                       .issuedAt( now )
                                                                                       .expiresAt( now.plusSeconds( 3600 ) )
                                                                                       .tokenId( "jti" )
                                                                                       .keyThumbprint( key.thumbprint() )
                                                                                       .build() ) );
        when( grantService.get( ALICE, "grant-1" ) ).thenReturn( Optional.of( Grant.create()
                                                                                  .id( "grant-1" )
                                                                                  .subject( ALICE )
                                                                                  .clientId( "my-cli" )
                                                                                  .scope( Set.of( "content:read" ) )
                                                                                  .audience( Set.of( "api" ) )
                                                                                  .createdAt( now )
                                                                                  .rotatedAt( now )
                                                                                  .expiresAt( now.plusSeconds( 3600 ) )
                                                                                  .keyThumbprint( key.thumbprint() )
                                                                                  .build() ) );
        return key;
    }

    private void dpop( final String proof )
    {
        when( request.getHeader( "Authorization" ) ).thenReturn( "DPoP xp-token" );
        when( request.getMethod() ).thenReturn( "GET" );
        when( request.getHeaders( "DPoP" ) ).thenAnswer( i -> Collections.enumeration( List.of( proof ) ) );
    }

    private String challenge()
        throws Exception
    {
        final ArgumentCaptor<String> challenge = ArgumentCaptor.forClass( String.class );
        verify( response ).setHeader( eq( "WWW-Authenticate" ), challenge.capture() );
        return challenge.getValue();
    }

    private static VerifyAccessTokenParams token( final String token )
    {
        return argThat( params -> params != null && token.equals( params.getToken() ) );
    }
}
