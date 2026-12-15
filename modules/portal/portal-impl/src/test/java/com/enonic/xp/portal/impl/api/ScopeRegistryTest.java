package com.enonic.xp.portal.impl.api;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.admin.tool.AdminToolDescriptor;
import com.enonic.xp.admin.tool.AdminToolDescriptorService;
import com.enonic.xp.admin.tool.AdminToolDescriptors;
import com.enonic.xp.api.ApiDescriptor;
import com.enonic.xp.api.ApiDescriptorService;
import com.enonic.xp.api.ApiDescriptors;
import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.app.Applications;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.descriptor.DescriptorKeys;
import com.enonic.xp.portal.universalapi.UniversalApiHandler;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.token.AccessTokenService;
import com.enonic.xp.security.token.Scope;
import com.enonic.xp.security.token.Scopes;
import com.enonic.xp.site.SiteDescriptor;
import com.enonic.xp.site.SiteService;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostApiFilter;
import com.enonic.xp.webapp.WebappDescriptor;
import com.enonic.xp.webapp.WebappService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ScopeRegistryTest
{
    private static final ApplicationKey ORDERS = ApplicationKey.from( "com.example.orders" );

    private static final ApplicationKey SHOP = ApplicationKey.from( "com.example.shop" );

    private static final String[] XP = {"global", "xp.read", "cms", "cms.read", "app.read", "iam.read"};

    private final ApplicationService applicationService = mock( ApplicationService.class );

    private final ScopeDescriptorService scopeDescriptorService = mock( ScopeDescriptorService.class );

    private final ApiDescriptorService apiDescriptorService = mock( ApiDescriptorService.class );

    private final SiteService siteService = mock( SiteService.class );

    private final WebappService webappService = mock( WebappService.class );

    private final AdminToolDescriptorService adminToolDescriptorService = mock( AdminToolDescriptorService.class );

    private final DynamicUniversalApiHandlerRegistry registry = new DynamicUniversalApiHandlerRegistry();

    private final ScopeRegistry service =
        new ScopeRegistry( applicationService, scopeDescriptorService, apiDescriptorService, registry, siteService, webappService,
                           adminToolDescriptorService, mock( AccessTokenService.class ) );

    private static ApiDescriptor api( final ApplicationKey app, final String name, final String mount, final String... scope )
    {
        final ApiDescriptor.Builder builder = ApiDescriptor.create()
            .key( DescriptorKey.from( app, name ) )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.ADMIN ) );
        Stream.of( scope ).map( id -> id.contains( ":" ) ? id : app + ":" + id ).forEach( builder::scope );
        if ( mount != null )
        {
            builder.mount( mount );
        }
        return builder.build();
    }

    private static Scope scope( final ApplicationKey application, final String id, final String... includes )
    {
        return Scope.create().id( id ).application( application ).includes( List.of( includes ) ).build();
    }

    private static VirtualHost mapping( final String connector, final String target )
    {
        final VirtualHost mapping = mock( VirtualHost.class );
        when( mapping.getConnector() ).thenReturn( connector );
        when( mapping.getTarget() ).thenReturn( target );
        return mapping;
    }

    private List<String> servedBy( final String connector, final String target )
    {
        return List.copyOf( service.getScopes( List.of( mapping( connector, target ) ), false ).getIds() );
    }

    /**
     * Orders has a web API, a management API, an API its web application mounts and one nothing mounts; shop has an API
     * its site mounts and one an admin tool mounts. Each API takes a scope of its application; orders' all includes its
     * read and write, and a handler registered with XP accepts XP's repository scopes on the management endpoint.
     */
    @BeforeEach
    void setUp()
    {
        final Application orders = mock( Application.class );
        when( orders.getKey() ).thenReturn( ORDERS );
        final Application shop = mock( Application.class );
        when( shop.getKey() ).thenReturn( SHOP );
        when( applicationService.getInstalledApplications() ).thenReturn( Applications.from( orders, shop ) );
        when( apiDescriptorService.getByApplication( ORDERS ) ).thenReturn(
            ApiDescriptors.from( api( ORDERS, "web", "web", "read" ), api( ORDERS, "webwrite", "web", "write" ), api( ORDERS, "ops", "management", "run" ),
                                 api( ORDERS, "app", null, "use" ), api( ORDERS, "loose", null, "x" ), api( ORDERS, "plain", "web" ) ) );
        when( apiDescriptorService.getByApplication( SHOP ) ).thenReturn(
            ApiDescriptors.from( api( SHOP, "cart", null, "edit" ), api( SHOP, "tool", null, "admin" ) ) );

        final String prefix = ORDERS + ":";
        when( scopeDescriptorService.getByApplication( any() ) ).thenReturn( Scopes.empty() );
        when( scopeDescriptorService.getByApplication( ORDERS ) ).thenReturn(
            Scopes.from( scope( ORDERS, prefix + "all", prefix + "read", prefix + "write" ), scope( ORDERS, prefix + "read" ),
                         scope( ORDERS, prefix + "write" ), scope( ORDERS, prefix + "run" ), scope( ORDERS, prefix + "use" ),
                         scope( ORDERS, prefix + "x" ) ) );
        when( scopeDescriptorService.getByApplication( SHOP ) ).thenReturn(
            Scopes.from( scope( SHOP, SHOP + ":edit" ), scope( SHOP, SHOP + ":admin" ) ) );

        final WebappDescriptor webapp = mock( WebappDescriptor.class );
        when( webapp.getApiMounts() ).thenReturn( DescriptorKeys.from( DescriptorKey.from( ORDERS, "app" ) ) );
        when( webappService.getDescriptor( ORDERS ) ).thenReturn( webapp );
        final SiteDescriptor site = mock( SiteDescriptor.class );
        when( site.getApiMounts() ).thenReturn( DescriptorKeys.from( DescriptorKey.from( SHOP, "cart" ) ) );
        when( siteService.getDescriptor( SHOP ) ).thenReturn( site );
        final AdminToolDescriptor tool = mock( AdminToolDescriptor.class );
        when( tool.getApiMounts() ).thenReturn( DescriptorKeys.from( DescriptorKey.from( SHOP, "tool" ) ) );
        when( adminToolDescriptorService.getAll() ).thenReturn( AdminToolDescriptors.from( List.of( tool ) ) );

        registry.addApiHandler( new SnapshotLikeHandler(),
                                Map.of( "key", "server:snapshot", "allowedPrincipals", "role:system.admin", "mount", "management" ) );
    }

    /**
     * A handler as the management APIs are: registered without a scope, supporting the global scopes.
     */
    private static final class SnapshotLikeHandler
        implements UniversalApiHandler
    {
        @Override
        public Set<String> getSupportedScopes()
        {
            return Set.of( "xp.read", "global" );
        }

        @Override
        public WebResponse handle( final WebRequest request )
        {
            return WebResponse.create().build();
        }
    }

    @Test
    void a_handler_no_mapping_serves_is_not_asked_for_its_scopes()
    {
        final UniversalApiHandler other = mock( UniversalApiHandler.class );
        when( other.getSupportedScopes() ).thenThrow( new IllegalStateException( "not to be asked" ) );
        registry.addApiHandler( other, Map.of( "key", "server:other", "allowedPrincipals", "role:system.admin", "mount", "management" ) );

        assertThat( servedBy( DispatchConstants.WEB_CONNECTOR, "/api" ) ).containsExactly( "global", "com.example.orders:all", "com.example.orders:read",
                                                                                         "com.example.orders:write" );
    }

    private static VirtualHost mapping( final String connector, final String target, final String apiFilter )
    {
        final VirtualHost mapping = mapping( connector, target );
        when( mapping.getApiFilter() ).thenReturn( Optional.of( VirtualHostApiFilter.parse( apiFilter ) ) );
        return mapping;
    }

    @Test
    void a_mapping_supports_no_scopes_of_an_api_its_filter_rejects()
    {
        final String management = DispatchConstants.MANAGEMENT_CONNECTOR;
        assertThat( service.getScopes( List.of( mapping( management, "/", "com.example.orders:*" ) ), false ).getIds() ).containsExactly(
            "global", "com.example.orders:run" );
        assertThat( service.getScopes( List.of( mapping( management, "/", "!server:snapshot, *" ) ), false ).getIds() ).containsExactly(
            "global", "com.example.orders:run" );
        assertThat( service.getScopes( List.of( mapping( management, "/", "server:*" ) ), false ).getIds() ).containsExactly( "global", "xp.read" );
    }

    @Test
    void a_challenge_names_the_scopes_a_handler_supports_without_the_global_one()
    {
        final VirtualHost management = mapping( DispatchConstants.MANAGEMENT_CONNECTOR, "/" );

        assertThat( service.getChallengeScopes( management, "/server:snapshot/list" ) ).containsExactly( "xp.read" );
        assertThat( service.getChallengeScopes( mapping( DispatchConstants.MANAGEMENT_CONNECTOR, "/", "!server:snapshot, *" ),
                                                "/server:snapshot/list" ) ).as( "an API the filter rejects" ).isEmpty();
    }

    @Test
    void a_handler_a_mappings_filter_rejects_is_not_asked_for_its_scopes()
    {
        final UniversalApiHandler rejected = mock( UniversalApiHandler.class );
        when( rejected.getSupportedScopes() ).thenThrow( new IllegalStateException( "not to be asked" ) );
        registry.addApiHandler( rejected, Map.of( "key", "server:other", "allowedPrincipals", "role:system.admin", "mount", "management" ) );

        assertThat( service.getScopes( List.of( mapping( DispatchConstants.MANAGEMENT_CONNECTOR, "/", "!server:other, *" ) ),
                                       false ).getIds() ).containsExactly( "global", "xp.read", "com.example.orders:run" );
    }

    @Test
    void an_api_one_mapping_rejects_still_counts_where_another_serves_it()
    {
        final String management = DispatchConstants.MANAGEMENT_CONNECTOR;
        assertThat( service.getScopes( List.of( mapping( management, "/", "com.example.orders:*" ), mapping( management, "/server:snapshot" ) ),
                                       false ).getIds() ).containsExactly( "global", "xp.read", "com.example.orders:run" );
    }

    @Test
    void every_defined_scope_xps_first()
    {
        final List<String> all = new java.util.ArrayList<>( List.of( XP ) );
        all.addAll( List.of( "com.example.orders:all", "com.example.orders:read", "com.example.orders:write", "com.example.orders:run",
                             "com.example.orders:use", "com.example.orders:x", "com.example.shop:edit", "com.example.shop:admin" ) );
        assertThat( service.getScopes().getIds() ).containsExactlyElementsOf( all );
    }

    @Test
    void a_mapping_supports_the_scopes_its_apis_support_and_those_that_include_them()
    {
        final String web = DispatchConstants.WEB_CONNECTOR;
        final String[] ordersWeb = {"global", "com.example.orders:all", "com.example.orders:read", "com.example.orders:write"};
        assertThat( servedBy( web, "/api" ) ).containsExactly( ordersWeb );
        assertThat( servedBy( web, "/api/com.example.orders:web" ) ).containsExactly( "global", "com.example.orders:all", "com.example.orders:read" );
        assertThat( servedBy( web, "/api/com.example.orders:webwrite" ) ).containsExactly( "global", "com.example.orders:all", "com.example.orders:write" );
        assertThat( servedBy( web, "/api/com.example.orders:plain" ) ).isEmpty();
        assertThat( servedBy( web, "/webapp/com.example.orders" ) ).containsExactly( "global", "com.example.orders:use" );
        assertThat( servedBy( web, "/webapp/com.example.shop" ) ).isEmpty();
        assertThat( servedBy( web, "/webapp" ) ).as( "every web application" ).containsExactly( "global", "com.example.orders:use" );
        assertThat( servedBy( web, "/site/shop/master/store" ) ).containsExactly( "global", "com.example.shop:edit" );
        assertThat( servedBy( web, "/admin" ) ).containsExactly( "global", "com.example.shop:edit", "com.example.shop:admin" );
        assertThat( servedBy( web, "/" ) ).as( "everything mounted somewhere on the web endpoint" )
            .containsExactly( "global", "com.example.orders:all", "com.example.orders:read", "com.example.orders:write", "com.example.orders:use",
                              "com.example.shop:edit", "com.example.shop:admin" );
        assertThat( servedBy( web, "/apis" ) ).isEmpty();
    }

    @Test
    void the_management_and_statistics_endpoints()
    {
        final String[] management = {"global", "xp.read", "com.example.orders:run"};
        assertThat( servedBy( DispatchConstants.MANAGEMENT_CONNECTOR, "/" ) ).containsExactly( management );
        assertThat( servedBy( DispatchConstants.MANAGEMENT_CONNECTOR, "/api" ) ).containsExactly( management );
        assertThat( servedBy( DispatchConstants.MANAGEMENT_CONNECTOR, "/server:snapshot" ) ).as( "a mapping onto one API" )
            .containsExactly( "global", "xp.read" );
        assertThat( servedBy( DispatchConstants.MANAGEMENT_CONNECTOR, "/server:snapshot/restore" ) ).containsExactly( "global", "xp.read" );
        assertThat( servedBy( DispatchConstants.MANAGEMENT_CONNECTOR, "/com.example.orders:ops" ) ).containsExactly( "global", "com.example.orders:run" );
        assertThat( servedBy( DispatchConstants.MANAGEMENT_CONNECTOR, "/server:other" ) ).isEmpty();
        assertThat( servedBy( DispatchConstants.STATISTICS_CONNECTOR, "/" ) ).isEmpty();
        assertThat( service.getScopes( List.of(), true ).getIds() ).as( "the management endpoint without a mapping of its own" )
            .containsExactly( management );
    }

    @Test
    void the_scopes_of_all_apis_include_those_of_apis_that_nothing_mounts()
    {
        assertThat( service.getScopesOfAllApis().getIds() ).containsExactly( "global", "xp.read", "com.example.orders:all",
                                                                              "com.example.orders:read", "com.example.orders:write",
                                                                              "com.example.orders:run", "com.example.orders:use",
                                                                              "com.example.orders:x", "com.example.shop:edit",
                                                                              "com.example.shop:admin" );
    }

    @Test
    void several_mappings_support_what_any_of_them_does()
    {
        assertThat( service.getScopes( List.of( mapping( DispatchConstants.WEB_CONNECTOR, "/webapp/com.example.orders" ),
                                                mapping( DispatchConstants.WEB_CONNECTOR, "/site/shop/master" ) ), false ).getIds() ).containsExactly(
            "global", "com.example.orders:use", "com.example.shop:edit" );
        assertThat( service.getScopes( List.of(), false ) ).isEmpty();
    }
}
