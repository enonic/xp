package com.enonic.xp.impl.server.rest.api;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.google.common.net.HttpHeaders;
import com.google.common.net.MediaType;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationConflictException;
import com.enonic.xp.app.ApplicationDescriptor;
import com.enonic.xp.app.ApplicationInstallException;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.event.Event;
import com.enonic.xp.icon.Icon;
import com.enonic.xp.impl.server.rest.ApplicationResourceService;
import com.enonic.xp.impl.server.rest.IconHash;
import com.enonic.xp.impl.server.rest.model.ApplicationActionResultJson;
import com.enonic.xp.impl.server.rest.model.ApplicationInfoJson;
import com.enonic.xp.impl.server.rest.model.ApplicationParams;
import com.enonic.xp.portal.sse.SseManager;
import com.enonic.xp.security.token.XpScopes;
import com.enonic.xp.util.GenericValue;
import com.enonic.xp.util.Version;
import com.enonic.xp.web.HttpMethod;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.multipart.MultipartForm;
import com.enonic.xp.web.multipart.MultipartService;
import com.enonic.xp.web.sse.SseEvent;
import com.enonic.xp.web.sse.SseEventType;
import com.enonic.xp.web.sse.SseMessage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApplicationApiHandlerTest
{
    private ApplicationResourceService applicationResourceService;

    private MultipartService multipartService;

    private SseManager sseManager;

    private ApplicationApiHandler handler;

    @BeforeEach
    void setUp()
    {
        applicationResourceService = mock( ApplicationResourceService.class );
        multipartService = mock( MultipartService.class );
        sseManager = mock( SseManager.class );
        handler = new ApplicationApiHandler( applicationResourceService, multipartService, sseManager, XpScopes::all );
    }

    @Test
    void handleEvents()
    {
        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.GET );
        request.setRawPath( "/_/server:app/events" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.OK, response.getStatus() );
        assertNotNull( response.getSse() );
    }

    @Test
    void handleMethodNotAllowed()
    {
        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.PUT );
        request.setRawPath( "/_/server:app/installUrl" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.METHOD_NOT_ALLOWED, response.getStatus() );
    }

    @Test
    void handleNotFound()
    {
        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.POST );
        request.setRawPath( "/_/server:app/unknown" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.NOT_FOUND, response.getStatus() );
    }

    @Test
    void handleInstall()
    {
        final Application application = createApplication();
        final ApplicationInfoJson resultJson = ApplicationInfoJson.create( application, null, false );

        final MultipartForm form = mock( MultipartForm.class );
        when( multipartService.parse( any() ) ).thenReturn( form );
        when( applicationResourceService.install( form ) ).thenReturn( resultJson );

        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.POST );
        request.setRawPath( "/_/server:app/install" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.OK, response.getStatus() );
        verify( applicationResourceService ).install( form );
    }

    @Test
    void handleInstallUrl()
    {
        final Application application = createApplication();
        final ApplicationInfoJson resultJson = ApplicationInfoJson.create( application, null, false );
        when( applicationResourceService.installUrl( any() ) ).thenReturn( resultJson );

        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.POST );
        request.setRawPath( "/_/server:app/installUrl" );
        request.setBody( "{\"URL\":\"https://enonic.net\"}" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.OK, response.getStatus() );
        final String body = response.getBody().toString();
        assertTrue( body.contains( "\"key\":\"testapplication\"" ) );
    }

    @Test
    void handleInstallUrlForceRequired()
    {
        when( applicationResourceService.installUrl( any() ) ).thenThrow(
            new ApplicationConflictException( ApplicationKey.from( "testapplication" ), "needs force" ) );

        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.POST );
        request.setRawPath( "/_/server:app/installUrl" );
        request.setBody( "{\"URL\":\"https://enonic.net\",\"force\":false}" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.CONFLICT, response.getStatus() );
        assertTrue( response.getBody().toString().contains( "needs force" ) );
    }

    @Test
    void handleInstallRefused()
    {
        final MultipartForm form = mock( MultipartForm.class );
        when( multipartService.parse( any() ) ).thenReturn( form );
        when( applicationResourceService.install( form ) ).thenThrow(
            new ApplicationInstallException( "Application testapplication is not permitted on this instance" ) );

        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.POST );
        request.setRawPath( "/_/server:app/install" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.BAD_REQUEST, response.getStatus() );
        assertTrue( response.getBody().toString().contains( "Application testapplication is not permitted on this instance" ) );
    }

    @Test
    void handleInstallUrlRefused()
    {
        when( applicationResourceService.installUrl( any() ) ).thenThrow(
            new ApplicationInstallException( "Cannot install system application globally" ) );

        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.POST );
        request.setRawPath( "/_/server:app/installUrl" );
        request.setBody( "{\"URL\":\"https://enonic.net\",\"force\":false}" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.BAD_REQUEST, response.getStatus() );
        assertTrue( response.getBody().toString().contains( "Cannot install system application globally" ) );
    }

    @Test
    void handleInstallUrlBadRequest()
    {
        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.POST );
        request.setRawPath( "/_/server:app/installUrl" );
        request.setBody( "not json" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.BAD_REQUEST, response.getStatus() );
    }

    @Test
    void handleStart()
    {
        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.POST );
        request.setRawPath( "/_/server:app/start" );
        request.setBody( "{\"key\":\"testapplication\"}" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.OK, response.getStatus() );
        verify( applicationResourceService ).start( any() );
    }

    @Test
    void handleStop()
    {
        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.POST );
        request.setRawPath( "/_/server:app/stop" );
        request.setBody( "{\"key\":\"testapplication\"}" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.OK, response.getStatus() );
        verify( applicationResourceService ).stop( any() );
    }

    @Test
    void handleUninstall()
    {
        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.POST );
        request.setRawPath( "/_/server:app/uninstall" );
        request.setBody( "{\"key\":\"testapplication\"}" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.OK, response.getStatus() );
        final ArgumentCaptor<ApplicationParams> captor = ArgumentCaptor.forClass( ApplicationParams.class );
        verify( applicationResourceService ).uninstall( captor.capture() );
        assertEquals( Set.of( "testapplication" ), captor.getValue().getKey() );
    }

    @Test
    void handleUninstallForceRequired()
    {
        when( applicationResourceService.uninstall( any() ) ).thenReturn( new ApplicationActionResultJson(
            List.of( ApplicationActionResultJson.ActionResult.forceRequired( "testapplication", "needs force" ) ) ) );

        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.POST );
        request.setRawPath( "/_/server:app/uninstall" );
        request.setBody( "{\"key\":\"testapplication\"}" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.OK, response.getStatus() );
        final String body = response.getBody().toString();
        assertTrue( body.contains( "\"success\":false" ) );
        assertTrue( body.contains( "\"message\":\"needs force\"" ) );
        assertTrue( body.contains( "\"forceRequired\":true" ) );
    }

    @Test
    void handleUninstallMultiple()
    {
        final WebRequest request = new WebRequest();
        request.setMethod( HttpMethod.POST );
        request.setRawPath( "/_/server:app/uninstall" );
        request.setBody( "{\"key\":[\"app1\",\"app2\"]}" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.OK, response.getStatus() );
        final ArgumentCaptor<ApplicationParams> captor = ArgumentCaptor.forClass( ApplicationParams.class );
        verify( applicationResourceService ).uninstall( captor.capture() );
        assertEquals( Set.of( "app1", "app2" ), captor.getValue().getKey() );
    }

    @Test
    void onSseEvent_open_addsToGroupAndSendsList()
    {
        when( applicationResourceService.getGlobalApplications() ).thenReturn( List.of() );

        final UUID clientId = UUID.randomUUID();
        final SseEvent event = SseEvent.create()
            .type( SseEventType.OPEN )
            .clientId( clientId )
            .attributes( GenericValue.newObject().build() )
            .build();

        handler.onSseEvent( event );

        verify( sseManager ).addToGroup( "server:app:events", clientId );
        verify( sseManager ).send( eq( clientId ), any( SseMessage.class ) );
    }

    @Test
    void onSseEvent_close_isIgnored()
    {
        final SseEvent event = SseEvent.create()
            .type( SseEventType.CLOSE )
            .clientId( UUID.randomUUID() )
            .attributes( GenericValue.newObject().build() )
            .build();

        handler.onSseEvent( event );

        verify( sseManager, never() ).addToGroup( any(), any() );
        verify( sseManager, never() ).send( any(), any() );
    }

    @Test
    void onEvent_wrongType_ignored()
    {
        final Event event = Event.create( "unknown.event" ).localOrigin( true ).value( "eventType", "installed" ).build();

        handler.onEvent( event );

        verify( sseManager, never() ).sendToGroup( any(), any() );
    }

    @Test
    void onEvent_nonLocalOrigin_sendsToGroup()
    {
        when( sseManager.getGroupSize( "server:app:events" ) ).thenReturn( 1 );
        final ApplicationInfoJson info = ApplicationInfoJson.create( createApplication(), null, false );
        when( applicationResourceService.getInstalledApplication( ApplicationKey.from( "testapplication" ) ) ).thenReturn( info );

        final Event event = Event.create( "application.cluster" )
            .localOrigin( false )
            .value( "eventType", "installed" )
            .value( "key", "testapplication" )
            .build();

        handler.onEvent( event );

        verify( sseManager ).sendToGroup( eq( "server:app:events" ), any( SseMessage.class ) );
    }

    @Test
    void onEvent_localApplication_skipsSend()
    {
        when( sseManager.getGroupSize( "server:app:events" ) ).thenReturn( 1 );
        when( applicationResourceService.isLocalApplication( ApplicationKey.from( "testapplication" ) ) ).thenReturn( true );

        final Event event = Event.create( "application.cluster" )
            .localOrigin( false )
            .value( "eventType", "uninstalled" )
            .value( "key", "testapplication" )
            .build();

        handler.onEvent( event );

        verify( sseManager, never() ).sendToGroup( any(), any() );
    }

    @Test
    void onSseEvent_open_listsGlobalApplicationsOnly()
    {
        final UUID clientId = UUID.randomUUID();
        final SseEvent event = SseEvent.create()
            .type( SseEventType.OPEN )
            .clientId( clientId )
            .attributes( GenericValue.newObject().build() )
            .build();

        handler.onSseEvent( event );

        verify( applicationResourceService ).getGlobalApplications();
        verify( applicationResourceService, never() ).getInstalledApplications();
    }

    @Test
    void onEvent_emptyGroup_skipsSend()
    {
        when( sseManager.getGroupSize( "server:app:events" ) ).thenReturn( 0 );

        final Event event = Event.create( "application.cluster" )
            .localOrigin( true )
            .value( "eventType", "installed" )
            .value( "key", "testapplication" )
            .build();

        handler.onEvent( event );

        verify( sseManager, never() ).sendToGroup( any(), any() );
    }

    @Test
    void onEvent_uninstalled_sendsToGroup()
    {
        when( sseManager.getGroupSize( "server:app:events" ) ).thenReturn( 1 );

        final Event event = Event.create( "application.cluster" )
            .localOrigin( true )
            .value( "eventType", "uninstalled" )
            .value( "key", "testapplication" )
            .build();

        handler.onEvent( event );

        verify( sseManager ).sendToGroup( eq( "server:app:events" ), any( SseMessage.class ) );
    }

    @Test
    void onEvent_installed_missingApplication_skipsSend()
    {
        when( sseManager.getGroupSize( "server:app:events" ) ).thenReturn( 1 );
        when( applicationResourceService.getInstalledApplication( any() ) ).thenReturn( null );

        final Event event = Event.create( "application.cluster" )
            .localOrigin( true )
            .value( "eventType", "installed" )
            .value( "key", "testapplication" )
            .build();

        handler.onEvent( event );

        verify( sseManager, never() ).sendToGroup( any(), any() );
    }

    @Test
    void onEvent_installed_sendsToGroup()
    {
        when( sseManager.getGroupSize( "server:app:events" ) ).thenReturn( 1 );
        final ApplicationInfoJson info = ApplicationInfoJson.create( createApplication(), null, false );
        when( applicationResourceService.getInstalledApplication( ApplicationKey.from( "testapplication" ) ) ).thenReturn( info );

        final Event event = Event.create( "application.cluster" )
            .localOrigin( true )
            .value( "eventType", "installed" )
            .value( "key", "testapplication" )
            .build();

        handler.onEvent( event );

        verify( sseManager ).sendToGroup( eq( "server:app:events" ), any( SseMessage.class ) );
    }

    @Test
    void onEvent_unknownSubType_ignored()
    {
        final Event event = Event.create( "application.cluster" )
            .localOrigin( true )
            .value( "eventType", "bogus" )
            .value( "key", "testapplication" )
            .build();

        handler.onEvent( event );

        verify( sseManager, never() ).sendToGroup( any(), any() );
    }

    private Application createApplication()
    {
        final Application application = mock( Application.class );
        when( application.getClassLoader() ).thenReturn( getClass().getClassLoader() );
        when( application.getKey() ).thenReturn( ApplicationKey.from( "testapplication" ) );
        when( application.getVersion() ).thenReturn( Version.parseVersion( "1.0.0" ) );
        when( application.getMinSystemVersion() ).thenReturn( "5.0" );
        when( application.getMaxSystemVersion() ).thenReturn( "5.1" );
        when( application.isStarted() ).thenReturn( true );
        when( application.getInstalledTime() ).thenReturn( Instant.parse( "2011-01-01T00:00:00.00Z" ) );
        when( application.getModifiedTime() ).thenReturn( Instant.parse( "2012-01-01T00:00:00.00Z" ) );
        return application;
    }

    @Test
    void handleList()
    {
        final ApplicationInfoJson info = ApplicationInfoJson.create( createApplication(), null, false );
        when( applicationResourceService.getInstalledApplications() ).thenReturn( List.of( info ) );

        final WebRequest request = ManagementApiTestSupport.request( HttpMethod.GET, "/server:app" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.OK, response.getStatus() );
        assertTrue( String.valueOf( response.getBody() ).startsWith( "{\"applications\":[" ) );
    }

    @Test
    void handleListReportsTitleAndSystem()
    {
        final Application system = createApplication();
        when( system.isSystem() ).thenReturn( true );
        final ApplicationDescriptor descriptor = mock( ApplicationDescriptor.class );
        when( descriptor.getTitle() ).thenReturn( "Test application" );
        final List<ApplicationInfoJson> infos =
            List.of( ApplicationInfoJson.create( system, descriptor, false ), ApplicationInfoJson.create( createApplication(), null, false ) );
        when( applicationResourceService.getInstalledApplications() ).thenReturn( infos );

        final WebResponse response = handler.handle( ManagementApiTestSupport.request( HttpMethod.GET, "/server:app" ) );

        final String body = String.valueOf( response.getBody() );
        assertTrue( body.contains( "\"title\":\"Test application\"" ), body );
        assertFalse( body.contains( "displayName" ), body );
        assertTrue( body.contains( "\"system\":true" ), body );
        assertTrue( body.contains( "\"system\":false" ), body );
    }

    @Test
    void handleWatchAndEventsAlias()
    {
        assertNotNull( handler.handle( ManagementApiTestSupport.request( HttpMethod.GET, "/server:app/watch" ) ).getSse() );
        assertNotNull( handler.handle( ManagementApiTestSupport.request( HttpMethod.GET, "/server:app/events" ) ).getSse() );
    }

    @Test
    void handlePullAndInstallUrlAlias()
    {
        final ApplicationInfoJson resultJson = ApplicationInfoJson.create( createApplication(), null, false );
        when( applicationResourceService.installUrl( any() ) ).thenReturn( resultJson );

        final WebRequest pull = ManagementApiTestSupport.request( HttpMethod.POST, "/server:app/pull", "{\"URL\":\"https://repo.enonic.com/app.jar\"}" );
        assertEquals( HttpStatus.OK, handler.handle( pull ).getStatus() );

        final WebRequest legacy = ManagementApiTestSupport.request( HttpMethod.POST, "/server:app/installUrl", "{\"URL\":\"https://repo.enonic.com/app.jar\"}" );
        assertEquals( HttpStatus.OK, handler.handle( legacy ).getStatus() );
    }

    @Test
    void pullIsItsOwnVerb()
    {
        final Map<String, String> uploadOnly = Map.of( "api.server:app.verbs", "list, install" );

        final WebRequest pull = ManagementApiTestSupport.request( HttpMethod.POST, "/server:app/pull", "{\"URL\":\"https://x/app.jar\"}" );
        assertEquals( HttpStatus.FORBIDDEN, ManagementApiTestSupport.withVirtualHostContext( uploadOnly, () -> handler.handle( pull ) ).getStatus() );

        final WebRequest legacy = ManagementApiTestSupport.request( HttpMethod.POST, "/server:app/installUrl", "{\"URL\":\"https://x/app.jar\"}" );
        assertEquals( HttpStatus.FORBIDDEN, ManagementApiTestSupport.withVirtualHostContext( uploadOnly, () -> handler.handle( legacy ) ).getStatus() );
        verify( applicationResourceService, never() ).installUrl( any() );
    }

    @Test
    void listReportsIconHash()
    {
        final Icon icon = pngIcon();
        final ApplicationDescriptor descriptor = mock( ApplicationDescriptor.class );
        when( descriptor.getIcon() ).thenReturn( icon );
        final List<ApplicationInfoJson> infos = List.of( ApplicationInfoJson.create( createApplication(), descriptor, false ),
                                                         ApplicationInfoJson.create( createApplication(), null, false ) );
        when( applicationResourceService.getInstalledApplications() ).thenReturn( infos );

        final WebResponse response = handler.handle( ManagementApiTestSupport.request( HttpMethod.GET, "/server:app" ) );

        assertThat( String.valueOf( response.getBody() ) ).containsOnlyOnce( "\"iconHash\":\"" + IconHash.of( icon ) + "\"" );
    }

    @Test
    void iconWithCurrentHashIsImmutable()
    {
        final Icon icon = pngIcon();
        when( applicationResourceService.getApplicationIcon( ApplicationKey.from( "testapplication" ) ) ).thenReturn( Optional.of( icon ) );

        final WebResponse response = handler.handle( iconRequest( "testapplication", IconHash.of( icon ) ) );

        assertEquals( HttpStatus.OK, response.getStatus() );
        assertThat( (byte[]) response.getBody() ).isEqualTo( icon.toByteArray() );
        assertEquals( MediaType.PNG, response.getContentType() );
        assertThat( response.getHeaders() ).containsEntry( HttpHeaders.CACHE_CONTROL, "max-age=31536000, immutable" )
            .containsEntry( HttpHeaders.X_CONTENT_TYPE_OPTIONS, "nosniff" )
            .doesNotContainKey( HttpHeaders.CONTENT_SECURITY_POLICY );
    }

    @Test
    void iconWithoutCurrentHashIsNotStored()
    {
        final Icon icon = pngIcon();
        when( applicationResourceService.getApplicationIcon( ApplicationKey.from( "testapplication" ) ) ).thenReturn( Optional.of( icon ) );

        assertThat( handler.handle( iconRequest( "testapplication", null ) ).getHeaders() ).containsEntry( HttpHeaders.CACHE_CONTROL,
                                                                                                       "private, no-store" );
        assertThat( handler.handle( iconRequest( "testapplication", "stale" ) ).getHeaders() ).containsEntry( HttpHeaders.CACHE_CONTROL,
                                                                                                          "private, no-store" );
    }

    @Test
    void iconWithStaleHashReturnsTheCurrentIcon()
    {
        final Icon icon = pngIcon();
        when( applicationResourceService.getApplicationIcon( ApplicationKey.from( "testapplication" ) ) ).thenReturn( Optional.of( icon ) );

        final WebRequest request = iconRequest( "testapplication", "stale" );
        request.getHeaders().put( HttpHeaders.IF_NONE_MATCH, "\"" + IconHash.of( icon ) + "\"" );

        final WebResponse response = handler.handle( request );

        assertEquals( HttpStatus.OK, response.getStatus() );
        assertThat( (byte[]) response.getBody() ).isEqualTo( icon.toByteArray() );
        assertThat( response.getHeaders() ).doesNotContainKey( HttpHeaders.ETAG );
    }

    @Test
    void svgIconIsSandboxed()
    {
        final Icon icon = Icon.from( "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes( StandardCharsets.UTF_8 ), "image/svg+xml",
                                     Instant.EPOCH );
        when( applicationResourceService.getApplicationIcon( ApplicationKey.from( "testapplication" ) ) ).thenReturn( Optional.of( icon ) );

        final WebResponse response = handler.handle( iconRequest( "testapplication", null ) );

        assertThat( response.getHeaders().get( HttpHeaders.CONTENT_SECURITY_POLICY ) ).startsWith( "sandbox;" );
        assertThat( response.getHeaders() ).containsEntry( HttpHeaders.X_CONTENT_TYPE_OPTIONS, "nosniff" );
    }

    @Test
    void iconNotFound()
    {
        when( applicationResourceService.getApplicationIcon( ApplicationKey.from( "testapplication" ) ) ).thenReturn( Optional.empty() );

        final WebResponse response = handler.handle( iconRequest( "testapplication", null ) );

        assertEquals( HttpStatus.NOT_FOUND, response.getStatus() );
        assertThat( String.valueOf( response.getBody() ) ).contains( "\"status\":404" );
    }

    @Test
    void iconWithoutKeyIsBadRequest()
    {
        final WebResponse response = handler.handle( ManagementApiTestSupport.request( HttpMethod.GET, "/server:app/icon" ) );

        assertEquals( HttpStatus.BAD_REQUEST, response.getStatus() );
    }

    @Test
    void iconIsServedUnderTheListVerb()
    {
        final Icon icon = pngIcon();
        when( applicationResourceService.getApplicationIcon( ApplicationKey.from( "testapplication" ) ) ).thenReturn( Optional.of( icon ) );

        final WebRequest allowed = iconRequest( "testapplication", null );
        assertEquals( HttpStatus.OK,
                      ManagementApiTestSupport.withVirtualHostContext( Map.of( "api.server:app.verbs", "list" ), () -> handler.handle( allowed ) )
                          .getStatus() );

        final WebRequest denied = iconRequest( "testapplication", null );
        assertEquals( HttpStatus.FORBIDDEN,
                      ManagementApiTestSupport.withVirtualHostContext( Map.of( "api.server:app.verbs", "watch" ), () -> handler.handle( denied ) )
                          .getStatus() );
    }

    private static Icon pngIcon()
    {
        return Icon.from( new byte[]{1, 2, 3}, "image/png", Instant.EPOCH );
    }

    private static WebRequest iconRequest( final String key, final String version )
    {
        final WebRequest request = ManagementApiTestSupport.request( HttpMethod.GET, "/server:app/icon" );
        request.getParams().put( "key", key );
        if ( version != null )
        {
            request.getParams().put( "v", version );
        }
        return request;
    }
}
