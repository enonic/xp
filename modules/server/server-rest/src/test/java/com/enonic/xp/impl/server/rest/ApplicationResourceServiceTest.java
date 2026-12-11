package com.enonic.xp.impl.server.rest;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatcher;

import com.google.common.io.ByteSource;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationConflictException;
import com.enonic.xp.app.ApplicationDescriptor;
import com.enonic.xp.app.ApplicationDescriptorService;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.app.Applications;
import com.enonic.xp.app.InstallGlobalApplicationParams;
import com.enonic.xp.app.UninstallApplicationParams;
import com.enonic.xp.icon.Icon;
import com.enonic.xp.impl.server.rest.model.ApplicationInfoJson;
import com.enonic.xp.impl.server.rest.model.ApplicationActionResultJson;
import com.enonic.xp.impl.server.rest.model.ApplicationInstallParams;
import com.enonic.xp.impl.server.rest.model.ApplicationParams;
import com.enonic.xp.util.Version;
import com.enonic.xp.web.multipart.MultipartForm;
import com.enonic.xp.web.multipart.MultipartItem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApplicationResourceServiceTest
{
    private ApplicationService applicationService;

    private ApplicationDescriptorService applicationDescriptorService;

    private ApplicationResourceService service;

    @BeforeEach
    void setUp()
    {
        applicationService = mock( ApplicationService.class );
        applicationDescriptorService = mock( ApplicationDescriptorService.class );
        service = new ApplicationResourceService( applicationService, applicationDescriptorService, _ -> {
        } );
        service.applicationLoader = mock( ApplicationLoader.class );
    }

    @Test
    void install()
    {
        final Application application = createApplication();
        when( applicationService.installGlobalApplication( argThat( install( false ) ) ) ).thenReturn( application );

        final MultipartForm form = mockMultipartForm( ByteSource.wrap( "bytes".getBytes() ), "app-name" );
        final ApplicationInfoJson result = service.install( form );

        assertNotNull( result );
        assertEquals( "testapplication", result.getKey() );
        assertFalse( result.getLocal() );
    }

    @Test
    void install_missing_file()
    {
        final MultipartForm form = mock( MultipartForm.class );

        final RuntimeException ex = assertThrows( RuntimeException.class, () -> service.install( form ) );
        assertEquals( "Missing file item", ex.getMessage() );
    }

    @Test
    void install_error()
    {
        when( applicationService.installGlobalApplication( argThat( install( false ) ) ) ).thenThrow( new RuntimeException() );

        final MultipartForm form = mockMultipartForm( ByteSource.wrap( "bytes".getBytes() ), "app-name" );
        assertThrows( RuntimeException.class, () -> service.install( form ) );
    }

    @Test
    void installUrl()
    {
        final Application application = createApplication();
        when( applicationService.installGlobalApplication( argThat( install( false ) ) ) ).thenReturn( application );
        when( service.applicationLoader.load( any( String.class ), any(), any() ) ).thenReturn( ByteSource.wrap( "bytes".getBytes() ) );

        final ApplicationInstallParams params = createParams( "https://enonic.net", null );
        final ApplicationInfoJson result = service.installUrl( params );

        assertNotNull( result );
        assertEquals( "testapplication", result.getKey() );
        assertFalse( result.getLocal() );
    }

    @Test
    void installUrl_error()
    {
        when( service.applicationLoader.load( any( String.class ), any(), any() ) ).thenThrow( new RuntimeException( "Test error" ) );

        final ApplicationInstallParams params = createParams( "https://enonic.net", null );
        assertThrows( RuntimeException.class, () -> service.installUrl( params ) );
    }

    @Test
    void start()
    {
        final ApplicationParams params = createApplicationParams( "com.enonic.app1", "com.enonic.app2" );
        final ApplicationActionResultJson result = service.start( params );

        verify( applicationService ).startApplication( ApplicationKey.from( "com.enonic.app1" ) );
        verify( applicationService ).startApplication( ApplicationKey.from( "com.enonic.app2" ) );
        assertThat( result.getResults() ).containsExactlyInAnyOrder( new ApplicationActionResultJson.ActionResult( "com.enonic.app1", true ),
                                                            new ApplicationActionResultJson.ActionResult( "com.enonic.app2", true ) );
    }

    @Test
    void stop()
    {
        final ApplicationParams params = createApplicationParams( "com.enonic.app1", "com.enonic.app2" );
        final ApplicationActionResultJson result = service.stop( params );

        verify( applicationService ).stopApplication( ApplicationKey.from( "com.enonic.app1" ) );
        verify( applicationService ).stopApplication( ApplicationKey.from( "com.enonic.app2" ) );
        assertThat( result.getResults() ).containsExactlyInAnyOrder( new ApplicationActionResultJson.ActionResult( "com.enonic.app1", true ),
                                                            new ApplicationActionResultJson.ActionResult( "com.enonic.app2", true ) );
    }

    @Test
    void uninstall()
    {
        final ApplicationParams params = createApplicationParams( "com.enonic.app1", "com.enonic.app2" );
        final ApplicationActionResultJson result = service.uninstall( params );

        verify( applicationService ).uninstallApplication( argThat( uninstall( "com.enonic.app1", false ) ) );
        verify( applicationService ).uninstallApplication( argThat( uninstall( "com.enonic.app2", false ) ) );
        assertThat( result.getResults() ).containsExactlyInAnyOrder( new ApplicationActionResultJson.ActionResult( "com.enonic.app1", true ),
                                                            new ApplicationActionResultJson.ActionResult( "com.enonic.app2", true ) );
    }

    @Test
    void start_stop_schema_application_rejected()
    {
        final Application schemaApp = mock( Application.class );
        when( schemaApp.isCodeless() ).thenReturn( true );
        when( applicationService.getInstalledApplication( ApplicationKey.from( "com.enonic.schema" ) ) ).thenReturn( schemaApp );

        final ApplicationParams params = createApplicationParams( "com.enonic.app1", "com.enonic.schema" );

        final ApplicationActionResultJson.ActionResult rejected =
            new ApplicationActionResultJson.ActionResult( "com.enonic.schema", false, ApplicationResourceService.CODELESS_APPLICATION_MESSAGE );

        assertThat( service.start( params ).getResults() ).containsExactlyInAnyOrder(
            new ApplicationActionResultJson.ActionResult( "com.enonic.app1", true ), rejected );
        assertThat( service.stop( params ).getResults() ).containsExactlyInAnyOrder(
            new ApplicationActionResultJson.ActionResult( "com.enonic.app1", true ), rejected );

        verify( applicationService, never() ).startApplication( ApplicationKey.from( "com.enonic.schema" ) );
        verify( applicationService, never() ).stopApplication( ApplicationKey.from( "com.enonic.schema" ) );
    }

    @Test
    void installed_application_schema_flag()
    {
        final Application application = createApplication();
        when( application.isCodeless() ).thenReturn( true );
        when( applicationService.getInstalledApplication( application.getKey() ) ).thenReturn( application );

        assertThat( service.getInstalledApplication( application.getKey() ).getCodeless() ).isTrue();
    }

    @Test
    void start_failure()
    {
        doThrow( new RuntimeException( "start failed" ) ).when( applicationService )
            .startApplication( ApplicationKey.from( "com.enonic.app2" ) );

        final ApplicationParams params = createApplicationParams( "com.enonic.app1", "com.enonic.app2" );
        final ApplicationActionResultJson result = service.start( params );

        assertThat( result.getResults() ).containsExactlyInAnyOrder( new ApplicationActionResultJson.ActionResult( "com.enonic.app1", true ),
                                                            new ApplicationActionResultJson.ActionResult( "com.enonic.app2", false ) );
    }

    @Test
    void stop_failure()
    {
        doThrow( new RuntimeException( "stop failed" ) ).when( applicationService )
            .stopApplication( ApplicationKey.from( "com.enonic.app2" ) );

        final ApplicationParams params = createApplicationParams( "com.enonic.app1", "com.enonic.app2" );
        final ApplicationActionResultJson result = service.stop( params );

        assertThat( result.getResults() ).containsExactlyInAnyOrder( new ApplicationActionResultJson.ActionResult( "com.enonic.app1", true ),
                                                            new ApplicationActionResultJson.ActionResult( "com.enonic.app2", false ) );
    }

    @Test
    void uninstall_failure()
    {
        doThrow( new RuntimeException( "uninstall failed" ) ).when( applicationService )
            .uninstallApplication( argThat( uninstall( "com.enonic.app2", false ) ) );

        final ApplicationParams params = createApplicationParams( "com.enonic.app1", "com.enonic.app2" );
        final ApplicationActionResultJson result = service.uninstall( params );

        assertThat( result.getResults() ).containsExactlyInAnyOrder( new ApplicationActionResultJson.ActionResult( "com.enonic.app1", true ),
                                                            new ApplicationActionResultJson.ActionResult( "com.enonic.app2", false ) );
    }

    @Test
    void uninstall_force_required()
    {
        final ApplicationKey key = ApplicationKey.from( "com.enonic.app1" );
        doThrow( new ApplicationConflictException( key, "needs force" ) ).when( applicationService ).uninstallApplication( argThat( uninstall( key.toString(), false ) ) );

        final ApplicationActionResultJson result = service.uninstall( createApplicationParams( "com.enonic.app1" ) );

        assertThat( result.getResults() ).containsExactly(
            ApplicationActionResultJson.ActionResult.forceRequired( "com.enonic.app1", "needs force" ) );
    }

    @Test
    void uninstall_force()
    {
        final ApplicationParams params = createApplicationParams( "com.enonic.app1" );
        params.setForce( true );

        final ApplicationActionResultJson result = service.uninstall( params );

        verify( applicationService ).uninstallApplication( argThat( uninstall( "com.enonic.app1", true ) ) );
        assertThat( result.getResults() ).containsExactly( new ApplicationActionResultJson.ActionResult( "com.enonic.app1", true ) );
    }

    @Test
    void install_force()
    {
        final Application application = createApplication();
        when( applicationService.installGlobalApplication( argThat( install( true ) ) ) ).thenReturn( application );

        final MultipartForm form = mockMultipartForm( ByteSource.wrap( "bytes".getBytes() ), "app-name" );
        when( form.getAsString( "force" ) ).thenReturn( "true" );

        assertEquals( "testapplication", service.install( form ).getKey() );
    }

    @Test
    void installUrl_force()
    {
        final Application application = createApplication();
        when( applicationService.installGlobalApplication( argThat( install( true ) ) ) ).thenReturn( application );
        when( service.applicationLoader.load( any( String.class ), any(), any() ) ).thenReturn( ByteSource.wrap( "bytes".getBytes() ) );

        final ApplicationInstallParams params = createParams( "https://enonic.net", null, true );

        assertEquals( "testapplication", service.installUrl( params ).getKey() );
    }

    @Test
    void getGlobalApplications_leavesOutLocalAndSystem()
    {
        final Application global = createApplication( "global" );
        final Application local = createApplication( "local" );
        final Application system = createApplication( "system" );
        when( system.isSystem() ).thenReturn( true );
        when( applicationService.getInstalledApplications() ).thenReturn( Applications.from( global, local, system ) );
        when( applicationService.isLocalApplication( ApplicationKey.from( "local" ) ) ).thenReturn( true );

        assertThat( service.getInstalledApplications() ).extracting( ApplicationInfoJson::getKey )
            .containsExactly( "global", "local", "system" );
        assertThat( service.getGlobalApplications() ).extracting( ApplicationInfoJson::getKey ).containsExactly( "global" );
    }

    @Test
    void getInstalledApplication_reportsIconHash()
    {
        final Application application = createApplication( "withicon" );
        final ApplicationKey key = ApplicationKey.from( "withicon" );
        final Icon icon = Icon.from( new byte[]{1, 2, 3}, "image/png", Instant.EPOCH );
        final ApplicationDescriptor descriptor = mock( ApplicationDescriptor.class );
        when( descriptor.getIcon() ).thenReturn( icon );
        when( applicationService.getInstalledApplication( key ) ).thenReturn( application );
        when( applicationDescriptorService.get( key ) ).thenReturn( descriptor );

        assertThat( service.getInstalledApplication( key ).getIconHash() ).isEqualTo( IconHash.of( icon ) ).hasSize( 22 );
    }

    @Test
    void getInstalledApplication_withoutIcon_hasNoIconHash()
    {
        final Application application = createApplication( "noicon" );
        final ApplicationKey key = ApplicationKey.from( "noicon" );
        when( applicationService.getInstalledApplication( key ) ).thenReturn( application );
        when( applicationDescriptorService.get( key ) ).thenReturn( mock( ApplicationDescriptor.class ) );

        assertThat( service.getInstalledApplication( key ).getIconHash() ).isNull();
    }

    @Test
    void getApplicationIcon()
    {
        final Application application = createApplication( "withicon" );
        final ApplicationKey key = ApplicationKey.from( "withicon" );
        final Icon icon = Icon.from( new byte[]{1, 2, 3}, "image/png", Instant.EPOCH );
        final ApplicationDescriptor descriptor = mock( ApplicationDescriptor.class );
        when( descriptor.getIcon() ).thenReturn( icon );
        when( applicationService.getInstalledApplication( key ) ).thenReturn( application );
        when( applicationDescriptorService.get( key ) ).thenReturn( descriptor );

        assertThat( service.getApplicationIcon( key ) ).contains( icon );
    }

    @Test
    void getApplicationIcon_withoutIcon()
    {
        final Application application = createApplication( "noicon" );
        final ApplicationKey key = ApplicationKey.from( "noicon" );
        when( applicationService.getInstalledApplication( key ) ).thenReturn( application );
        when( applicationDescriptorService.get( key ) ).thenReturn( mock( ApplicationDescriptor.class ) );

        assertThat( service.getApplicationIcon( key ) ).isEmpty();
    }

    @Test
    void getApplicationIcon_notInstalled()
    {
        final ApplicationKey key = ApplicationKey.from( "missing" );
        final ApplicationDescriptor descriptor = mock( ApplicationDescriptor.class );
        when( descriptor.getIcon() ).thenReturn( Icon.from( new byte[]{1}, "image/png", Instant.EPOCH ) );
        when( applicationDescriptorService.get( key ) ).thenReturn( descriptor );

        assertThat( service.getApplicationIcon( key ) ).isEmpty();
    }

    private static ApplicationParams createApplicationParams( final String... keys )
    {
        final ApplicationParams params = new ApplicationParams();
        params.setKey( java.util.Set.of( keys ) );
        return params;
    }

    private static ApplicationInstallParams createParams( final String url, final String sha512 )
    {
        return createParams( url, sha512, false );
    }

    private static ApplicationInstallParams createParams( final String url, final String sha512, final boolean force )
    {
        final com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        final com.fasterxml.jackson.databind.node.ObjectNode node = mapper.createObjectNode();
        node.put( "URL", url );
        node.put( "force", force );
        if ( sha512 != null )
        {
            node.put( "sha512", sha512 );
        }
        try
        {
            return mapper.treeToValue( node, ApplicationInstallParams.class );
        }
        catch ( Exception e )
        {
            throw new RuntimeException( e );
        }
    }

    private static MultipartForm mockMultipartForm( final ByteSource byteSource, final String fileName )
    {
        final MultipartItem multipartItem = mock( MultipartItem.class );
        when( multipartItem.getBytes() ).thenReturn( byteSource );
        when( multipartItem.getFileName() ).thenReturn( fileName );

        final MultipartForm form = mock( MultipartForm.class );
        when( form.get( "file" ) ).thenReturn( multipartItem );
        return form;
    }

    private Application createApplication()
    {
        return createApplication( "testapplication" );
    }

    private Application createApplication( final String key )
    {
        final Application application = mock( Application.class );
        when( application.getKey() ).thenReturn( ApplicationKey.from( key ) );
        when( application.getVersion() ).thenReturn( Version.parseVersion( "1.0.0" ) );
        when( application.getMinSystemVersion() ).thenReturn( "5.0" );
        when( application.getMaxSystemVersion() ).thenReturn( "5.1" );
        when( application.isStarted() ).thenReturn( true );
        when( application.getInstalledTime() ).thenReturn( Instant.parse( "2011-01-01T00:00:00.00Z" ) );
        when( application.getModifiedTime() ).thenReturn( Instant.parse( "2012-01-01T00:00:00.00Z" ) );
        when( application.getClassLoader() ).thenReturn( getClass().getClassLoader() );
        return application;
    }

    private static ArgumentMatcher<InstallGlobalApplicationParams> install( final boolean force )
    {
        return params -> params.isForce() == force;
    }

    private static ArgumentMatcher<UninstallApplicationParams> uninstall( final String key, final boolean force )
    {
        return params -> params.getKey().equals( ApplicationKey.from( key ) ) && params.isForce() == force;
    }
}
