package com.enonic.xp.portal.impl.api;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.admin.tool.AdminToolDescriptorService;
import com.enonic.xp.admin.tool.AdminToolDescriptors;
import com.enonic.xp.api.ApiDescriptor;
import com.enonic.xp.api.ApiDescriptorService;
import com.enonic.xp.api.ApiDescriptors;
import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.app.Applications;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AccessTokenInfo;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.security.token.AccessTokenService;
import com.enonic.xp.security.token.GrantedScope;
import com.enonic.xp.security.token.Scope;
import com.enonic.xp.security.token.Scopes;
import com.enonic.xp.site.SiteService;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.webapp.WebappService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Applications name their scopes as they like, so two may use one id. Orders and bookings each define {@code read} and
 * have a web API that takes it; orders' {@code orders} includes its {@code read}. Bookings has a second API, which takes
 * orders' {@code orders} and XP's {@code cms.read}, and a third takes a scope nobody defines.
 */
class ScopeRegistryNamesTest
{
    private static final ApplicationKey ORDERS = ApplicationKey.from( "com.example.orders" );

    private static final ApplicationKey BOOKINGS = ApplicationKey.from( "com.example.bookings" );

    private static final ApplicationKey PLAIN = ApplicationKey.from( "com.example.plain" );

    private final ApplicationService applicationService = mock( ApplicationService.class );

    private final ScopeDescriptorService scopeDescriptorService = mock( ScopeDescriptorService.class );

    private final ApiDescriptorService apiDescriptorService = mock( ApiDescriptorService.class );

    private final AdminToolDescriptorService adminToolDescriptorService = mock( AdminToolDescriptorService.class );

    private final AccessTokenService accessTokenService = mock( AccessTokenService.class );

    private final ScopeRegistry service =
        new ScopeRegistry( applicationService, scopeDescriptorService, apiDescriptorService, new DynamicUniversalApiHandlerRegistry(),
                           mock( SiteService.class ), mock( WebappService.class ), adminToolDescriptorService, accessTokenService );

    private static Scope scope( final ApplicationKey application, final String id, final String... includes )
    {
        return Scope.create().id( id ).application( application ).includes( List.of( includes ) ).build();
    }

    private static ApiDescriptor api( final ApplicationKey application, final String name, final String... scopes )
    {
        final ApiDescriptor.Builder builder = ApiDescriptor.create()
            .key( DescriptorKey.from( application, name ) )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.ADMIN ) )
            .mount( "web" );
        return ( scopes.length == 1 ? builder.scope( scopes[0] ) : builder.supportedScopes( scopes ) ).build();
    }

    private static Application application( final ApplicationKey key )
    {
        final Application application = mock( Application.class );
        when( application.getKey() ).thenReturn( key );
        return application;
    }

    private Scopes servedBy( final String... targets )
    {
        return service.getScopes( List.of( targets ).stream().map( target -> {
            final VirtualHost mapping = mock( VirtualHost.class );
            when( mapping.getConnector() ).thenReturn( DispatchConstants.WEB_CONNECTOR );
            when( mapping.getTarget() ).thenReturn( target );
            return mapping;
        } ).toList(), false );
    }

    private static <T> T withToken( final Callable<T> call, final String... scope )
    {
        return withTokenOf( "xp", call, scope );
    }

    private static <T> T withGrant( final Callable<T> call, final Map<String, ApplicationKey> applications, final String... scope )
    {
        final AuthenticationInfo authInfo = AuthenticationInfo.create()
            .user( User.create().key( PrincipalKey.from( "user:system:alice" ) ).login( "alice" ).build() )
            .accessToken( AccessTokenInfo.create()
                              .issuer( "xp" )
                              .grantId( "grant-1" )
                              .grantedScopes( List.of( scope ).stream().map( GrantedScope::of ).toList() )
                              .grantedScopes( applications.entrySet()
                                                  .stream()
                                                  .map( entry -> GrantedScope.of( entry.getKey(), entry.getValue() ) )
                                                  .toList() )
                              .build() )
            .build();
        return ContextBuilder.copyOf( ContextAccessor.current() ).authInfo( authInfo ).build().callWith( call );
    }

    private static <T> T withTokenOf( final String issuer, final Callable<T> call, final String... scope )
    {
        final AuthenticationInfo authInfo = AuthenticationInfo.create()
            .user( User.create().key( PrincipalKey.from( "user:system:alice" ) ).login( "alice" ).build() )
            .accessToken( AccessTokenInfo.create().issuer( issuer ).grantedScopes( List.of( scope ).stream().map( GrantedScope::of ).toList() ).build() )
            .build();
        return ContextBuilder.copyOf( ContextAccessor.current() ).authInfo( authInfo ).build().callWith( call );
    }

    @BeforeEach
    void setUp()
    {
        final Applications applications = Applications.from( application( ORDERS ), application( BOOKINGS ), application( PLAIN ) );
        when( applicationService.getInstalledApplications() ).thenReturn( applications );
        when( accessTokenService.getIssuer() ).thenReturn( "xp" );
        when( adminToolDescriptorService.getAll() ).thenReturn( AdminToolDescriptors.from( List.of() ) );
        when( scopeDescriptorService.getByApplication( any() ) ).thenReturn( Scopes.empty() );
        when( scopeDescriptorService.getByApplication( ORDERS ) ).thenReturn(
            Scopes.from( scope( ORDERS, "orders", "read" ), scope( ORDERS, "read", "orders.detail" ), scope( ORDERS, "orders.detail" ) ) );
        when( scopeDescriptorService.getByApplication( BOOKINGS ) ).thenReturn( Scopes.from( scope( BOOKINGS, "read" ) ) );
        when( apiDescriptorService.getByApplication( any() ) ).thenReturn( ApiDescriptors.empty() );
        when( apiDescriptorService.getByApplication( ORDERS ) ).thenReturn( ApiDescriptors.from( api( ORDERS, "api", "read" ), api( ORDERS, "detail", "orders.detail" ) ) );
        when( apiDescriptorService.getByApplication( BOOKINGS ) ).thenReturn(
            ApiDescriptors.from( api( BOOKINGS, "api", "read" ), api( BOOKINGS, "shared", "orders", "cms.read" ),
                                 api( BOOKINGS, "loose", "nobodys" ) ) );
        when( apiDescriptorService.getByApplication( PLAIN ) ).thenReturn( ApiDescriptors.from( api( PLAIN, "api", "read" ) ) );
    }

    @Test
    void every_defined_scope_though_an_id_comes_twice()
    {
        assertThat( service.getScopes().stream().filter( scope -> scope.getApplication() != ApplicationKey.SYSTEM ) ).extracting(
            Scope::getId ).containsExactly( "orders", "read", "orders.detail", "read" );
    }

    @Test
    void an_id_two_applications_define_is_each_ones_own_where_only_one_is_served()
    {
        final Scopes orders = servedBy( "/api/com.example.orders:api" );
        assertThat( orders.getIds() ).containsExactly( "global", "orders", "read" );
        assertThat( orders.get( "read" ).orElseThrow().getApplication() ).isEqualTo( ORDERS );

        final Scopes bookings = servedBy( "/api/com.example.bookings:api" );
        assertThat( bookings.getIds() ).containsExactly( "global", "read" );
        assertThat( bookings.get( "read" ).orElseThrow().getApplication() ).isEqualTo( BOOKINGS );
    }

    @Test
    void an_id_two_applications_define_is_not_offered_where_both_are_served()
    {
        assertThat( servedBy( "/api/com.example.orders:api", "/api/com.example.bookings:api" ).getIds() ).as( "two mappings" )
            .containsExactly( "global", "orders" );
        assertThat( servedBy( "/api" ).getIds() ).as( "one mapping, with the scopes of the other APIs" )
            .containsExactly( "global", "xp.read", "cms", "cms.read", "orders", "orders.detail" );
    }

    @Test
    void an_id_that_two_applications_define_is_no_scope_of_all_apis_though_one_of_them_has_no_api()
    {
        when( apiDescriptorService.getByApplication( BOOKINGS ) ).thenReturn( ApiDescriptors.empty() );
        when( apiDescriptorService.getByApplication( PLAIN ) ).thenReturn( ApiDescriptors.empty() );

        final Scopes scopes = service.getScopesOfAllApis();

        assertThat( scopes.getIds() ).containsExactly( "global", "orders", "orders.detail" );
        assertThat( scopes.get( "global" ).orElseThrow().getIncludes() ).containsExactlyInAnyOrder( "orders", "orders.detail" );
    }

    @Test
    void an_id_that_two_served_applications_define_is_not_offered()
    {
        assertThat( service.getScopes( List.of(), false ) ).isEmpty();
        assertThat( servedBy( "/api/com.example.orders:api" ).getIds() ).contains( "read" );
        assertThat( servedBy( "/api/com.example.orders:api", "/api/com.example.bookings:api" ).getIds() ).isNotEmpty().doesNotContain( "read" );
        assertThat( servedBy( "/api" ).getIds() ).isNotEmpty().doesNotContain( "read" );
    }

    @Test
    void an_id_is_not_offered_where_a_scope_of_another_application_includes_its_other_definition()
    {
        assertThat( servedBy( "/api/com.example.bookings:shared" ).getIds() ).as( "orders' orders includes its read" )
            .isNotEmpty()
            .doesNotContain( "read" );
    }

    @Test
    void a_scope_lists_all_it_includes_though_one_between_is_not_offered()
    {
        final Scopes offered = servedBy( "/api" );

        assertThat( offered.get( "orders" ).orElseThrow().getIncludes() ).containsExactlyInAnyOrder( "read", "orders.detail" );
        assertThat( offered.expand( Set.of( "orders" ) ) ).contains( "orders.detail" );
    }

    @Test
    void an_api_may_take_a_scope_of_xps_or_of_the_one_other_application_that_defines_it()
    {
        assertThat( servedBy( "/api/com.example.bookings:shared" ).getIds() ).containsExactly( "global", "xp.read", "cms", "cms.read", "orders" );
    }

    @Test
    void an_id_several_other_applications_define_names_none_of_them()
    {
        assertThat( servedBy( "/api/com.example.plain:api" ) ).isEmpty();
        assertThat( withToken( () -> service.hasScope( PLAIN, "read" ), "read", "orders" ) ).isFalse();
        assertThat( withToken( () -> service.hasScope( "read" ), "read", "orders" ) ).isFalse();
    }

    @Test
    void an_id_several_applications_define_is_no_scope_of_a_token_another_issuer_issued()
    {
        final String other = "https://idp.example.com";

        assertThat( withToken( () -> service.hasScope( BOOKINGS, "read" ), "read" ) ).as( "a token of this XP" ).isTrue();
        assertThat( withTokenOf( other, () -> service.hasScope( BOOKINGS, "read" ), "read" ) ).isFalse();
        assertThat( withTokenOf( other, () -> service.hasScope( ORDERS, "read" ), "read" ) ).isFalse();
        assertThat( withTokenOf( other, () -> service.hasScope( ORDERS, "read" ), "orders" ) ).as( "included by a scope of one application" )
            .isTrue();
        assertThat( withTokenOf( other, () -> service.hasScope( ORDERS, "orders.detail" ), "orders.detail" ) ).isTrue();
        assertThat( withTokenOf( other, () -> service.hasScope( BOOKINGS, "read" ), "global" ) ).isTrue();
    }

    @Test
    void a_scope_granted_as_one_applications_is_not_anothers()
    {
        assertThat( withGrant( () -> service.hasScope( ORDERS, "read" ), Map.of( "read", ORDERS ), "read" ) ).isTrue();
        assertThat( withGrant( () -> service.hasScope( BOOKINGS, "read" ), Map.of( "read", ORDERS ), "read" ) ).isFalse();
        assertThat( withGrant( () -> service.hasScope( ORDERS, "read" ), Map.of( "orders", ORDERS ), "orders" ) ).as(
            "included by a scope of the application" ).isTrue();
        assertThat( withGrant( () -> service.hasScope( BOOKINGS, "read" ), Map.of( "orders", ORDERS ), "orders" ) ).isFalse();
        assertThat( withGrant( () -> service.hasScope( ORDERS, "read" ), Map.of( "read", ApplicationKey.SYSTEM ), "read" ) ).as(
            "granted as a scope of XP" ).isFalse();
        assertThat( withGrant( () -> service.hasScope( ORDERS, "cms.read" ), Map.of( "cms.read", ApplicationKey.SYSTEM ), "cms.read" ) ).as(
            "a scope of XP" ).isTrue();
        assertThat( withGrant( () -> service.hasScope( BOOKINGS, "read" ), Map.of(), "global" ) ).isTrue();
    }

    @Test
    void the_global_scope_is_offered_wherever_any_is_and_includes_them_all()
    {
        final Scopes offered = servedBy( "/api" );

        assertThat( offered.expand( Set.of( "global" ) ) ).containsAll( offered.getIds() );
        assertThat( servedBy( "/api/com.example.orders:api" ).expand( Set.of( "global" ) ) ).contains( "orders", "read" );
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "read" ), "global" ) ).isTrue();
        assertThat( withToken( () -> service.hasScope( PLAIN, "read" ), "global" ) ).isTrue();
    }

    @Test
    void the_scopes_a_challenge_names_for_an_api()
    {
        when( apiDescriptorService.getByKey( any() ) ).thenAnswer( invocation -> {
            final DescriptorKey key = invocation.getArgument( 0 );
            return apiDescriptorService.getByApplication( key.getApplicationKey() )
                .stream()
                .filter( api -> api.getKey().equals( key ) )
                .findFirst()
                .orElse( null );
        } );
        final VirtualHost orders = mapping( "/api/com.example.orders:api" );
        final VirtualHost all = mapping( "/api" );

        assertThat( service.getChallengeScopes( orders, "/api/com.example.orders:api/list" ) ).containsExactly( "read" );
        assertThat( service.getChallengeScopes( all, "/api/com.example.orders:detail" ) ).containsExactly( "orders.detail" );
        assertThat( service.getChallengeScopes( all, "/site/shop/_/com.example.orders:detail/1" ) ).containsExactly( "orders.detail" );
        assertThat( service.getChallengeScopes( all, "/api/com.example.orders:api" ) ).as( "an ambiguous scope" ).isEmpty();
        assertThat( service.getChallengeScopes( all, "/api/com.example.bookings:shared" ) ).as( "every scope it supports" )
            .containsExactly( "cms.read", "orders" );
        assertThat( service.getChallengeScopes( all, "/api/com.example.orders:none" ) ).as( "no such API" ).isEmpty();
        assertThat( service.getChallengeScopes( all, "/some/page:1" ) ).as( "no API in the path" ).isEmpty();
        assertThat( service.getChallengeScopes( all, "/" ) ).isEmpty();
    }

    private static VirtualHost mapping( final String target )
    {
        final VirtualHost mapping = mock( VirtualHost.class );
        when( mapping.getConnector() ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( mapping.getTarget() ).thenReturn( target );
        return mapping;
    }

    @Test
    void a_scope_nobody_defines_is_not_offered()
    {
        assertThat( servedBy( "/api/com.example.bookings:loose" ) ).isEmpty();
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "nobodys" ), "nobodys" ) ).isTrue();
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "nobodys" ), "read" ) ).isFalse();
    }

    @Test
    void a_scope_includes_only_scopes_of_its_own_application()
    {
        assertThat( withToken( () -> service.hasScope( ORDERS, "read" ), "orders" ) ).as( "orders' own read" ).isTrue();
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "read" ), "orders" ) ).as( "bookings' read is another" ).isFalse();
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "read" ), "read" ) ).isTrue();
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "orders" ), "orders" ) ).as( "the one application's that defines it" )
            .isTrue();
        assertThat( withToken( () -> service.hasScope( "orders" ), "orders" ) ).isTrue();
    }

    @Test
    void xps_scopes_are_read_the_same_whoever_asks()
    {
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "cms.read" ), "cms" ) ).isTrue();
        assertThat( withToken( () -> service.hasScope( "cms.read" ), "cms" ) ).isTrue();
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "cms" ), "cms.read", "orders", "read" ) ).isFalse();
    }

    @Test
    void a_request_without_a_token_is_not_limited_by_scopes()
    {
        assertThat( service.hasScope( PLAIN, "read" ) ).isTrue();
        assertThat( service.hasScope( "read" ) ).isTrue();
        assertThat( Set.of( service.hasScope( BOOKINGS, "anything" ) ) ).containsExactly( true );
    }
}
