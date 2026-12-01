package com.enonic.xp.portal.impl.handler.api;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.api.ApiDescriptor;
import com.enonic.xp.api.ApiDescriptorService;
import com.enonic.xp.api.ApiDescriptors;
import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.app.Applications;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.portal.impl.api.ApiConfig;
import com.enonic.xp.portal.impl.api.DynamicUniversalApiHandlerRegistry;
import com.enonic.xp.portal.universalapi.OperationScoped;
import com.enonic.xp.portal.universalapi.UniversalApiHandler;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.server.RunMode;
import com.enonic.xp.server.RunModeSupport;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.handler.WebHandlerChain;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostApiFilter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class ApiIndexHandlerTest
{
    private ApiIndexHandler handler;

    private ApplicationService applicationService;

    private ApiDescriptorService apiDescriptorService;

    private DynamicUniversalApiHandlerRegistry universalApiHandlerRegistry;

    private ApiConfig apiConfig;

    @BeforeEach
    void setUp()
    {
        this.applicationService = mock( ApplicationService.class );
        this.apiDescriptorService = mock( ApiDescriptorService.class );
        this.universalApiHandlerRegistry = new DynamicUniversalApiHandlerRegistry();

        this.handler = new ApiIndexHandler( this.applicationService, this.apiDescriptorService, this.universalApiHandlerRegistry );
        this.apiConfig = mock( ApiConfig.class, invocation -> invocation.getMethod().getDefaultValue() );
        this.handler.activate( apiConfig );
    }

    private static final class OperationScopedHandler
        implements UniversalApiHandler, OperationScoped
    {
        @Override
        public Set<String> getOperationScopes()
        {
            return Set.of( "repo", "read:repo" );
        }

        @Override
        public Set<String> getRequiredScopes( final WebRequest request )
        {
            return Set.of( "repo" );
        }

        @Override
        public WebResponse handle( final WebRequest request )
        {
            return WebResponse.create().build();
        }
    }

    @Test
    void testScopesOfJavaHandlers()
        throws Exception
    {
        when( this.applicationService.getInstalledApplications() ).thenReturn( Applications.empty() );
        universalApiHandlerRegistry.addApiHandler( new OperationScopedHandler(),
                                                   Map.of( "key", "server:repo", "mount", "web", "allowedPrincipals",
                                                           RoleKeys.ADMIN.toString() ) );
        universalApiHandlerRegistry.addApiHandler( request -> WebResponse.create().build(),
                                                   Map.of( "key", "myapp:orders", "mount", "web", "allowedPrincipals",
                                                           RoleKeys.EVERYONE.toString(), "scopes", new String[]{"myapp:write", "myapp:read"} ) );
        universalApiHandlerRegistry.addApiHandler( request -> WebResponse.create().build(),
                                                   Map.of( "key", "myapp:plain", "mount", "web", "allowedPrincipals",
                                                           RoleKeys.EVERYONE.toString() ) );

        final WebResponse webResponse = this.handler.doHandle( new WebRequest(), WebResponse.create().build(), mock( WebHandlerChain.class ) );

        @SuppressWarnings("unchecked") final List<Map<String, Object>> resources =
            ( (Map<String, List<Map<String, Object>>>) webResponse.getBody() ).get( "resources" );
        assertEquals( List.of( "read:repo", "repo" ), resources.get( 0 ).get( "scopes" ), "the scopes its operations take" );
        assertEquals( List.of( "myapp:read", "myapp:write" ), resources.get( 1 ).get( "scopes" ), "the scopes it is registered with" );
        assertEquals( List.of(), resources.get( 2 ).get( "scopes" ) );
    }

    @Test
    void testHandlerThatIsNotListedIsNotAskedForItsScopes()
        throws Exception
    {
        when( this.applicationService.getInstalledApplications() ).thenReturn( Applications.empty() );
        final OperationScopedHandler listed = new OperationScopedHandler();
        universalApiHandlerRegistry.addApiHandler( listed, Map.of( "key", "server:repo", "mount", "web", "allowedPrincipals",
                                                                   RoleKeys.ADMIN.toString() ) );
        final UniversalApiHandler managementOnly = mock( UniversalApiHandler.class, withSettings().extraInterfaces( OperationScoped.class ) );
        when( ( (OperationScoped) managementOnly ).getOperationScopes() ).thenThrow( new IllegalStateException( "not to be asked" ) );
        universalApiHandlerRegistry.addApiHandler( managementOnly, Map.of( "key", "server:dump", "mount", "management", "allowedPrincipals",
                                                                           RoleKeys.ADMIN.toString() ) );

        final WebResponse webResponse = this.handler.doHandle( new WebRequest(), WebResponse.create().build(), mock( WebHandlerChain.class ) );

        @SuppressWarnings("unchecked") final List<Map<String, Object>> resources =
            ( (Map<String, List<Map<String, Object>>>) webResponse.getBody() ).get( "resources" );
        assertEquals( List.of( "server:repo" ), resources.stream().map( resource -> resource.get( "descriptor" ) ).toList() );
    }

    @Test
    void testOrder()
    {
        assertEquals( -49, this.handler.getOrder() );
    }

    @Test
    void testCanHandle_dev()
    {
        RunModeSupport.set( RunMode.DEV );

        final WebRequest webRequest1 = new WebRequest();
        webRequest1.setRawPath( "/api" );
        assertTrue( this.handler.canHandle( webRequest1 ) );

        final WebRequest webRequest2 = new WebRequest();
        webRequest2.setRawPath( "/admin/api" );
        assertFalse( this.handler.canHandle( webRequest2 ) );

        final WebRequest webRequest3 = new WebRequest();
        webRequest3.setRawPath( "/adm/api" );
        assertFalse( this.handler.canHandle( webRequest3 ) );

        final WebRequest webRequest4 = new WebRequest();
        webRequest4.setRawPath( "/api/" );
        assertTrue( this.handler.canHandle( webRequest4 ) );

        final WebRequest webRequest5 = new WebRequest();
        webRequest5.setRawPath( "/path" );
        assertFalse( this.handler.canHandle( webRequest5 ) );

        when( apiConfig.api_index_enabled() ).thenReturn( "on" );
        this.handler.activate( apiConfig );
        final WebRequest webRequest6 = new WebRequest();
        webRequest6.setRawPath( "/api" );
        assertTrue( this.handler.canHandle( webRequest6 ) );
    }

    @Test
    void testCanHandle_prod()
    {
        RunModeSupport.set( RunMode.PROD );

        final WebRequest webRequest7 = new WebRequest();
        webRequest7.setRawPath( "/api" );
        assertFalse( this.handler.canHandle( webRequest7 ) );

        final WebRequest webRequest7a = new WebRequest();
        webRequest7a.setRawPath( "/api/" );
        assertFalse( this.handler.canHandle( webRequest7a ) );

        when( apiConfig.api_index_enabled() ).thenReturn( "off" );
        this.handler.activate( apiConfig );
        final WebRequest webRequest8 = new WebRequest();
        webRequest8.setRawPath( "/api" );
        assertFalse( this.handler.canHandle( webRequest8 ) );

        final WebRequest webRequest8a = new WebRequest();
        webRequest8a.setRawPath( "/api/" );
        assertFalse( this.handler.canHandle( webRequest8a ) );

        when( apiConfig.api_index_enabled() ).thenReturn( "on" );
        this.handler.activate( apiConfig );
        final WebRequest webRequest9 = new WebRequest();
        webRequest9.setRawPath( "/api" );
        assertTrue( this.handler.canHandle( webRequest9 ) );

        final WebRequest webRequest9a = new WebRequest();
        webRequest9a.setRawPath( "/api/" );
        assertTrue( this.handler.canHandle( webRequest9a ) );
    }

    @Test
    void testDoHandle()
        throws Exception
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "myapplication" );
        final Application application = mock( Application.class );

        when( application.getKey() ).thenReturn( applicationKey );
        when( this.applicationService.getInstalledApplications() ).then( invocationOnMock -> Applications.from( application ) );

        final ApiDescriptors apiDescriptors = ApiDescriptors.from( ApiDescriptor.create()
                                                                       .key( DescriptorKey.from( applicationKey, "myapi" ) )
                                                                       .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
                                                                       .build(), ApiDescriptor.create()
                                                                       .key( DescriptorKey.from( applicationKey, "myapi2" ) )
                                                                       .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
                                                                       .mount( "web" )
                                                                       .build() );

        when( this.apiDescriptorService.getByApplication( eq( applicationKey ) ) ).thenReturn( apiDescriptors );

        universalApiHandlerRegistry.addApiHandler( request -> WebResponse.create().build(),
                                                   Map.of( "key", "admin:extension", "title", "Display Name", "description",
                                                           "Brief description", "documentationUrl", "https://docs.enonic.com", "mount",
                                                           new String[]{"web", "management"}, "allowedPrincipals",
                                                           RoleKeys.EVERYONE.toString() ) );

        universalApiHandlerRegistry.addApiHandler( request -> WebResponse.create().build(),
                                                   Map.of( "key", "admin:event", "title", "Event API", "description", "Event API",
                                                           "documentationUrl", "https://docs.enonic.com", "allowedPrincipals",
                                                           RoleKeys.ADMIN_LOGIN.toString() ) );

        WebResponse webResponse = this.handler.doHandle( new WebRequest(), WebResponse.create().build(), mock( WebHandlerChain.class ) );

        assertEquals( HttpStatus.OK, webResponse.getStatus() );
        final Object body = webResponse.getBody();
        assertInstanceOf( Map.class, body );

        final Map<String, List<Map<String, Object>>> objectAsMap = (Map<String, List<Map<String, Object>>>) body;
        assertTrue( objectAsMap.containsKey( "resources" ) );

        final List<Map<String, Object>> resources = objectAsMap.get( "resources" );
        assertEquals( 2, resources.size() );

        final Map<String, Object> dynamicApiResource = resources.get( 0 );

        assertEquals( "admin:extension", dynamicApiResource.get( "descriptor" ) );
        assertEquals( "admin", dynamicApiResource.get( "application" ) );
        assertEquals( "extension", dynamicApiResource.get( "name" ) );
        assertEquals( "Display Name", dynamicApiResource.get( "title" ) );
        assertEquals( "Brief description", dynamicApiResource.get( "description" ) );
        assertEquals( "https://docs.enonic.com", dynamicApiResource.get( "documentationUrl" ) );
        assertEquals( Set.of( "management", "web" ), dynamicApiResource.get( "mount" ) );

        final Map<String, Object> apiResource = resources.get( 1 );

        assertEquals( "myapplication:myapi2", apiResource.get( "descriptor" ) );
        assertEquals( "myapplication", apiResource.get( "application" ) );
        assertEquals( "myapi2", apiResource.get( "name" ) );
        assertEquals( List.of( RoleKeys.EVERYONE.toString() ), apiResource.get( "allowedPrincipals" ) );
    }

    @Test
    void testDoHandle_managementConnector()
        throws Exception
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "myapplication" );
        final Application application = mock( Application.class );

        when( application.getKey() ).thenReturn( applicationKey );
        when( this.applicationService.getInstalledApplications() ).then( invocationOnMock -> Applications.from( application ) );

        final ApiDescriptors apiDescriptors = ApiDescriptors.from( ApiDescriptor.create()
                                                                       .key( DescriptorKey.from( applicationKey, "myapi-web" ) )
                                                                       .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
                                                                       .mount( "web" )
                                                                       .build(), ApiDescriptor.create()
                                                                       .key( DescriptorKey.from( applicationKey, "myapi-management" ) )
                                                                       .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
                                                                       .mount( "management" )
                                                                       .build() );

        when( this.apiDescriptorService.getByApplication( eq( applicationKey ) ) ).thenReturn( apiDescriptors );

        universalApiHandlerRegistry.addApiHandler( request -> WebResponse.create().build(),
                                                   Map.of( "key", "admin:extension", "title", "Display Name", "description",
                                                           "Brief description", "documentationUrl", "https://docs.enonic.com", "mount",
                                                           new String[]{"web", "management"}, "allowedPrincipals",
                                                           RoleKeys.EVERYONE.toString() ) );

        final HttpServletRequest rawRequest = mock( HttpServletRequest.class );
        when( rawRequest.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.MANAGEMENT_CONNECTOR );

        final WebRequest webRequest = new WebRequest();
        webRequest.setRawRequest( rawRequest );

        final WebResponse webResponse =
            this.handler.doHandle( webRequest, WebResponse.create().build(), mock( WebHandlerChain.class ) );

        assertEquals( HttpStatus.OK, webResponse.getStatus() );
        final Map<String, List<Map<String, Object>>> objectAsMap = (Map<String, List<Map<String, Object>>>) webResponse.getBody();
        assertTrue( objectAsMap.containsKey( "resources" ) );

        final List<Map<String, Object>> resources = objectAsMap.get( "resources" );
        assertEquals( 2, resources.size() );

        assertEquals( "admin:extension", resources.get( 0 ).get( "descriptor" ) );
        assertEquals( "myapplication:myapi-management", resources.get( 1 ).get( "descriptor" ) );
    }

    @Test
    void testDoHandle_virtualHostApiFilter()
        throws Exception
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "myapplication" );
        final Application application = mock( Application.class );

        when( application.getKey() ).thenReturn( applicationKey );
        when( this.applicationService.getInstalledApplications() ).then( invocationOnMock -> Applications.from( application ) );

        final ApiDescriptors apiDescriptors = ApiDescriptors.from( ApiDescriptor.create()
                                                                       .key( DescriptorKey.from( applicationKey, "allowed" ) )
                                                                       .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
                                                                       .mount( "web" )
                                                                       .build(), ApiDescriptor.create()
                                                                       .key( DescriptorKey.from( applicationKey, "blocked" ) )
                                                                       .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
                                                                       .mount( "web" )
                                                                       .build() );

        when( this.apiDescriptorService.getByApplication( eq( applicationKey ) ) ).thenReturn( apiDescriptors );

        universalApiHandlerRegistry.addApiHandler( request -> WebResponse.create().build(),
                                                   Map.of( "key", "admin:extension", "mount", new String[]{"web"}, "allowedPrincipals",
                                                           RoleKeys.EVERYONE.toString() ) );

        final VirtualHost virtualHost = mock( VirtualHost.class );
        when( virtualHost.getApiFilter() ).thenReturn( Optional.of( VirtualHostApiFilter.parse( "myapplication:allowed" ) ) );

        final HttpServletRequest rawRequest = mock( HttpServletRequest.class );
        when( rawRequest.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( rawRequest.getAttribute( VirtualHost.class.getName() ) ).thenReturn( virtualHost );

        final WebRequest webRequest = new WebRequest();
        webRequest.setRawRequest( rawRequest );

        final WebResponse webResponse =
            this.handler.doHandle( webRequest, WebResponse.create().build(), mock( WebHandlerChain.class ) );

        final Map<String, List<Map<String, Object>>> objectAsMap = (Map<String, List<Map<String, Object>>>) webResponse.getBody();
        final List<Map<String, Object>> resources = objectAsMap.get( "resources" );
        assertEquals( 1, resources.size() );
        assertEquals( "myapplication:allowed", resources.get( 0 ).get( "descriptor" ) );
    }
}
