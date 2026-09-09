package com.enonic.xp.portal.impl.handler;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.admin.tool.AdminToolDescriptor;
import com.enonic.xp.admin.tool.AdminToolDescriptorService;
import com.enonic.xp.api.ApiDescriptor;
import com.enonic.xp.api.ApiDescriptorService;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.branch.Branch;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.content.ContentPropertyNames;
import com.enonic.xp.data.PropertySet;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.descriptor.DescriptorKeys;
import com.enonic.xp.portal.PortalRequest;
import com.enonic.xp.portal.impl.PortalConfig;
import com.enonic.xp.portal.PortalResponse;
import com.enonic.xp.portal.RenderMode;
import com.enonic.xp.portal.controller.ControllerScript;
import com.enonic.xp.portal.controller.ControllerScriptFactory;
import com.enonic.xp.portal.script.PortalScriptService;
import com.enonic.xp.portal.impl.api.DynamicUniversalApiHandlerRegistry;
import com.enonic.xp.portal.sse.SseManager;
import com.enonic.xp.portal.universalapi.UniversalApiHandler;
import com.enonic.xp.project.Project;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.resource.ResourceKey;
import com.enonic.xp.script.ScriptExports;
import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.User;
import com.enonic.xp.security.acl.AccessControlEntry;
import com.enonic.xp.security.auth.AccessTokenInfo;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.security.token.GrantedScope;
import com.enonic.xp.security.token.Scope;
import com.enonic.xp.security.token.ScopeService;
import com.enonic.xp.security.token.Scopes;
import com.enonic.xp.security.acl.AccessControlList;
import com.enonic.xp.site.Site;
import com.enonic.xp.site.SiteConfig;
import com.enonic.xp.site.SiteConfigs;
import com.enonic.xp.site.SiteDescriptor;
import com.enonic.xp.site.SiteService;
import com.enonic.xp.trace.TestTrace;
import com.enonic.xp.trace.Tracer;
import com.enonic.xp.web.HttpMethod;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.sse.SseConfig;
import com.enonic.xp.web.serializer.WebSerializerService;
import com.enonic.xp.web.sse.SseEndpoint;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostApiFilter;
import com.enonic.xp.web.websocket.WebSocketConfig;
import com.enonic.xp.web.websocket.WebSocketContext;
import com.enonic.xp.web.websocket.WebSocketEndpoint;
import com.enonic.xp.web.websocket.WebSocketEvent;
import com.enonic.xp.webapp.WebappDescriptor;
import com.enonic.xp.webapp.WebappService;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlashApiHandlerTest
{
    private SlashApiHandler handler;

    private ApiDescriptorService apiDescriptorService;

    private SiteService siteService;

    private WebappService webappService;

    private AdminToolDescriptorService adminToolDescriptorService;

    private DynamicUniversalApiHandlerRegistry universalApiHandlerRegistry;

    private SseManager sseManager;

    private WebSerializerService webSerializerService;

    private ControllerScript controllerScript;

    private ScriptExports scriptExports;

    private PortalRequest request;

    HttpServletRequest servletRequestMock;

    @BeforeEach
    void setUp()
        throws IOException
    {
        final ControllerScriptFactory controllerScriptFactory = mock( ControllerScriptFactory.class );
        apiDescriptorService = mock( ApiDescriptorService.class );
        siteService = mock( SiteService.class );
        webappService = mock( WebappService.class );
        adminToolDescriptorService = mock( AdminToolDescriptorService.class );
        universalApiHandlerRegistry = new DynamicUniversalApiHandlerRegistry();
        sseManager = mock( SseManager.class );
        webSerializerService = mock( WebSerializerService.class );

        scriptExports = mock( ScriptExports.class );
        final PortalScriptService scriptService = mock( PortalScriptService.class );
        when( scriptService.execute( any( ResourceKey.class ) ) ).thenReturn( scriptExports );

        final Scopes defined = Scopes.from(
            Scope.create().id( "com.enonic.app.myapp:write" ).includes( List.of( "com.enonic.app.myapp:read" ) ).build(),
            Scope.create().id( "com.enonic.app.myapp:read" ).build(),
            Scope.create().id( "com.enonic.app.myapp:all" ).includes( List.of( "com.enonic.app.myapp:write" ) ).build() );
        final ScopeService scopeService = () -> defined;

        handler = new SlashApiHandler( controllerScriptFactory, apiDescriptorService, siteService, webappService, adminToolDescriptorService,
                                       universalApiHandlerRegistry, sseManager, scriptService, scopeService, webSerializerService );

        final WebSocketConfig webSocketConfig = mock( WebSocketConfig.class );

        controllerScript = mock( ControllerScript.class, CALLS_REAL_METHODS );
        when( controllerScript.execute( any( PortalRequest.class ) ) ).thenReturn(
            PortalResponse.create().webSocket( webSocketConfig ).build() );

        when( controllerScriptFactory.fromScript( any( ResourceKey.class ) ) ).thenReturn( controllerScript );

        final WebSocketContext webSocketContext = mock( WebSocketContext.class );
        when( webSocketContext.apply( any( WebSocketEndpoint.class ) ) ).thenReturn( true );

        when( apiDescriptorService.getControllerResourceKey( any( DescriptorKey.class ) ) ).thenReturn( mock( ResourceKey.class ) );

        request = new PortalRequest();
        request.setMethod( HttpMethod.GET );
        request.setWebSocketContext( webSocketContext );
        request.setRawPath( "/api/com.enonic.app.myapp:api-key" );
        servletRequestMock = mock( HttpServletRequest.class );
        when( servletRequestMock.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        request.setRawRequest( servletRequestMock );
    }

    @Test
    void testInvalidPattern()
    {
        final WebRequest webRequest = new WebRequest();
        webRequest.setMethod( HttpMethod.GET );
        webRequest.setRawPath( "/path/to/some/resource" );

        assertThatThrownBy( () -> this.handler.handle( webRequest ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.NOT_FOUND );
    }

    @Test
    void testInvalidPattern_2()
    {
        final WebRequest webRequest = new WebRequest();
        webRequest.setMethod( HttpMethod.GET );
        webRequest.setRawPath( "/api/a" );

        assertThatThrownBy( () -> this.handler.handle( webRequest ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.NOT_FOUND );
    }

    @Test
    void testHttpOptionsOfAccessibleApiIsDispatchedAsUsual()
    {
        // the access check is passed, so the controller is free to handle OPTIONS by its "all" export
        request.setMethod( HttpMethod.OPTIONS );
        mountedOnWeb();

        when( controllerScript.execute( any( PortalRequest.class ) ) ).thenReturn(
            PortalResponse.create().status( HttpStatus.NO_CONTENT ).header( "Access-Control-Allow-Origin", "*" ).build() );

        final WebResponse res = this.handler.handle( request );

        assertEquals( HttpStatus.NO_CONTENT, res.getStatus() );
        assertEquals( "*", res.getHeaders().get( "Access-Control-Allow-Origin" ) );
        verify( controllerScript ).execute( request );
    }

    @Test
    void testHttpOptionsDefaultsWhenTheControllerDoesNotHandleIt()
    {
        request.setMethod( HttpMethod.OPTIONS );
        mountedOnWeb();

        when( controllerScript.execute( any( PortalRequest.class ) ) ).thenReturn(
            PortalResponse.create().status( HttpStatus.METHOD_NOT_ALLOWED ).build() );

        final WebResponse res = this.handler.handle( request );

        assertEquals( HttpStatus.OK, res.getStatus() );
        assertEquals( "GET,POST,HEAD,OPTIONS,PUT,DELETE,TRACE,PATCH", res.getHeaders().get( "Allow" ) );
        verify( controllerScript ).execute( request );
    }

    @Test
    void testHttpOptionsOfProtectedApiWithoutOptionsExportIsNotExecuted()
    {
        // the access check is not passed, so the request must not fall through to the "all" export
        request.setMethod( HttpMethod.OPTIONS );

        final ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( PrincipalKey.from( "role:principalKey" ) ) )
            .mount( "web" )
            .build();
        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );

        final WebResponse res = this.handler.handle( request );

        assertEquals( HttpStatus.OK, res.getStatus() );
        assertEquals( "GET,POST,HEAD,OPTIONS,PUT,DELETE,TRACE,PATCH", res.getHeaders().get( "Allow" ) );
        verify( controllerScript, never() ).execute( any() );
    }

    @Test
    void testHttpOptionsOfProtectedApiReachesTheOptionsExport()
    {
        // a CORS preflight is sent without credentials and must not be rejected by the access check
        request.setMethod( HttpMethod.OPTIONS );

        final ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( PrincipalKey.from( "role:principalKey" ) ) )
            .mount( "web" )
            .build();
        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );

        when( scriptExports.hasMethod( "OPTIONS" ) ).thenReturn( true );
        when( controllerScript.execute( any( PortalRequest.class ) ) ).thenReturn(
            PortalResponse.create().status( HttpStatus.NO_CONTENT ).header( "Access-Control-Allow-Origin", "*" ).build() );

        final WebResponse res = this.handler.handle( request );

        assertEquals( HttpStatus.NO_CONTENT, res.getStatus() );
        assertEquals( "*", res.getHeaders().get( "Access-Control-Allow-Origin" ) );
        verify( controllerScript ).execute( request );

        // the actual request is still authorized
        request.setMethod( HttpMethod.POST );
        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.UNAUTHORIZED );
    }

    @Test
    void testHttpOptionsOfProtectedAdminToolApiReachesTheOptionsExport()
    {
        request.setMethod( HttpMethod.OPTIONS );
        request.setRawPath( "/admin/com.enonic.app.myapp/tool/_/com.enonic.app.myapp:api-key" );
        // anonymous caller: no admin login role
        when( servletRequestMock.isUserInRole( any() ) ).thenReturn( false );

        final DescriptorKey apiKey = DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" );
        final ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( apiKey )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.ADMIN ) )
            .build();
        when( apiDescriptorService.getByKey( eq( apiKey ) ) ).thenReturn( apiDescriptor );

        final AdminToolDescriptor adminToolDescriptor = AdminToolDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "tool" ) )
            .addAllowedPrincipals( RoleKeys.ADMIN )
            .apiMounts( DescriptorKeys.from( apiKey ) )
            .build();
        when( adminToolDescriptorService.getByKey( eq( adminToolDescriptor.getKey() ) ) ).thenReturn( adminToolDescriptor );

        when( scriptExports.hasMethod( "options" ) ).thenReturn( true );
        when( controllerScript.execute( any( PortalRequest.class ) ) ).thenReturn(
            PortalResponse.create().status( HttpStatus.NO_CONTENT ).build() );

        final WebResponse res = this.handler.handle( request );
        assertEquals( HttpStatus.NO_CONTENT, res.getStatus() );
        verify( controllerScript ).execute( request );

        request.setMethod( HttpMethod.GET );
        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.UNAUTHORIZED );
    }

    @Test
    void testHttpOptionsNeverReachesTheDynamicApiHandler()
    {
        final UniversalApiHandler apiHandler = mock( UniversalApiHandler.class );
        universalApiHandlerRegistry.addApiHandler( apiHandler, Map.of( "key", "com.enonic.app.external.app:myapi", "allowedPrincipals",
                                                                       RoleKeys.ADMIN.toString(), "mount", "web" ) );

        request.setMethod( HttpMethod.OPTIONS );
        request.setRawPath( "/api/com.enonic.app.external.app:myapi" );

        final WebResponse res = this.handler.handle( request );

        assertEquals( HttpStatus.OK, res.getStatus() );
        assertEquals( "GET,POST,HEAD,OPTIONS,PUT,DELETE,TRACE,PATCH", res.getHeaders().get( "Allow" ) );
        verify( apiHandler, never() ).handle( any() );

        universalApiHandlerRegistry.removeApiHandler( apiHandler );
    }

    @Test
    void testHttpOptionsReachesTheAdminExtensionDispatcher()
    {
        final UniversalApiHandler apiHandler = mock( UniversalApiHandler.class );
        when( apiHandler.handle( any() ) ).thenReturn( WebResponse.create().status( HttpStatus.NO_CONTENT ).build() );
        universalApiHandlerRegistry.addApiHandler( apiHandler, Map.of( "key", "admin:extension", "allowedPrincipals",
                                                                       RoleKeys.ADMIN_LOGIN.toString(), "mount", "web" ) );

        request.setMethod( HttpMethod.OPTIONS );
        request.setRawPath( "/api/admin:extension" );

        final WebResponse res = this.handler.handle( request );

        assertEquals( HttpStatus.NO_CONTENT, res.getStatus() );
        verify( apiHandler ).handle( request );

        universalApiHandlerRegistry.removeApiHandler( apiHandler );
    }

    @Test
    void testHttpOptionsOfUnknownApiIsNotFound()
    {
        request.setMethod( HttpMethod.OPTIONS );
        request.setRawPath( "/api/app:unknown" );

        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( null );

        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.NOT_FOUND );
    }

    private void mountedOnWeb()
    {
        final ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .mount( "web" )
            .build();
        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );
    }

    @Test
    void testHandleApiAcceptedByVirtualHostFilter()
    {
        mountedOnWeb();
        onVirtualHostWithFilter( "com.enonic.app.myapp:api-key" );

        assertEquals( HttpStatus.OK, this.handler.handle( request ).getStatus() );
    }

    @Test
    void testHandleApiAcceptedByVirtualHostFilterByApplication()
    {
        mountedOnWeb();
        onVirtualHostWithFilter( "com.enonic.app.myapp:*" );

        assertEquals( HttpStatus.OK, this.handler.handle( request ).getStatus() );
    }

    @Test
    void testHandleApiRejectedByVirtualHostFilter()
    {
        mountedOnWeb();
        onVirtualHostWithFilter( "com.enonic.app.myapp:other, com.enonic.app.other:*" );

        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .satisfies( e -> assertEquals( HttpStatus.NOT_FOUND, e.getStatus() ) )
            .extracting( WebException::getMessage )
            .isEqualTo( "API [com.enonic.app.myapp:api-key] not found" );
        verify( controllerScript, never() ).execute( any() );
    }

    @Test
    void testHandleApiExcludedByVirtualHostFilter()
    {
        mountedOnWeb();
        onVirtualHostWithFilter( "!com.enonic.app.myapp:api-key, *" );

        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.NOT_FOUND );
    }

    @Test
    void testNonstandardMethodOnApiRejectedByVirtualHostFilterMatchesUnknownApi()
    {
        request.setMethod( HttpMethod.PROPFIND );
        mountedOnWeb();
        onVirtualHostWithFilter( "com.enonic.app.myapp:other" );

        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.METHOD_NOT_ALLOWED );

        request.setRawPath( "/api/com.enonic.app.myapp:unknown" );
        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( null );

        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.METHOD_NOT_ALLOWED );
    }

    @Test
    void testHttpOptionsOfApiRejectedByVirtualHostFilterIsNotFound()
    {
        request.setMethod( HttpMethod.OPTIONS );
        mountedOnWeb();
        onVirtualHostWithFilter( "com.enonic.app.myapp:other" );

        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.NOT_FOUND );
    }

    @Test
    void testHandleApiAcceptedByVirtualHostFilterButNotMounted()
    {
        final ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .mount( "management" )
            .build();
        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );
        onVirtualHostWithFilter( "com.enonic.app.myapp:api-key" );

        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.NOT_FOUND );
    }

    @Test
    void testHandleApiOnVirtualHostWithoutFilter()
    {
        mountedOnWeb();
        final VirtualHost virtualHost = mock( VirtualHost.class );
        when( virtualHost.getApiFilter() ).thenReturn( Optional.empty() );
        when( servletRequestMock.getAttribute( VirtualHost.class.getName() ) ).thenReturn( virtualHost );

        assertEquals( HttpStatus.OK, this.handler.handle( request ).getStatus() );
    }

    @Test
    void testAdminMountRejectedByVirtualHostFilter()
    {
        final ApplicationKey apiApplicationKey = ApplicationKey.from( "com.enonic.app.external.app" );
        final DescriptorKey apiDescriptorKey = DescriptorKey.from( apiApplicationKey, "myapi" );
        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn(
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build() );

        final DescriptorKey toolKey = DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "mytool" );
        when( adminToolDescriptorService.getByKey( eq( toolKey ) ) ).thenReturn( AdminToolDescriptor.create()
                                                                                    .title( "My Tool" )
                                                                                    .key( toolKey )
                                                                                    .addAllowedPrincipals(
                                                                                        PrincipalKeys.from( RoleKeys.EVERYONE ) )
                                                                                    .apiMounts( DescriptorKeys.from( apiDescriptorKey ) )
                                                                                    .build() );

        request.setRawPath( "/admin/com.enonic.app.myapp/mytool/_/com.enonic.app.external.app:myapi" );
        when( servletRequestMock.isUserInRole( any() ) ).thenReturn( true );
        onVirtualHostWithFilter( "media:*" );

        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.NOT_FOUND );
    }

    private void onVirtualHostWithFilter( final String filter )
    {
        final VirtualHost virtualHost = mock( VirtualHost.class );
        when( virtualHost.getApiFilter() ).thenReturn( Optional.of( VirtualHostApiFilter.parse( filter ) ) );
        when( servletRequestMock.getAttribute( VirtualHost.class.getName() ) ).thenReturn( virtualHost );
    }

    @Test
    void testHandleApiAccessDenied()
    {
        final WebRequest webRequest = new WebRequest();
        webRequest.setMethod( HttpMethod.GET );
        webRequest.setRawPath( "/api/com.enonic.app.myapp:api-key" );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );
        final ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( applicationKey, "api-key" ) )
            .allowedPrincipals( PrincipalKeys.create().add( PrincipalKey.from( "role:principalKey" ) ).build() )
            .build();

        when( apiDescriptorService.getByKey( eq( DescriptorKey.from( applicationKey, "api" ) ) ) ).thenReturn( null );
        when( apiDescriptorService.getByKey( eq( DescriptorKey.from( applicationKey, "api-key" ) ) ) ).thenReturn( apiDescriptor );

        WebException ex = assertThrows( WebException.class, () -> this.handler.handle( webRequest ) );
        assertEquals( HttpStatus.UNAUTHORIZED, ex.getStatus() );
        assertEquals( "You don't have permission to access \"api-key\" API for \"com.enonic.app.myapp\"", ex.getMessage() );
    }

    @Test
    void testHandleApi()
        throws Exception
    {
        request.setRawPath( "/api/com.enonic.app.myapp:api-key" );

        ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .mount( "web" )
            .build();

        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );

        WebResponse webResponse = this.handler.handle( request );
        assertEquals( HttpStatus.OK, webResponse.getStatus() );

        assertNull( request.getSite() );
        assertNull( request.getContent() );
        assertEquals( "/api/com.enonic.app.myapp:api-key", request.getContextPath() );
    }

    private WebResponse handleJavaHandlerWithTokenScope( final UniversalApiHandler javaHandler, final boolean registeredWithScope,
                                                         final String... tokenScope )
        throws Exception
    {
        final Map<String, Object> properties = new HashMap<>(
            Map.of( "key", "com.enonic.app.external.app:myapi", "allowedPrincipals", RoleKeys.EVERYONE.toString(), "mount", "web" ) );
        if ( registeredWithScope )
        {
            properties.put( "scope", "com.enonic.app.myapp:read" );
        }
        universalApiHandlerRegistry.addApiHandler( javaHandler, properties );
        request.setRawPath( "/api/com.enonic.app.external.app:myapi" );

        final AuthenticationInfo authInfo = AuthenticationInfo.create()
            .user( User.create().key( PrincipalKey.from( "user:system:alice" ) ).login( "alice" ).build() )
            .principals( RoleKeys.EVERYONE )
            .accessToken( AccessTokenInfo.create().issuer( "xp" ).grantedScopes( List.of( tokenScope ).stream().map( GrantedScope::of ).toList() ).build() )
            .build();
        return ContextBuilder.copyOf( ContextAccessor.current() ).authInfo( authInfo ).build().callWith( () -> this.handler.handle( request ) );
    }

    @Test
    void testJavaHandlerWithScopeGetsTheEntryCheck()
        throws Exception
    {
        final WebResponse refused = handleJavaHandlerWithTokenScope( new MyUniversalApiHandler(), true, "cms.read" );

        assertEquals( HttpStatus.FORBIDDEN, refused.getStatus() );
        assertEquals( "Bearer error=\"insufficient_scope\", scope=\"com.enonic.app.myapp:read\"",
                      refused.getHeaders().get( "WWW-Authenticate" ) );
    }

    @Test
    void testJavaHandlerWithScopeIsReachedByATokenWithAScopeThatIncludesIt()
        throws Exception
    {
        final WebResponse passed = handleJavaHandlerWithTokenScope( new MyUniversalApiHandler(), true, "com.enonic.app.myapp:all" );

        assertEquals( HttpStatus.OK, passed.getStatus() );
        assertEquals( "Body", passed.getBody().toString() );
    }

    @Test
    void testJavaHandlerWithScopeRefusesATokenWithoutScopes()
        throws Exception
    {
        assertEquals( HttpStatus.FORBIDDEN, handleJavaHandlerWithTokenScope( new MyUniversalApiHandler(), true ).getStatus() );
    }

    /**
     * A handler that checks the scope of each request itself.
     */
    private static final class SelfCheckingHandler
        implements UniversalApiHandler
    {
        @Override
        public Set<String> getSupportedScopes()
        {
            return Set.of( "com.enonic.app.myapp:read", "com.enonic.app.myapp:write" );
        }

        @Override
        public WebResponse handle( final WebRequest request )
        {
            return WebResponse.create().body( "Done" ).build();
        }
    }

    @Test
    void testSelfCheckingHandlerIsReachedWhateverTheTokenAndChecksItself()
        throws Exception
    {
        assertEquals( "Done",
                      handleJavaHandlerWithTokenScope( new SelfCheckingHandler(), false, "cms.read" ).getBody().toString() );
    }

    @Test
    void testHandlerRegisteredWithScopeGetsTheEntryCheckWhateverItSupports()
        throws Exception
    {
        final WebResponse refused = handleJavaHandlerWithTokenScope( new SelfCheckingHandler(), true, "cms.read" );

        assertEquals( HttpStatus.FORBIDDEN, refused.getStatus() );
        assertEquals( "Bearer error=\"insufficient_scope\", scope=\"com.enonic.app.myapp:read\"",
                      refused.getHeaders().get( "WWW-Authenticate" ) );
    }

    @Test
    void testJavaHandlerRegisteredWithAListOfScopesIsRejected()
    {
        assertThatThrownBy( () -> universalApiHandlerRegistry.addApiHandler( new MyUniversalApiHandler(),
                                                                             Map.of( "key", "com.enonic.app.external.app:listed",
                                                                                     "allowedPrincipals", RoleKeys.EVERYONE.toString(),
                                                                                     "scopes", new String[]{"com.enonic.app.myapp:read"} ) ) )
            .isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "registered with one scope" );
    }

    @Test
    void testJavaHandlerWithoutScopeIsNotChecked()
        throws Exception
    {
        universalApiHandlerRegistry.addApiHandler( new MyUniversalApiHandler(),
                                                   Map.of( "key", "com.enonic.app.external.app:plain", "allowedPrincipals",
                                                           RoleKeys.EVERYONE.toString(), "mount", "web" ) );
        request.setRawPath( "/api/com.enonic.app.external.app:plain" );

        final AuthenticationInfo authInfo = AuthenticationInfo.create()
            .user( User.create().key( PrincipalKey.from( "user:system:alice" ) ).login( "alice" ).build() )
            .principals( RoleKeys.EVERYONE )
            .accessToken( AccessTokenInfo.create().issuer( "xp" ).build() )
            .build();
        final WebResponse webResponse =
            ContextBuilder.copyOf( ContextAccessor.current() ).authInfo( authInfo ).build().callWith( () -> this.handler.handle( request ) );

        assertEquals( HttpStatus.OK, webResponse.getStatus() );
    }

    private WebResponse handleWithTokenScope( final String... tokenScope )
        throws Exception
    {
        request.setRawPath( "/api/com.enonic.app.myapp:api-key" );
        final ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .mount( "web" )
            .scope( "com.enonic.app.myapp:read" )
            .build();
        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );

        final AuthenticationInfo authInfo = AuthenticationInfo.create()
            .user( User.create().key( PrincipalKey.from( "user:system:alice" ) ).login( "alice" ).build() )
            .principals( RoleKeys.EVERYONE )
            .accessToken( AccessTokenInfo.create().issuer( "xp" ).grantedScopes( List.of( tokenScope ).stream().map( GrantedScope::of ).toList() ).build() )
            .build();
        return ContextBuilder.copyOf( ContextAccessor.current() ).authInfo( authInfo ).build().callWith( () -> this.handler.handle( request ) );
    }

    @Test
    void testTokenWithoutTheApiScopeIsRefused()
        throws Exception
    {
        final WebResponse webResponse = handleWithTokenScope( "com.enonic.app.other:read", "openid" );

        assertEquals( HttpStatus.FORBIDDEN, webResponse.getStatus() );
        assertEquals( "Bearer error=\"insufficient_scope\", scope=\"com.enonic.app.myapp:read\"",
                      webResponse.getHeaders().get( "WWW-Authenticate" ) );
    }

    @Test
    void testTokenWithTheApiScopePasses()
        throws Exception
    {
        assertEquals( HttpStatus.OK, handleWithTokenScope( "com.enonic.app.myapp:read", "openid" ).getStatus() );
    }

    @Test
    void testTokenWithAScopeThatIncludesTheApiScopePasses()
        throws Exception
    {
        assertEquals( HttpStatus.OK, handleWithTokenScope( "com.enonic.app.myapp:all" ).getStatus() );
    }

    @Test
    void testTokenWithoutScopesIsRefusedByAnApiThatTakesAScope()
        throws Exception
    {
        assertEquals( HttpStatus.FORBIDDEN, handleWithTokenScope().getStatus() );
    }

    @Test
    void testHandleApi_readsBodyAfterAccessGranted()
        throws Exception
    {
        request.setRawPath( "/api/com.enonic.app.myapp:api-key" );

        final ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .mount( "web" )
            .build();

        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );
        when( webSerializerService.readBody( servletRequestMock ) ).thenReturn( "{\"a\":1}" );

        final WebResponse webResponse = this.handler.handle( request );
        assertEquals( HttpStatus.OK, webResponse.getStatus() );
        assertEquals( "{\"a\":1}", request.getBody() );
    }

    @Test
    void testHandleApi_bodyAlreadyReadIsKept()
        throws Exception
    {
        request.setRawPath( "/api/com.enonic.app.myapp:api-key" );
        request.setBody( "already read by the dispatcher" );

        final ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .mount( "web" )
            .build();

        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );

        this.handler.handle( request );

        verify( webSerializerService, never() ).readBody( any() );
        assertEquals( "already read by the dispatcher", request.getBody() );
    }

    @Test
    void testHandleApiAccessDenied_doesNotReadBody()
        throws Exception
    {
        request.setRawPath( "/api/com.enonic.app.myapp:api-key" );

        final ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( PrincipalKey.from( "role:principalKey" ) ) )
            .mount( "web" )
            .build();

        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );

        final WebException ex = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.UNAUTHORIZED, ex.getStatus() );
        verify( webSerializerService, never() ).readBody( any() );
    }

    @Test
    void testHandleApi_bodyReadFailureIsUnchecked()
        throws Exception
    {
        request.setRawPath( "/api/com.enonic.app.myapp:api-key" );

        final ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .mount( "web" )
            .build();

        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );
        when( webSerializerService.readBody( servletRequestMock ) ).thenThrow( new IOException( "closed" ) );

        assertThrows( UncheckedIOException.class, () -> this.handler.handle( request ) );
    }

    @Test
    void testHandleApiRecordsTraceAttributes()
        throws Exception
    {
        request.setRawPath( "/api/com.enonic.app.myapp:api-key" );

        ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .mount( "web" )
            .build();

        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );

        // outside OSGi the @Traced wrapper is inert; a manually bound trace exercises the attribute enrichment code
        final TestTrace trace = TestTrace.of( "universalAPI" );
        final WebResponse webResponse = Tracer.traceEx( trace, () -> this.handler.handle( request ) );

        assertEquals( HttpStatus.OK, webResponse.getStatus() );
        assertEquals( "com.enonic.app.myapp", trace.get( "app" ) );
        assertEquals( "api-key", trace.get( "api" ) );
        assertEquals( 200L, trace.get( "status" ) );
        assertInstanceOf( String.class, trace.get( "type" ) );
        assertFalse( trace.containsKey( "size" ) );
    }

    @Test
    void testHandleApiWhenApiDisabled()
    {
        request.setRawPath( "/api/com.enonic.app.myapp:api-key" );

        ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .build();

        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );

        WebException exception = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, exception.getStatus() );
    }

    @Test
    void testHandleApiWhenApiDescriptorNotFound()
    {
        request.setRawPath( "/api/app:unknown" );

        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( null );

        WebException exception = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, exception.getStatus() );
    }

    @Test
    void testHandleMethodNotAllowed()
    {
        request.setMethod( HttpMethod.CONNECT );
        request.setRawPath( "/api/com.enonic.app.myapp:api-key" );

        WebException ex = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.METHOD_NOT_ALLOWED, ex.getStatus() );
        assertEquals( "Method CONNECT not allowed", ex.getMessage() );
    }

    private static void mockDataWithSiteConfig( final ApplicationKey applicationKey, final Site site )
    {
        final PropertyTree data = new PropertyTree();
        final PropertySet appConfig = data.addSet( ContentPropertyNames.SITECONFIG );
        appConfig.addString( "applicationKey", applicationKey.toString() );
        appConfig.addSet( "config" );

        when( site.getData() ).thenReturn( data );
    }

    @Test
    void testSiteMountApplicationDoesNotInstalledToSiteAndProject()
    {
        request.setBaseUri( "/site" );
        request.setContentPath( ContentPath.from( "/mysite" ) );
        request.setRawPath( "/site/project/master/mysite/_/com.enonic.app.myapp:api-key" );
        request.setRepositoryId( RepositoryId.from( "com.enonic.cms.project" ) );
        request.setBranch( Branch.from( "master" ) );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );

        final DescriptorKey descriptorKey = DescriptorKey.from( applicationKey, "api-key" );

        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( descriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( descriptorKey ) ) ).thenReturn( apiDescriptor );

        final Site site = mock( Site.class );
        when( site.getPath() ).thenReturn( ContentPath.from( "/mysite" ) );

        mockDataWithSiteConfig( applicationKey, site );

        when( site.getPermissions() ).thenReturn(
            AccessControlList.of( AccessControlEntry.create().principal( RoleKeys.ADMIN ).allowAll().build() ) );

        request.setSite( site );

        final SiteConfigs projectConfigs = mock( SiteConfigs.class );
        when( projectConfigs.get( eq( applicationKey ) ) ).thenReturn(
            SiteConfig.create().application( applicationKey ).config( new PropertyTree() ).build() );

        final Project project = mock( Project.class );
        when( project.getSiteConfigs() ).thenReturn( SiteConfigs.empty() );

        request.setProject( project );

        WebException exception = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, exception.getStatus() );
    }

    @Test
    void testSiteMountSiteDescriptorNotFound()
    {
        request.setBaseUri( "/site" );
        request.setContentPath( ContentPath.from( "/mysite" ) );
        request.setRawPath( "/site/project/master/mysite/_/com.enonic.app.myapp:api-key" );
        request.setRepositoryId( RepositoryId.from( "com.enonic.cms.project" ) );
        request.setBranch( Branch.from( "master" ) );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );

        final DescriptorKey descriptorKey = DescriptorKey.from( applicationKey, "api-key" );

        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( descriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( descriptorKey ) ) ).thenReturn( apiDescriptor );

        final Site site = mock( Site.class );
        when( site.getPath() ).thenReturn( ContentPath.from( "/mysite" ) );

        mockDataWithSiteConfig( applicationKey, site );

        when( site.getPermissions() ).thenReturn(
            AccessControlList.of( AccessControlEntry.create().principal( RoleKeys.ADMIN ).allowAll().build() ) );

        request.setSite( site );

        when( siteService.getDescriptor( eq( applicationKey ) ) ).thenReturn( null );

        WebException exception = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, exception.getStatus() );
    }

    @Test
    void testSiteMountApiDoesNotDefinedIdApis()
    {
        request.setBaseUri( "/site" );
        request.setContentPath( ContentPath.from( "/mysite" ) );
        request.setRawPath( "/site/project/master/mysite/_/com.enonic.app.myapp:api-key" );
        request.setRepositoryId( RepositoryId.from( "com.enonic.cms.project" ) );
        request.setBranch( Branch.from( "master" ) );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );

        final DescriptorKey descriptorKey = DescriptorKey.from( applicationKey, "api-key" );

        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( descriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( descriptorKey ) ) ).thenReturn( apiDescriptor );

        final Site site = mock( Site.class );
        when( site.getPath() ).thenReturn( ContentPath.from( "/mysite" ) );

        mockDataWithSiteConfig( applicationKey, site );

        when( site.getPermissions() ).thenReturn(
            AccessControlList.of( AccessControlEntry.create().principal( RoleKeys.ADMIN ).allowAll().build() ) );

        request.setSite( site );

        final DescriptorKeys siteApiMountDescriptors =
            DescriptorKeys.from( DescriptorKey.from( applicationKey, "api-key-1" ), DescriptorKey.from( applicationKey, "api-key-2" ) );

        final SiteDescriptor siteDescriptor =
            SiteDescriptor.create().applicationKey( applicationKey ).apiMounts( siteApiMountDescriptors ).build();
        when( siteService.getDescriptor( eq( applicationKey ) ) ).thenReturn( siteDescriptor );

        WebException exception = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, exception.getStatus() );
    }

    @Test
    void testSiteMountApiDefinedApis()
        throws Exception
    {
        request.setBaseUri( "/site" );
        request.setMode( RenderMode.LIVE );
        request.setContentPath( ContentPath.from( "/mysite" ) );
        request.setRawPath( "/site/project/master/mysite/_/com.enonic.app.myapp:api-key-1" );
        request.setRepositoryId( RepositoryId.from( "com.enonic.cms.project" ) );
        request.setBranch( Branch.from( "master" ) );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );

        final DescriptorKey descriptorKey = DescriptorKey.from( applicationKey, "api-key-1" );

        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( descriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( descriptorKey ) ) ).thenReturn( apiDescriptor );

        final Site site = mock( Site.class );
        when( site.getPath() ).thenReturn( ContentPath.from( "/mysite" ) );

        mockDataWithSiteConfig( applicationKey, site );

        when( site.getPermissions() ).thenReturn(
            AccessControlList.of( AccessControlEntry.create().principal( RoleKeys.ADMIN ).allowAll().build() ) );

        request.setSite( site );

        final DescriptorKeys siteApiMountDescriptors =
            DescriptorKeys.from( DescriptorKey.from( applicationKey, "api-key-1" ), DescriptorKey.from( applicationKey, "api-key-2" ) );

        final SiteDescriptor siteDescriptor =
            SiteDescriptor.create().applicationKey( applicationKey ).apiMounts( siteApiMountDescriptors ).build();
        when( siteService.getDescriptor( eq( applicationKey ) ) ).thenReturn( siteDescriptor );

        WebResponse response = this.handler.handle( request );
        assertEquals( HttpStatus.OK, response.getStatus() );

        assertEquals( site, request.getSite() );
        assertNull( request.getContent() );
        assertEquals( "/site/project/master/mysite/_/com.enonic.app.myapp:api-key-1", request.getContextPath() );
    }

    @Test
    void testSiteEndpointWithInvalidApplicationName()
    {
        request.setBaseUri( "/site" );
        request.setRawPath( "/site/project/branch/mysite/_/<>:api-key" );
        request.setRepositoryId( RepositoryId.from( "com.enonic.cms.project" ) );
        request.setBranch( Branch.from( "branch" ) );

        WebException ex = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, ex.getStatus() );
        assertEquals( "Descriptor key [<>:api-key] not found", ex.getMessage() );
    }

    @Test
    void testWebappMountExternalAPI()
        throws Exception
    {
        final ApplicationKey webappApplicationKey = ApplicationKey.from( "com.enonic.app.mywebapp" );
        final ApplicationKey apiApplicationKey = ApplicationKey.from( "com.enonic.app.myapp" );

        final DescriptorKey apiInExternalApp = DescriptorKey.from( apiApplicationKey, "myapi" );

        final WebappDescriptor webappDescriptor =
            WebappDescriptor.create().applicationKey( webappApplicationKey ).apiMounts( DescriptorKeys.from( apiInExternalApp ) ).build();

        when( webappService.getDescriptor( eq( webappApplicationKey ) ) ).thenReturn( webappDescriptor );

        final DescriptorKey apiDescriptorKey = DescriptorKey.from( apiApplicationKey, "myapi" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        request.setRawPath( "/webapp/com.enonic.app.mywebapp/_/com.enonic.app.myapp:myapi" );

        WebResponse response = this.handler.handle( request );
        assertEquals( HttpStatus.OK, response.getStatus() );

        // test it on not root webapp path
        request.setRawPath( "/webapp/com.enonic.app.mywebapp/path/_/com.enonic.app.myapp:myapi" );

        response = this.handler.handle( request );
        assertEquals( HttpStatus.OK, response.getStatus() );
    }

    @Test
    void testWebappMountExternalApiIsNotMountedToWebapp()
    {
        final ApplicationKey webappApplicationKey = ApplicationKey.from( "com.enonic.app.mywebapp" );
        final ApplicationKey apiApplicationKey = ApplicationKey.from( "com.enonic.app.myapp" );

        final WebappDescriptor webappDescriptor =
            WebappDescriptor.create().applicationKey( webappApplicationKey ).apiMounts( DescriptorKeys.empty() ).build();

        when( webappService.getDescriptor( eq( webappApplicationKey ) ) ).thenReturn( webappDescriptor );

        final DescriptorKey apiDescriptorKey = DescriptorKey.from( apiApplicationKey, "myapi" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        request.setRawPath( "/webapp/com.enonic.app.mywebapp/_/com.enonic.app.myapp:myapi" );

        WebException ex = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, ex.getStatus() );
    }

    @Test
    void testWebappMountNoWebappDescriptor()
    {
        final ApplicationKey webappApplicationKey = ApplicationKey.from( "com.enonic.app.mywebapp" );
        final ApplicationKey apiApplicationKey = ApplicationKey.from( "com.enonic.app.myapp" );

        when( webappService.getDescriptor( eq( webappApplicationKey ) ) ).thenReturn( null );

        final DescriptorKey apiDescriptorKey = DescriptorKey.from( apiApplicationKey, "myapi" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        request.setRawPath( "/_/com.enonic.app.myapp:myapi" );
        request.setRawPath( "/webapp/com.enonic.app.mywebapp/_/com.enonic.app.myapp:myapi" );

        WebException ex = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, ex.getStatus() );
    }

    @Test
    void testWebappMountInvalidUrl()
    {
        final DescriptorKey apiDescriptorKey = DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "myapi" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );
        request.setRawPath( "/webapp/_/com.enonic.app.myapp:myapi" );

        WebException ex = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, ex.getStatus() );
    }

    @Test
    void testAdminMount()
        throws Exception
    {
        final ApplicationKey apiApplicationKey = ApplicationKey.from( "com.enonic.app.external.app" );
        final DescriptorKey apiDescriptorKey = DescriptorKey.from( apiApplicationKey, "myapi" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );
        final DescriptorKey descriptorKey = DescriptorKey.from( applicationKey, "mytool" );
        final AdminToolDescriptor toolDescriptor = AdminToolDescriptor.create()
            .title( "My Tool" )
            .key( descriptorKey )
            .addAllowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .apiMounts( DescriptorKeys.from( DescriptorKey.from( apiApplicationKey, "myapi" ) ) )
            .build();

        when( adminToolDescriptorService.getByKey( eq( descriptorKey ) ) ).thenReturn( toolDescriptor );

        request.setRawPath( "/admin/com.enonic.app.myapp/mytool/_/com.enonic.app.external.app:myapi" );
        when( servletRequestMock.isUserInRole( any() ) ).thenReturn( true );

        WebResponse response = this.handler.handle( request );
        assertEquals( HttpStatus.OK, response.getStatus() );
    }

    @Test
    void testAdminMountToolAccessDenied()
    {
        final ApplicationKey apiApplicationKey = ApplicationKey.from( "com.enonic.app.external.app" );
        final DescriptorKey apiDescriptorKey = DescriptorKey.from( apiApplicationKey, "myapi" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );
        final DescriptorKey descriptorKey = DescriptorKey.from( applicationKey, "mytool" );

        // The API allows everyone and is mounted on the tool, but the tool restricts access to a role the
        // caller does not hold - reaching the API through the tool must require access to the tool itself.
        final AdminToolDescriptor toolDescriptor = AdminToolDescriptor.create()
            .title( "My Tool" )
            .key( descriptorKey )
            .addAllowedPrincipals( PrincipalKeys.from( PrincipalKey.ofRole( "system.somerole" ) ) )
            .apiMounts( DescriptorKeys.from( DescriptorKey.from( apiApplicationKey, "myapi" ) ) )
            .build();

        when( adminToolDescriptorService.getByKey( eq( descriptorKey ) ) ).thenReturn( toolDescriptor );

        request.setRawPath( "/admin/com.enonic.app.myapp/mytool/_/com.enonic.app.external.app:myapi" );
        when( servletRequestMock.isUserInRole( any() ) ).thenReturn( true );

        // A logged-in user who is not on the tool's allow list: forbidden resolves to 403 for an
        // authenticated caller (it would be 401 if unauthenticated).
        final AuthenticationInfo authInfo = AuthenticationInfo.create()
            .user( User.create().key( PrincipalKey.ofUser( IdProviderKey.system(), "tester" ) ).login( "tester" ).build() )
            .principals( RoleKeys.AUTHENTICATED )
            .build();

        final WebException ex =
            ContextBuilder.copyOf( ContextAccessor.current() ).authInfo( authInfo ).build().callWith( () -> assertThrows(
                WebException.class, () -> this.handler.handle( request ) ) );
        assertEquals( HttpStatus.FORBIDDEN, ex.getStatus() );
    }

    @Test
    void testAdminMountApiDoesNotMount()
    {
        final ApplicationKey apiApplicationKey = ApplicationKey.from( "com.enonic.app.external.app" );
        final DescriptorKey apiDescriptorKey = DescriptorKey.from( apiApplicationKey, "myapi" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );
        final DescriptorKey descriptorKey = DescriptorKey.from( applicationKey, "mytool" );
        final AdminToolDescriptor toolDescriptor = AdminToolDescriptor.create()
            .title( "My Tool" )
            .key( descriptorKey )
            .addAllowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .apiMounts( DescriptorKeys.empty() )
            .build();

        when( adminToolDescriptorService.getByKey( eq( descriptorKey ) ) ).thenReturn( toolDescriptor );

        request.setRawPath( "/admin/com.enonic.app.myapp/mytool/_/com.enonic.app.external.app:myapi" );
        when( servletRequestMock.isUserInRole( any() ) ).thenReturn( true );

        WebException ex = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, ex.getStatus() );
    }

    @Test
    void testAdminMountToolDescriptorDoesNotExists()
    {
        final ApplicationKey apiApplicationKey = ApplicationKey.from( "com.enonic.app.external.app" );
        final DescriptorKey apiDescriptorKey = DescriptorKey.from( apiApplicationKey, "myapi" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );
        final DescriptorKey descriptorKey = DescriptorKey.from( applicationKey, "mytool" );
        when( adminToolDescriptorService.getByKey( eq( descriptorKey ) ) ).thenReturn( null );

        request.setRawPath( "/admin/com.enonic.app.myapp/mytool/_/com.enonic.app.external.app:myapi" );
        when( servletRequestMock.isUserInRole( any() ) ).thenReturn( true );

        WebException ex = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, ex.getStatus() );
    }

    @Test
    void testAdminMountInvalidUrlPattern()
    {
        final ApplicationKey apiApplicationKey = ApplicationKey.from( "com.enonic.app.external.app" );
        final DescriptorKey apiDescriptorKey = DescriptorKey.from( apiApplicationKey, "myapi" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        request.setRawPath( "/admin/com.enonic.app.myapp/_/com.enonic.app.external.app:myapi" );
        when( servletRequestMock.isUserInRole( any() ) ).thenReturn( true );

        WebException ex = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, ex.getStatus() );
    }

    @Test
    void testUnsupportedUrl()
    {
        final ApplicationKey apiApplicationKey = ApplicationKey.from( "com.enonic.app.external.app" );
        final DescriptorKey apiDescriptorKey = DescriptorKey.from( apiApplicationKey, "myapi" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        request.setRawPath( "/unsupported/path/_/com.enonic.app.external.app:myapi" );

        WebException ex = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, ex.getStatus() );
    }

    @Test
    void testAdminSiteEmbeddedSkipsToolAccessCheck()
        throws Exception
    {
        // Content Studio renders a site inside /admin. The "site" segment is a pseudo-tool - no real
        // AdminToolDescriptor governs it - so the admin-tool access check must be skipped for site-based
        // requests; access is governed by the content/project layer instead. Even a tool descriptor that
        // would deny access must not block it here.
        request.setBaseUri( "/admin/com.enonic.app.contentstudio/site" );
        request.setMode( RenderMode.ADMIN );
        request.setContentPath( ContentPath.from( "/mysite" ) );
        request.setRawPath(
            "/admin/com.enonic.app.contentstudio/site/project/draft/mysite/_/com.enonic.app.myapp:api-key-1" );
        request.setRepositoryId( RepositoryId.from( "com.enonic.cms.project" ) );
        request.setBranch( Branch.from( "draft" ) );
        when( servletRequestMock.isUserInRole( any() ) ).thenReturn( true );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );
        final DescriptorKey descriptorKey = DescriptorKey.from( applicationKey, "api-key-1" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( descriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();
        when( apiDescriptorService.getByKey( eq( descriptorKey ) ) ).thenReturn( apiDescriptor );

        final Site site = mock( Site.class );
        when( site.getPath() ).thenReturn( ContentPath.from( "/mysite" ) );
        mockDataWithSiteConfig( applicationKey, site );
        request.setSite( site );

        final SiteDescriptor siteDescriptor =
            SiteDescriptor.create().applicationKey( applicationKey ).apiMounts( DescriptorKeys.from( descriptorKey ) ).build();
        when( siteService.getDescriptor( eq( applicationKey ) ) ).thenReturn( siteDescriptor );

        // A tool descriptor that would deny access - it must be ignored for site-based requests.
        final AdminToolDescriptor denyingTool = AdminToolDescriptor.create()
            .title( "site" )
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.contentstudio" ), "site" ) )
            .addAllowedPrincipals( PrincipalKeys.from( PrincipalKey.ofRole( "system.somerole" ) ) )
            .build();
        when( adminToolDescriptorService.getByKey( any() ) ).thenReturn( denyingTool );

        final WebResponse response = this.handler.handle( request );
        assertEquals( HttpStatus.OK, response.getStatus() );
    }

    @Test
    void testAddAndRemoveDynamicApiHandler()
        throws Exception
    {
        final MyUniversalApiHandler myUniversalApiHandler = new MyUniversalApiHandler();
        universalApiHandlerRegistry.addApiHandler( myUniversalApiHandler,
                                                   Map.of( "key", "com.enonic.app.external.app:myapi", "allowedPrincipals",
                                                           RoleKeys.EVERYONE.toString() ) );

        final ApplicationKey apiApplicationKey = ApplicationKey.from( "com.enonic.app.external.app" );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );
        final DescriptorKey descriptorKey = DescriptorKey.from( applicationKey, "mytool" );
        final AdminToolDescriptor toolDescriptor = AdminToolDescriptor.create()
            .title( "My Tool" )
            .key( descriptorKey )
            .addAllowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .apiMounts( DescriptorKeys.from( DescriptorKey.from( apiApplicationKey, "myapi" ) ) )
            .build();

        when( adminToolDescriptorService.getByKey( eq( descriptorKey ) ) ).thenReturn( toolDescriptor );
        when( servletRequestMock.isUserInRole( any() ) ).thenReturn( true );
        request.setRawPath( "/admin/com.enonic.app.myapp/mytool/_/com.enonic.app.external.app:myapi" );

        WebResponse response = this.handler.handle( request );
        assertEquals( HttpStatus.OK, response.getStatus() );
        assertEquals( "Body", response.getBody().toString() );

        universalApiHandlerRegistry.removeApiHandler( myUniversalApiHandler );
    }

    @Test
    void testHandleDynamicApiHandlerWhichDoesNotMountToAPI()
    {
        final MyUniversalApiHandler myUniversalApiHandler = new MyUniversalApiHandler();
        universalApiHandlerRegistry.addApiHandler( myUniversalApiHandler,
                                                   Map.of( "key", "com.enonic.app.external.app:myapi", "allowedPrincipals",
                                                           RoleKeys.EVERYONE.toString() ) );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );
        final DescriptorKey descriptorKey = DescriptorKey.from( applicationKey, "mytool" );
        final AdminToolDescriptor toolDescriptor = AdminToolDescriptor.create()
            .title( "My Tool" )
            .key( descriptorKey )
            .addAllowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .apiMounts( DescriptorKeys.empty() )
            .build();

        when( adminToolDescriptorService.getByKey( eq( descriptorKey ) ) ).thenReturn( toolDescriptor );
        when( servletRequestMock.isUserInRole( any() ) ).thenReturn( true );

        request.setRawPath( "/admin/com.enonic.app.myapp/mytool/_/com.enonic.app.external.app:myapi" );

        final WebException exception = assertThrows( WebException.class, () -> this.handler.handle( request ) );
        assertEquals( HttpStatus.NOT_FOUND, exception.getStatus() );

        universalApiHandlerRegistry.removeApiHandler( myUniversalApiHandler );
    }

    @Test
    void testDynamicApiHandlerWithSse()
        throws Exception
    {
        SseUniversalApiHandler sseApiHandler = new SseUniversalApiHandler();
        universalApiHandlerRegistry.addApiHandler( sseApiHandler,
                                                   Map.of( "key", "myapp:myapi", "allowedPrincipals", RoleKeys.EVERYONE.toString(), "mount",
                                                           "web" ) );

        request.setApplicationKey( ApplicationKey.from( "myapp" ) );
        request.setRawPath( "/api/myapp:myapi" );

        final WebResponse response = this.handler.handle( request );
        assertEquals( 1, sseApiHandler.calls );
        assertEquals( HttpStatus.OK, response.getStatus() );
        assertNotNull( response.getSse() );

        verify( sseManager ).setupSse( any( WebRequest.class ), same( response ), any( SseEndpoint.class ) );
    }

    @Test
    void testControllerScriptWithSse()
        throws Exception
    {
        request.setRawPath( "/api/com.enonic.app.myapp:api-key" );

        final ApiDescriptor apiDescriptor = ApiDescriptor.create()
            .key( DescriptorKey.from( ApplicationKey.from( "com.enonic.app.myapp" ), "api-key" ) )
            .allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .mount( "web" )
            .build();
        when( apiDescriptorService.getByKey( any( DescriptorKey.class ) ) ).thenReturn( apiDescriptor );

        final PortalResponse portalResponse = PortalResponse.create().sse( SseConfig.empty() ).build();
        when( controllerScript.execute( any( PortalRequest.class ) ) ).thenReturn( portalResponse );

        final WebResponse response = this.handler.handle( request );
        assertEquals( HttpStatus.OK, response.getStatus() );
        assertNotNull( response.getSse() );

        verify( sseManager ).setupSse( any( WebRequest.class ), same( portalResponse ), any( SseEndpoint.class ) );
    }

    @Test
    void testDynamicApiHandlerWithWebSocket()
        throws Exception
    {
        WSUniversalApiHandler wsUniversalApiHandler = new WSUniversalApiHandler();
        universalApiHandlerRegistry.addApiHandler( wsUniversalApiHandler,
                                                   Map.of( "key", "myapp:myapi", "allowedPrincipals", RoleKeys.EVERYONE.toString(), "mount",
                                                           "web" ) );

        final ApplicationKey apiApplicationKey = ApplicationKey.from( "myapp" );

        request.setApplicationKey( apiApplicationKey );
        request.setRawPath( "/api/myapp:myapi" );
        request.setWebSocketContext( endpoint -> {
            endpoint.onEvent( WebSocketEvent.create().build() );
            return true;
        } );

        assertEquals( 0, wsUniversalApiHandler.getCounter() );

        WebResponse response = this.handler.handle( request );
        assertEquals( HttpStatus.OK, response.getStatus() );

        assertEquals( 1, wsUniversalApiHandler.getCounter() );
    }

    @Test
    void testMediaImplicitMountedOnSite()
        throws Exception
    {
        final DescriptorKey apiDescriptorKey = DescriptorKey.from( ApplicationKey.from( "media" ), "image" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        request.setRawPath( "/site/repo/branch/path/_/media:image/id/scale/name" );
        request.setMode( RenderMode.LIVE );
        WebResponse response = this.handler.handle( request );
        assertEquals( HttpStatus.OK, response.getStatus() );

        assertNull( request.getSite() );
        assertNull( request.getContent() );
    }

    @Test
    void testMediaImplicitMountedOnSite_not_on_site()
        throws Exception
    {
        final DescriptorKey apiDescriptorKey = DescriptorKey.from( ApplicationKey.from( "media" ), "image" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        final Site site = mock( Site.class );
        when( site.getPath() ).thenReturn( ContentPath.from( "/site" ) );
        request.setSite( site );
        request.setContentPath( ContentPath.from( "/mysite/path" ) );
        request.setRawPath( "/site/repo/branch/mysite/path/_/media:image/id/scale/name" );
        request.setMode( RenderMode.LIVE );
        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.NOT_FOUND );
    }

    @Test
    void testMediaAutoMountDisabledNotMountedOnSite()
        throws Exception
    {
        activateMediaApiAutoMount( false );

        final DescriptorKey apiDescriptorKey = DescriptorKey.from( ApplicationKey.from( "media" ), "image" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        request.setRawPath( "/site/repo/branch/path/_/media:image/id/scale/name" );
        request.setMode( RenderMode.LIVE );

        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.NOT_FOUND );
    }

    @Test
    void testMediaAutoMountDisabledMountedOnSite()
        throws Exception
    {
        activateMediaApiAutoMount( false );

        final DescriptorKey apiDescriptorKey = DescriptorKey.from( ApplicationKey.from( "media" ), "image" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );

        final Site site = mock( Site.class );
        when( site.getPath() ).thenReturn( ContentPath.from( "/path" ) );
        mockDataWithSiteConfig( applicationKey, site );
        when( site.getPermissions() ).thenReturn(
            AccessControlList.of( AccessControlEntry.create().principal( RoleKeys.ADMIN ).allowAll().build() ) );
        request.setSite( site );
        request.setContentPath( ContentPath.from( "/path" ) );

        when( siteService.getDescriptor( eq( applicationKey ) ) ).thenReturn( SiteDescriptor.create()
                                                                                  .applicationKey( applicationKey )
                                                                                  .apiMounts( DescriptorKeys.from( apiDescriptorKey ) )
                                                                                  .build() );

        request.setRawPath( "/site/repo/branch/path/_/media:image/id/scale/name" );
        request.setMode( RenderMode.LIVE );

        WebResponse response = this.handler.handle( request );
        assertEquals( HttpStatus.OK, response.getStatus() );
    }

    private void activateMediaApiAutoMount( final boolean enabled )
    {
        final PortalConfig config = mock( PortalConfig.class );
        when( config.legacy_mediaApiAutoMount_enabled() ).thenReturn( enabled );
        this.handler.activate( config );
    }

    @Test
    void testMediaOnAdminToolWithToolMounts()
        throws Exception
    {
        activateMediaApiAutoMount( false );

        final DescriptorKey apiDescriptorKey = DescriptorKey.from( ApplicationKey.from( "media" ), "image" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();
        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        final DescriptorKey toolKey = DescriptorKey.from( ApplicationKey.from( "com.enonic.app.contentstudio" ), "site" );
        final AdminToolDescriptor toolDescriptor = AdminToolDescriptor.create()
            .title( "Site" )
            .key( toolKey )
            .addAllowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .apiMounts(
                DescriptorKeys.from( DescriptorKey.from( "media:image" ), DescriptorKey.from( "media:attachment" ) ) )
            .build();
        when( adminToolDescriptorService.getByKey( eq( toolKey ) ) ).thenReturn( toolDescriptor );

        request.setRawPath( "/admin/com.enonic.app.contentstudio/site/_/media:image/repo/id/scale/name" );
        when( servletRequestMock.isUserInRole( any() ) ).thenReturn( true );

        // media anchored at the tool base is served through the tool's own mounts,
        // within the admin session
        WebResponse response = this.handler.handle( request );
        assertEquals( HttpStatus.OK, response.getStatus() );
    }

    @Test
    void testMediaOnAdminToolWithoutToolMounts()
    {
        // media APIs are never auto-mounted on admin tools, regardless of the legacy flag

        final DescriptorKey apiDescriptorKey = DescriptorKey.from( ApplicationKey.from( "media" ), "image" );
        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( apiDescriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();
        when( apiDescriptorService.getByKey( eq( apiDescriptorKey ) ) ).thenReturn( apiDescriptor );

        final DescriptorKey toolKey = DescriptorKey.from( ApplicationKey.from( "com.enonic.app.contentstudio" ), "site" );
        final AdminToolDescriptor toolDescriptor = AdminToolDescriptor.create()
            .title( "Site" )
            .key( toolKey )
            .addAllowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) )
            .build();
        when( adminToolDescriptorService.getByKey( eq( toolKey ) ) ).thenReturn( toolDescriptor );

        request.setRawPath( "/admin/com.enonic.app.contentstudio/site/_/media:image/repo/id/scale/name" );
        when( servletRequestMock.isUserInRole( any() ) ).thenReturn( true );

        assertThatThrownBy( () -> this.handler.handle( request ) ).asInstanceOf( type( WebException.class ) )
            .extracting( WebException::getStatus )
            .isEqualTo( HttpStatus.NOT_FOUND );
    }

    @Test
    void testSiteMountApiDefinedIdApis()
        throws Exception
    {
        request.setMode( RenderMode.LIVE );
        request.setBaseUri( "/site" );
        request.setContentPath( ContentPath.from( "/mysite" ) );
        request.setRawPath( "/site/project/master/mysite/_/com.enonic.app.myapp:api-key-1" );
        request.setRepositoryId( RepositoryId.from( "com.enonic.cms.project" ) );
        request.setBranch( Branch.from( "master" ) );

        final ApplicationKey applicationKey = ApplicationKey.from( "com.enonic.app.myapp" );

        final DescriptorKey descriptorKey = DescriptorKey.from( applicationKey, "api-key-1" );

        final ApiDescriptor apiDescriptor =
            ApiDescriptor.create().key( descriptorKey ).allowedPrincipals( PrincipalKeys.from( RoleKeys.EVERYONE ) ).build();

        when( apiDescriptorService.getByKey( eq( descriptorKey ) ) ).thenReturn( apiDescriptor );

        final Site site = mock( Site.class );
        when( site.getPath() ).thenReturn( ContentPath.from( "/mysite" ) );

        mockDataWithSiteConfig( applicationKey, site );

        when( site.getPermissions() ).thenReturn(
            AccessControlList.of( AccessControlEntry.create().principal( RoleKeys.ADMIN ).allowAll().build() ) );

        request.setSite( site );

        final DescriptorKeys siteApiMountDescriptors =
            DescriptorKeys.from( DescriptorKey.from( applicationKey, "api-key-1" ), DescriptorKey.from( applicationKey, "api-key-2" ) );

        final SiteDescriptor siteDescriptor =
            SiteDescriptor.create().applicationKey( applicationKey ).apiMounts( siteApiMountDescriptors ).build();
        when( siteService.getDescriptor( eq( applicationKey ) ) ).thenReturn( siteDescriptor );

        WebResponse response = this.handler.handle( request );
        assertEquals( HttpStatus.OK, response.getStatus() );
    }


    private static final class MyUniversalApiHandler
        implements UniversalApiHandler
    {
        @Override
        public WebResponse handle( final WebRequest request )
        {
            return WebResponse.create().body( "Body" ).build();
        }
    }

    private static final class SseUniversalApiHandler
        implements UniversalApiHandler
    {
        int calls = 0;

        @Override
        public WebResponse handle( final WebRequest request )
        {
            calls++;
            return WebResponse.create().sse( SseConfig.empty() ).build();
        }
    }

    private static final class WSUniversalApiHandler
        implements UniversalApiHandler
    {
        private static long counter = 0;

        @Override
        public WebResponse handle( final WebRequest request )
        {
            final WebSocketConfig webSocket = new WebSocketConfig();
            webSocket.setSubProtocols( List.of( "sub-protocol" ) );
            webSocket.setData( Map.of( "k", "v" ) );

            return WebResponse.create().webSocket( webSocket ).build();
        }

        @Override
        public void onSocketEvent( final WebSocketEvent event )
        {
            counter++;
        }

        public long getCounter()
        {
            return counter;
        }
    }
}
