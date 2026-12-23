package com.enonic.xp.core.impl.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatcher;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.mockito.verification.VerificationMode;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.VersionRange;

import com.google.common.io.ByteSource;
import com.google.common.io.ByteStreams;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationConflictException;
import com.enonic.xp.app.ApplicationInvalidationLevel;
import com.enonic.xp.app.ApplicationInvalidator;
import com.enonic.xp.app.ApplicationInstallException;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationNotFoundException;
import com.enonic.xp.app.Applications;
import com.enonic.xp.app.InstallGlobalApplicationParams;
import com.enonic.xp.app.UninstallApplicationParams;
import com.enonic.xp.audit.AuditLogService;
import com.enonic.xp.config.ConfigBuilder;
import com.enonic.xp.config.Configuration;
import com.enonic.xp.core.impl.app.event.ApplicationClusterEvents;
import com.enonic.xp.core.impl.app.event.ApplicationEvents;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.util.BinaryReference;
import com.enonic.xp.event.Event;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.Nodes;
import com.enonic.xp.util.Version;
import com.enonic.xp.schema.SchemaNodePropertyNames;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApplicationServiceImplTest
    extends BundleBasedTest
{
    private final ApplicationRepoServiceImpl repoService = mock( ApplicationRepoServiceImpl.class );

    private ApplicationServiceImpl service;

    private ApplicationRegistryImpl applicationRegistry;

    private EventPublisher eventPublisher;

    private AppFilterService appFilterService;

    private ApplicationFactoryServiceMock applicationFactoryService;

    @BeforeEach
    void initService()
    {
        final BundleContext bundleContext = getBundleContext();

        this.appFilterService = mock( AppFilterService.class );
        this.applicationFactoryService = new ApplicationFactoryServiceMock( appFilterService );
        this.applicationRegistry = new ApplicationRegistryImpl( bundleContext, new ApplicationListenerHub(), applicationFactoryService );
        this.eventPublisher = mock( EventPublisher.class );

        AppConfig appConfig = mock( AppConfig.class, invocation -> invocation.getMethod().getDefaultValue() );
        AuditLogService auditLogService = mock( AuditLogService.class );

        when( appFilterService.accept( any( ApplicationKey.class ) ) ).thenReturn( true );
        when( repoService.getApplications() ).thenReturn( Nodes.empty() );

        final ApplicationAuditLogSupportImpl auditLogSupport = new ApplicationAuditLogSupportImpl( auditLogService );
        auditLogSupport.activate( appConfig );

        this.service = new ApplicationServiceImpl( bundleContext, applicationRegistry, repoService, eventPublisher, appFilterService,
                                                   auditLogSupport );
    }

    @Test
    void get_installed_application()
    {
        final Bundle bundle = deployAppBundle( "app1" );
        applicationRegistry.registerApplication( bundle );

        final ApplicationAdaptor result = (ApplicationAdaptor) this.service.getInstalledApplication( ApplicationKey.from( "app1" ) );
        assertNotNull( result );
        assertSame( bundle, result.getBundle() );
    }

    @Test
    void get_application()
    {
        final Bundle bundle = deployAppBundle( "app1" );
        applicationRegistry.registerApplication( bundle );

        final ApplicationAdaptor result = (ApplicationAdaptor) this.service.get( ApplicationKey.from( "app1" ) );
        assertNotNull( result );
        assertSame( bundle, result.getBundle() );
    }

    @Test
    void get_application_not_found()
    {
        assertNull( this.service.getInstalledApplication( ApplicationKey.from( "app1" ) ) );
    }

    @Test
    void get_all_applications()
    {
        final Bundle bundle1 = deployAppBundle( "app1" );
        final Bundle bundle2 = deployAppBundle( "app2" );
        deployBundle( "noapp" );

        applicationRegistry.registerApplication( bundle1 );
        applicationRegistry.registerApplication( bundle2 );

        final Applications result = this.service.getInstalledApplications();
        assertNotNull( result );
        assertEquals( 2, result.getSize() );
    }

    @Test
    void list()
    {
        final Bundle bundle1 = deployAppBundle( "app1" );
        final Bundle bundle2 = deployAppBundle( "app2" );
        deployBundle( "noapp" );

        applicationRegistry.registerApplication( bundle1 );
        applicationRegistry.registerApplication( bundle2 );

        final Applications result = this.service.list();
        assertNotNull( result );
        assertEquals( 2, result.getSize() );
    }

    @Test
    void list_includes_persisted_only_applications()
    {
        final Bundle bundle = deployAppBundle( "app1" );
        applicationRegistry.registerApplication( bundle );

        // app1 is installed from its bundle, the persisted node of app1 must not be listed twice; app2 exists as nodes only
        final Node app1Node = applicationNode( "app1", bundleNodeData() );
        final Node app2Node = applicationNode( "app2", persistedNodeData() );
        when( this.repoService.getApplications() ).thenReturn( Nodes.from( app1Node, app2Node ) );

        final Applications result = this.service.list();
        assertEquals( 2, result.getSize() );
        assertSame( applicationRegistry.get( ApplicationKey.from( "app1" ) ), result.get( 0 ) );

        final Application persisted = result.get( 1 );
        assertInstanceOf( PersistedApplication.class, persisted );
        assertEquals( ApplicationKey.from( "app2" ), persisted.getKey() );
        assertTrue( persisted.isStarted() );
        assertFalse( persisted.isSystem() );
        assertTrue( persisted.isOnThisNode() );
        assertNull( persisted.getClassLoader() );
        assertEquals( Version.emptyVersion, persisted.getVersion() );
        assertNull( persisted.getSystemVersion() );
        assertEquals( Instant.parse( "2026-10-12T10:00:00Z" ), persisted.getInstalledTime() );
        assertEquals( Instant.parse( "2026-10-13T10:00:00Z" ), persisted.getModifiedTime() );
        assertTrue( persisted.getCapabilities().isEmpty() );
        assertNotNull( persisted.getConfig() );
        assertTrue( persisted.getConfig().asMap().isEmpty() );

        assertEquals( result.getApplicationKeys(), this.service.getInstalledApplications().getApplicationKeys() );
    }

    @Test
    void list_skips_a_node_without_bundle_and_without_descriptor()
    {
        when( this.repoService.getApplications() ).thenReturn( Nodes.from( applicationNode( "app1", new PropertyTree() ) ) );

        assertEquals( 0, this.service.list().getSize() );
    }

    @Test
    void get_persisted_only_application()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( applicationNode( "app1", persistedNodeData() ) );

        final Application result = this.service.get( applicationKey );
        assertInstanceOf( PersistedApplication.class, result );
        assertEquals( applicationKey, result.getKey() );
        assertEquals( applicationKey, this.service.getInstalledApplication( applicationKey ).getKey() );

        // without a bundle the application is codeless
        assertNull( result.getClassLoader() );
    }

    @Test
    void list_includes_application_excluded_by_filter()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        when( appFilterService.accept( applicationKey ) ).thenReturn( false );

        // the bundle is installed here like on the other cluster nodes, the filter keeps the application stopped
        final Bundle bundle = deployAppBundle( "app1" );
        applicationRegistry.registerApplication( bundle );
        final PropertyTree data = bundleNodeData();
        data.setBoolean( ApplicationPropertyNames.STARTED, true );
        final Node node = applicationNode( "app1", data );
        when( this.repoService.getApplications() ).thenReturn( Nodes.from( node ) );
        stubApplicationNode( node );

        final Applications result = this.service.list();
        assertEquals( 1, result.getSize() );

        // started in the cluster, which this node reports; the bundle stays stopped here
        final Application excluded = result.get( 0 );
        assertSame( applicationRegistry.get( applicationKey ), excluded );
        assertFalse( excluded.isCodeless() );
        assertFalse( excluded.isOnThisNode() );
        assertNotNull( excluded.getClassLoader() );
        assertTrue( excluded.isStarted() );
        assertNotEquals( Bundle.ACTIVE, bundle.getState() );
        assertFalse( excluded.isLocal() );
        assertFalse( excluded.isSystem() );
    }

    @Test
    void list_skips_an_application_node_not_installed_on_this_node()
    {
        when( this.repoService.getApplications() ).thenReturn( Nodes.from( applicationNode( "app1", bundleNodeData() ) ) );

        assertEquals( 0, this.service.list().getSize() );
    }

    @Test
    void get_application_excluded_by_filter()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        when( appFilterService.accept( applicationKey ) ).thenReturn( false );
        applicationRegistry.registerApplication( deployAppBundle( "app1" ) );

        final Application result = this.service.get( applicationKey );
        assertSame( applicationRegistry.get( applicationKey ), result );
        assertFalse( result.isCodeless() );
        assertFalse( result.isOnThisNode() );
        assertSame( result, this.service.getInstalledApplication( applicationKey ) );
    }

    @Test
    void start_application_excluded_by_filter_throws()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        when( appFilterService.accept( applicationKey ) ).thenReturn( false );
        final Bundle bundle = deployAppBundle( "app1" );
        applicationRegistry.registerApplication( bundle );

        assertThatThrownBy( () -> this.service.startApplication( applicationKey ) ).isInstanceOf( ApplicationBundleException.class )
            .hasMessage( "Application app1 is not permitted on this instance" );
        assertNotEquals( Bundle.ACTIVE, bundle.getState() );

        verify( this.repoService, never() ).updateStartedState( any(), Mockito.anyBoolean() );
        verifyNoEvents( ApplicationClusterEvents.start( applicationKey ) );
    }

    @Test
    void stop_application_excluded_by_filter_stops_it_cluster_wide()
        throws Exception
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        final Bundle bundle = deployAppBundle( "app1" );
        applicationRegistry.registerApplication( bundle );
        bundle.start();
        final PropertyTree data = bundleNodeData();
        data.setBoolean( ApplicationPropertyNames.STARTED, true );
        stubApplicationNode( applicationNode( "app1", data ) );
        doAnswer( invocation -> {
            data.setBoolean( ApplicationPropertyNames.STARTED, invocation.getArgument( 1 ) );
            return null;
        } ).when( this.repoService ).updateStartedState( eq( applicationKey ), anyBoolean() );

        // started before the filter excluded it: stopped cluster-wide from this node, and not started here again
        when( appFilterService.accept( applicationKey ) ).thenReturn( false );
        assertTrue( this.service.getInstalledApplication( applicationKey ).isStarted() );
        final List<Boolean> startedWhenStoppedEventPublished = new ArrayList<>();
        doAnswer( invocation -> {
            if ( new ApplicationEventMatcher( ApplicationEvents.stopped( applicationKey ) ).matches( invocation.getArgument( 0 ) ) )
            {
                startedWhenStoppedEventPublished.add( this.service.getInstalledApplication( applicationKey ).isStarted() );
            }
            return null;
        } ).when( this.eventPublisher ).publish( any() );

        this.service.stopApplication( applicationKey );

        assertNotEquals( Bundle.ACTIVE, bundle.getState() );
        assertFalse( this.service.getInstalledApplication( applicationKey ).isStarted() );
        assertEquals( List.of( false ), startedWhenStoppedEventPublished );
        verify( this.repoService ).updateStartedState( applicationKey, false );
        verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationClusterEvents.stop( applicationKey ) ) ) );
        assertThatThrownBy( () -> this.service.startApplication( applicationKey ) ).isInstanceOf( ApplicationBundleException.class );
    }

    @Test
    void start_event_for_application_excluded_by_filter_is_ignored()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        when( appFilterService.accept( applicationKey ) ).thenReturn( false );
        final Bundle bundle = deployAppBundle( "app1" );
        applicationRegistry.registerApplication( bundle );

        // started on the other cluster nodes, kept stopped here
        this.service.onEvent( remote( ApplicationClusterEvents.start( applicationKey ) ) );
        assertNotEquals( Bundle.ACTIVE, bundle.getState() );
        verify( this.eventPublisher, never() ).publish( argThat( new ApplicationEventMatcher( ApplicationEvents.started( applicationKey ) ) ) );

        this.service.onEvent( remote( ApplicationClusterEvents.stop( applicationKey ) ) );
        assertNotEquals( Bundle.ACTIVE, bundle.getState() );
        verify( this.eventPublisher, never() ).publish(
            argThat( new ApplicationEventMatcher( ApplicationEvents.stopped( applicationKey ) ) ) );
    }

    @Test
    void state_event_for_application_excluded_by_filter_reports_the_cluster_state()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        when( appFilterService.accept( applicationKey ) ).thenReturn( false );
        final Bundle bundle = deployAppBundle( "app1" );
        applicationRegistry.registerApplication( bundle );

        this.service.onEvent( remote( ApplicationClusterEvents.started( applicationKey ) ) );
        verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationEvents.started( applicationKey ) ) ) );
        assertNotEquals( Bundle.ACTIVE, bundle.getState() );

        this.service.onEvent( remote( ApplicationClusterEvents.stopped( applicationKey ) ) );
        verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationEvents.stopped( applicationKey ) ) ) );
    }

    @Test
    void state_event_for_application_on_this_node_is_ignored()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        final Bundle bundle = deployAppBundle( "app1" );
        applicationRegistry.registerApplication( bundle );

        this.service.onEvent( remote( ApplicationClusterEvents.started( applicationKey ) ) );
        this.service.onEvent( remote( ApplicationClusterEvents.stopped( applicationKey ) ) );

        verify( this.eventPublisher, never() ).publish( any() );
    }

    @Test
    void start_and_stop_system_application_excluded_by_filter()
        throws Exception
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "systemapp" );
        when( appFilterService.accept( applicationKey ) ).thenReturn( false );

        // a system application is provisioned by the launcher, the filter governs the global applications only
        final Bundle bundle = deploy( "systemapp", newBundle( "systemapp", true ).setHeader( "X-Bundle-Type", "system" ) );
        applicationRegistry.registerApplication( bundle );
        bundle.start();

        assertDoesNotThrow( () -> this.service.startApplication( applicationKey ) );
        assertThatThrownBy( () -> this.service.stopApplication( applicationKey ) ).isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "system application" );
        assertEquals( Bundle.ACTIVE, bundle.getState() );
    }

    @Test
    void start_and_stop_local_application_excluded_by_filter()
    {
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );
        when( appFilterService.accept( applicationKey ) ).thenReturn( false );

        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( bundleName ).build();
        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        // the filter governs the global applications: a local application is deployed on this cluster node whatever it says
        this.service.installLocalApplication( createBundleSource( bundleName ) );

        assertDoesNotThrow( () -> this.service.stopApplication( applicationKey ) );
        assertDoesNotThrow( () -> this.service.startApplication( applicationKey ) );
        assertTrue( this.service.getInstalledApplication( applicationKey ).isStarted() );
    }

    @Test
    void get_prefers_the_installed_application_over_the_persisted_node()
    {
        final Bundle bundle = deployAppBundle( "app1" );
        applicationRegistry.registerApplication( bundle );

        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( applicationNode( "app1", bundleNodeData() ) );

        assertSame( applicationRegistry.get( applicationKey ), this.service.get( applicationKey ) );
    }

    @Test
    void start_and_stop_persisted_only_application_throw()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( applicationNode( "app1", persistedNodeData() ) );

        // nothing to start or stop without a bundle: a codeless application is always started
        assertThatThrownBy( () -> this.service.startApplication( applicationKey ) ).isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "codeless application" );
        assertThatThrownBy( () -> this.service.stopApplication( applicationKey ) ).isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "codeless application" );

        verify( this.repoService, never() ).updateStartedState( any(), Mockito.anyBoolean() );
        verifyNoEvents( ApplicationClusterEvents.start( applicationKey ) );
        verifyNoEvents( ApplicationClusterEvents.stop( applicationKey ) );
    }

    @Test
    void start_and_stop_events_for_persisted_only_application_are_ignored()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );

        // nothing in the registry of this cluster node, and nothing to throw about
        this.service.onEvent( remote( ApplicationClusterEvents.start( applicationKey ) ) );
        this.service.onEvent( remote( ApplicationClusterEvents.stop( applicationKey ) ) );
        this.service.onEvent( remote( ApplicationClusterEvents.started( applicationKey ) ) );

        verify( this.eventPublisher, never() ).publish( any() );
    }

    @Test
    void uninstall_persisted_only_application_deletes_its_nodes()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( applicationNode( "app1", persistedNodeData() ) );

        this.service.uninstallApplication( UninstallApplicationParams.create().key( applicationKey ).force( true ).build() );

        verify( this.repoService ).deleteApplicationNode( applicationKey );
        verify( this.eventPublisher, times( 1 ) ).publish(
            argThat( new ApplicationEventMatcher( ApplicationClusterEvents.uninstall( applicationKey ) ) ) );
        verify( this.eventPublisher, times( 1 ) ).publish(
            argThat( new ApplicationEventMatcher( ApplicationClusterEvents.uninstalled( applicationKey ) ) ) );
        // the events the listeners of the application list react to, here and on the other cluster nodes, are published after
        // the nodes are deleted
        final InOrder inOrder = Mockito.inOrder( this.repoService, this.eventPublisher );
        inOrder.verify( this.repoService ).deleteApplicationNode( applicationKey );
        inOrder.verify( this.eventPublisher )
            .publish( argThat( new ApplicationEventMatcher( ApplicationClusterEvents.uninstall( applicationKey ) ) ) );
        inOrder.verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationEvents.uninstalled( applicationKey ) ) ) );
    }

    @Test
    void uninstall_codeless_application_requires_force()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( applicationNode( "app1", persistedNodeData() ) );

        assertThatThrownBy( () -> this.service.uninstallApplication( UninstallApplicationParams.create().key( applicationKey ).build() ) )
            .isInstanceOf( ApplicationConflictException.class )
            .hasMessage( "Cannot uninstall codeless application app1 without force: its descriptor and schema are removed along with it" )
            .extracting( e -> ( (ApplicationConflictException) e ).getKey() ).isEqualTo( applicationKey );

        verify( this.repoService, never() ).deleteApplicationNode( any() );
        verify( this.eventPublisher, never() ).publish( any() );
    }

    @Test
    void uninstall_bundle_application_takes_no_force()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        applicationRegistry.registerApplication( deployAppBundle( "app1" ) );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( applicationNode( "app1", bundleNodeData() ) );

        this.service.uninstallApplication( UninstallApplicationParams.create().key( applicationKey ).build() );

        assertNull( applicationRegistry.get( applicationKey ) );
        verify( this.repoService ).deleteApplicationNode( applicationKey );
    }

    @Test
    void uninstall_bundle_application_with_a_modified_schema_requires_force()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        applicationRegistry.registerApplication( deployAppBundle( "app1" ) );
        final PropertyTree data = bundleNodeData();
        data.setLong( ApplicationPropertyNames.SCHEMA_REVISION, 1L );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( applicationNode( "app1", data ) );

        assertThatThrownBy( () -> this.service.uninstallApplication( UninstallApplicationParams.create().key( applicationKey ).build() ) )
            .isInstanceOf( ApplicationConflictException.class )
            .hasMessage( "Cannot uninstall application app1 without force: its schema was modified after it was installed, " +
                             "the modifications are lost" );

        assertNotNull( applicationRegistry.get( applicationKey ) );
        verify( this.repoService, never() ).deleteApplicationNode( any() );
        verify( this.eventPublisher, never() ).publish( any() );

        this.service.uninstallApplication( UninstallApplicationParams.create().key( applicationKey ).force( true ).build() );

        assertNull( applicationRegistry.get( applicationKey ) );
        verify( this.repoService ).deleteApplicationNode( applicationKey );
    }

    @Test
    void uninstall_codeless_application_requires_force_while_this_node_still_holds_the_bundle_it_replaced()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        applicationRegistry.registerApplication( deployAppBundle( "app1" ) );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( applicationNode( "app1", persistedNodeData() ) );

        assertThatThrownBy( () -> this.service.uninstallApplication( UninstallApplicationParams.create().key( applicationKey ).build() ) )
            .isInstanceOf( ApplicationConflictException.class )
            .hasMessage( "Cannot uninstall codeless application app1 without force: its descriptor and schema are removed along with it" );

        assertNotNull( applicationRegistry.get( applicationKey ) );
        verify( this.repoService, never() ).deleteApplicationNode( any() );
        verify( this.eventPublisher, never() ).publish( any() );

        this.service.uninstallApplication( UninstallApplicationParams.create().key( applicationKey ).force( true ).build() );

        assertNull( applicationRegistry.get( applicationKey ) );
        verify( this.repoService ).deleteApplicationNode( applicationKey );
    }

    @Test
    void install_global_over_a_codeless_application_requires_force()
    {
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( applicationNode( bundleName, persistedNodeData() ) );

        final ByteSource byteSource = createBundleSource( bundleName );
        assertThatThrownBy(
            () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).build() ) )
            .isInstanceOf( ApplicationConflictException.class )
            .hasMessage( "Cannot install over codeless application my.bundle without force: its descriptor and schema are replaced" );

        // nothing is written, nobody is told
        verify( this.repoService, never() ).upsertApplicationNode( any(), any() );
        verify( this.repoService, never() ).persistApplicationSchema( any(), any() );
        verify( this.eventPublisher, never() ).publish( any() );

        // forced, the bundle replaces the codeless application
        mockRepoCreateNode( applicationNode( bundleName, bundleNodeData() ) );
        final Application application = this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).force( true ).build() );

        assertNotNull( application.getClassLoader() );
        assertTrue( application.isOnThisNode() );
        assertNotNull( applicationRegistry.get( applicationKey ) );
        verify( this.repoService ).upsertApplicationNode( any(), any() );
    }

    @Test
    void install_global_over_a_bundle_application_with_a_modified_schema_requires_force()
    {
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );
        final PropertyTree data = bundleNodeData();
        data.setLong( ApplicationPropertyNames.SCHEMA_REVISION, 2L );
        final Node node = applicationNode( bundleName, data );
        mockRepoGetNode( node, bundleName );
        mockRepoCreateNode( node );

        final ByteSource byteSource = createBundleSource( bundleName );
        assertThatThrownBy(
            () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).build() ) )
            .isInstanceOf( ApplicationConflictException.class )
            .hasMessage( "Cannot install over application my.bundle without force: its schema was modified after it was installed, " +
                             "the modifications are lost" );
        verify( this.repoService, never() ).upsertApplicationNode( any(), any() );

        assertNotNull( this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).force( true ).build() ) );
        assertNotNull( applicationRegistry.get( applicationKey ) );
    }

    @Test
    void install_global_over_a_bundle_application_with_the_schema_as_shipped_takes_no_force()
    {
        final String bundleName = "my.bundle";
        final PropertyTree data = bundleNodeData();
        data.setLong( ApplicationPropertyNames.SCHEMA_REVISION, 0L );
        final Node node = applicationNode( bundleName, data );
        mockRepoGetNode( node, bundleName );
        mockRepoCreateNode( node );

        assertNotNull( this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createBundleSource( bundleName ) ).build() ) );
        verify( this.repoService ).upsertApplicationNode( any(), any() );
    }

    @Test
    void uninstall_event_for_persisted_only_application_publishes_the_local_event_only()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );

        // nothing in the registry of this cluster node, and nothing to throw about: the application leaves the list all the same
        this.service.onEvent( remote( ApplicationClusterEvents.uninstall( applicationKey ) ) );

        verify( this.eventPublisher, times( 1 ) ).publish( argThat( new ApplicationEventMatcher( ApplicationEvents.uninstalled( applicationKey ) ) ) );
        verify( this.eventPublisher, times( 1 ) ).publish( any() );
    }

    // the event as received from another node of the cluster
    private static Event remote( final Event event )
    {
        return Event.create( event ).localOrigin( false ).build();
    }

    // the node the application factory reads the cluster state and the times of the application from
    private void stubApplicationNode( final Node node )
    {
        final NodePath path = ApplicationRepoServiceImpl.applicationNodePath( ApplicationKey.from( node.name().toString() ) );
        when( applicationFactoryService.nodeService().getByPath( path ) ).thenReturn( node );
    }

    private static Node applicationNode( final String name, final PropertyTree data )
    {
        return Node.create()
            .id( NodeId.from( name + "-node" ) )
            .name( name )
            .parentPath( ApplicationRepoServiceImpl.APPLICATIONS_ROOT )
            .data( data )
            .timestamp( Instant.parse( "2026-10-12T12:00:00Z" ) )
            .build();
    }

    // the node of an application created through the descriptor service: no bundle
    @Test
    void persisted_only_application_reads_its_versions_from_the_persisted_descriptor()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        final PropertyTree data = persistedNodeData();
        data.setString( SchemaNodePropertyNames.DESCRIPTOR,
                        "kind: \"Application\"\nversion: \"1.2.3\"\nminSystemVersion: \"8.0.0\"\nmaxSystemVersion: \"9.0.0\"\n" );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( applicationNode( "app1", data ) );

        final Application result = this.service.get( applicationKey );
        assertInstanceOf( PersistedApplication.class, result );
        assertEquals( "1.2.3", result.getVersion().toString() );
        assertEquals( "8.0.0", result.getMinSystemVersion() );
        assertEquals( "9.0.0", result.getMaxSystemVersion() );
        assertEquals( "[8.0.0,9.0.0)", result.getSystemVersion() );

        // a minimum alone leaves the range open
        data.setString( SchemaNodePropertyNames.DESCRIPTOR, "kind: \"Application\"\nminSystemVersion: \"8.0.0\"\n" );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( applicationNode( "app1", data ) );
        final Application minOnly = this.service.get( applicationKey );
        assertEquals( Version.emptyVersion, minOnly.getVersion() );
        assertEquals( "8.0.0", minOnly.getMinSystemVersion() );
        assertNull( minOnly.getMaxSystemVersion() );

        // a descriptor declaring none has none
        data.setString( SchemaNodePropertyNames.DESCRIPTOR, "kind: \"Application\"\n" );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( applicationNode( "app1", data ) );
        final Application none = this.service.get( applicationKey );
        assertEquals( Version.emptyVersion, none.getVersion() );
        assertNull( none.getSystemVersion() );
        assertNull( none.getMinSystemVersion() );
        assertNull( none.getMaxSystemVersion() );
    }

    // the repo service is mocked, nothing is persisted for a global application to read its version from: its bundle tells
    private static String bundleVersion( final Application application )
    {
        return ( (ApplicationAdaptor) application ).getBundle().getVersion().toString();
    }

    private static PropertyTree persistedNodeData()
    {
        final PropertyTree data = new PropertyTree();
        data.setInstant( ApplicationPropertyNames.INSTALLED_TIME, Instant.parse( "2026-10-12T10:00:00Z" ) );
        data.setInstant( ApplicationPropertyNames.MODIFIED_TIME, Instant.parse( "2026-10-13T10:00:00Z" ) );
        data.setString( SchemaNodePropertyNames.DESCRIPTOR, "kind: \"Application\"\n" );
        return data;
    }

    @Test
    void start_application()
    {
        final Bundle bundle = deployAppBundle( "app1" );

        applicationRegistry.registerApplication( bundle );

        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );

        assertEquals( Bundle.INSTALLED, bundle.getState() );
        this.service.startApplication( applicationKey );
        assertEquals( Bundle.ACTIVE, bundle.getState() );

        verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationEvents.started( applicationKey ) ) ) );

        verify( this.eventPublisher, times( 1 ) ).publish(
            argThat( new ApplicationEventMatcher( ApplicationClusterEvents.start( applicationKey ) ) ) );
        verify( this.eventPublisher, times( 1 ) ).publish(
            argThat( new ApplicationEventMatcher( ApplicationClusterEvents.started( applicationKey ) ) ) );
    }

    @Test
    void start_missing_application()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );

        assertThrows( ApplicationNotFoundException.class, () -> this.service.startApplication( applicationKey ) );
    }

    @Test
    void start_system_application_ignored()
        throws Exception
    {
        final Bundle bundle = deploySystemAppBundle( "systemApp" );

        applicationRegistry.registerApplication( bundle );

        bundle.start();

        assertEquals( Bundle.ACTIVE, bundle.getState() );
        final ApplicationKey applicationKey = ApplicationKey.from( "systemApp" );
        this.service.startApplication( applicationKey );
        assertEquals( Bundle.ACTIVE, bundle.getState() );
    }

    @Test
    void start_app_atleast_version()
    {
        // At a time of writing Felix version is 6.0.1. All greater versions should work as well.
        final Bundle bundle = deployAppBundle( "app1", VersionRange.valueOf( "6.0" ) );

        applicationRegistry.registerApplication( bundle );

        assertEquals( Bundle.INSTALLED, bundle.getState() );
        this.service.startApplication( ApplicationKey.from( "app1" ) );
        assertEquals( Bundle.ACTIVE, bundle.getState() );
    }

    @Test
    void start_app_version_range()
    {
        // At a time of writing Felix version is 6.0.1. Range covers all future versions as well.
        final Bundle bundle = deployAppBundle( "app1", VersionRange.valueOf( "(6.0,9999.0]" ) );

        applicationRegistry.registerApplication( bundle );

        assertEquals( Bundle.INSTALLED, bundle.getState() );
        this.service.startApplication( ApplicationKey.from( "app1" ) );
        assertEquals( Bundle.ACTIVE, bundle.getState() );
    }

    @Test
    void start_app_invalid_version_range()
    {
        // Version upper bound is too low for current and future Felix version (at a time of writing 6.0.1)
        final Bundle bundle = deployAppBundle( "app1", VersionRange.valueOf( "[5.1,5.2)" ) );

        applicationRegistry.registerApplication( bundle );

        assertEquals( Bundle.INSTALLED, bundle.getState() );
        assertThrows( ApplicationInvalidVersionException.class, () -> this.service.startApplication( ApplicationKey.from( "app1" ) ) );
    }

    @Test
    void start_ex()
    {
        // There is no version 0.0 of Felix.
        final Bundle bundle = deployAppBundle( "app1", VersionRange.valueOf( "[0.0,0.0]" ) );

        applicationRegistry.registerApplication( bundle );

        assertEquals( Bundle.INSTALLED, bundle.getState() );
        assertThrows( ApplicationInvalidVersionException.class, () -> this.service.startApplication( ApplicationKey.from( "app1" ) ) );
    }

    @Test
    void stop_application()
        throws Exception
    {
        final Bundle bundle = deployAppBundle( "app1" );

        applicationRegistry.registerApplication( bundle );

        bundle.start();

        assertEquals( Bundle.ACTIVE, bundle.getState() );
        final ApplicationKey applicationKey = ApplicationKey.from( "app1" );
        this.service.stopApplication( applicationKey );
        assertEquals( Bundle.RESOLVED, bundle.getState() );

        verify( this.eventPublisher, times( 1 ) ).publish(
            argThat( new ApplicationEventMatcher( ApplicationClusterEvents.stop( applicationKey ) ) ) );
        verify( this.eventPublisher, times( 1 ) ).publish(
            argThat( new ApplicationEventMatcher( ApplicationClusterEvents.stopped( applicationKey ) ) ) );
    }

    @Test
    void stopApplication_systemApp_throws()
        throws Exception
    {
        final Bundle bundle = deploySystemAppBundle( "systemApp" );

        applicationRegistry.registerApplication( bundle );

        bundle.start();

        assertEquals( Bundle.ACTIVE, bundle.getState() );
        final ApplicationKey applicationKey = ApplicationKey.from( "systemApp" );

        assertThatThrownBy( () -> this.service.stopApplication( applicationKey ) ).isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "system application" );

        assertEquals( Bundle.ACTIVE, bundle.getState() );
    }

    // an application installed from a bundle is never codeless, whatever schema the bundle ships
    @Test
    void stopApplication_bundle_with_cms_descriptor_stops()
        throws Exception
    {
        final Bundle bundle = deploy( "schemaApp",
                                      buildWithoutBnd( newBundle( "schemaApp", true ).addResource( "cms/cms.yaml", stream( CMS_DESCRIPTOR ) ) ) );

        applicationRegistry.registerApplication( bundle );

        bundle.start();

        this.service.stopApplication( ApplicationKey.from( "schemaApp" ) );

        assertEquals( Bundle.RESOLVED, bundle.getState() );
    }

    @Test
    void install_stored_bundle_with_cms_descriptor_keeps_its_stored_state()
    {
        final String bundleName = "schemaApp";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );

        // stored as stopped: an application installed from a bundle stays so, whatever schema the bundle ships
        final PropertyTree data = bundleNodeData();
        data.setBoolean( ApplicationPropertyNames.STARTED, false );
        final Node node = Node.create()
            .id( NodeId.from( "mynodeid3" ) )
            .name( bundleName )
            .parentPath( ApplicationRepoServiceImpl.APPLICATIONS_ROOT )
            .data( data )
            .build();

        when( this.repoService.getApplications() ).thenReturn( Nodes.from( node ) );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( node );
        when( this.repoService.getApplicationSource( node.id() ) ).thenReturn(
            wrap( buildWithoutBnd( newBundle( bundleName, true ).addResource( "cms/cms.yaml", stream( CMS_DESCRIPTOR ) ) ) ) );

        this.service.installAllStoredApplications();

        final Application application = this.service.getInstalledApplication( applicationKey );
        assertNotNull( application );
        assertNotNull( application.getClassLoader() );
        assertFalse( application.isStarted() );
    }

    @Test
    void install_global_codeless_jar_persists_nodes_without_bundle()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "my.codeless" );
        mockRepoGetNodeAfterInstall( applicationNode( "my.codeless", persistedNodeData() ), "my.codeless" );

        final Application application = this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( codelessJar( CODELESS_DESCRIPTOR, "1.2.3" ) ).build() );

        assertInstanceOf( PersistedApplication.class, application );
        assertEquals( applicationKey, application.getKey() );
        assertNull( application.getClassLoader() );
        assertTrue( application.isStarted() );
        assertNull( applicationRegistry.get( applicationKey ) );

        verify( this.repoService ).upsertApplicationNode( argThat( info -> info.codeless && "1.2.3".equals( info.version ) ), any() );
        verify( this.repoService ).persistApplicationSchema( eq( applicationKey ), argThat(
            resources -> resources.size() == 3 && resources.containsKey( "enonic.yaml" ) && resources.containsKey( "cms/cms.yaml" ) &&
                CONTENT_TYPE.equals( readResource( resources, "cms/content-types/mytype.yaml" ) ) ) );

        final InOrder inOrder = Mockito.inOrder( this.repoService, this.eventPublisher );
        inOrder.verify( this.repoService ).upsertApplicationNode( any(), any() );
        inOrder.verify( this.repoService ).persistApplicationSchema( eq( applicationKey ), any() );
        inOrder.verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationClusterEvents.install( applicationKey ) ) ) );
        inOrder.verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationEvents.installed( applicationKey ) ) ) );
        inOrder.verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationClusterEvents.installed( applicationKey ) ) ) );
        verifyStartedEvent( applicationKey, never() );
        verify( this.repoService, never() ).updateStartedState( any(), Mockito.anyBoolean() );
    }

    @Test
    void install_global_codeless_jar_over_a_bundle_uninstalls_the_bundle()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "my.codeless" );
        applicationRegistry.registerApplication( deployAppBundle( "my.codeless" ) );
        assertNotNull( applicationRegistry.get( applicationKey ) );
        mockRepoGetNodeAfterInstall( applicationNode( "my.codeless", persistedNodeData() ), "my.codeless" );

        final Application application = this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( codelessJar( CODELESS_DESCRIPTOR, "1.2.3" ) ).build() );

        assertNull( application.getClassLoader() );
        assertNull( applicationRegistry.get( applicationKey ) );
        assertNull( this.service.getInstalledApplication( applicationKey ).getClassLoader() );
        verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationEvents.uninstalled( applicationKey ) ) ) );
        verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationEvents.installed( applicationKey ) ) ) );
    }

    @Test
    void install_event_for_a_codeless_application_uninstalls_the_bundle_of_this_node()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "my.codeless" );
        applicationRegistry.registerApplication( deployAppBundle( "my.codeless" ) );
        mockRepoGetNode( applicationNode( "my.codeless", persistedNodeData() ), "my.codeless" );

        this.service.onEvent( remote( ApplicationClusterEvents.install( applicationKey ) ) );

        assertNull( applicationRegistry.get( applicationKey ) );
        verify( this.repoService, never() ).getApplicationSource( any() );
        verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationEvents.uninstalled( applicationKey ) ) ) );
        verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationEvents.installed( applicationKey ) ) ) );
    }

    @Test
    void install_global_codeless_jar_rejects_a_system_version_out_of_range()
    {
        final ByteSource source = codelessJar( "kind: \"Application\"\nname: \"my.codeless\"\nversion: \"1.2.3\"\nminSystemVersion: \"99.0.0\"\n", "1.2.3" );

        assertThrows( ApplicationInvalidVersionException.class, () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( source ).build() ) );

        verify( this.repoService, never() ).upsertApplicationNode( any(), any() );
        verify( this.repoService, never() ).persistApplicationSchema( any(), any() );
        verify( this.eventPublisher, never() ).publish( any() );
    }

    @Test
    void install_global_codeless_jar_over_a_codeless_application_requires_force()
    {
        mockRepoGetNode( applicationNode( "my.codeless", persistedNodeData() ), "my.codeless" );

        final ByteSource source = codelessJar( CODELESS_DESCRIPTOR, "1.2.3" );
        assertThatThrownBy(
            () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( source ).build() ) )
            .isInstanceOf( ApplicationConflictException.class )
            .hasMessage( "Cannot install over codeless application my.codeless without force: its descriptor and schema are replaced" );

        verify( this.repoService, never() ).upsertApplicationNode( any(), any() );
        verify( this.repoService, never() ).persistApplicationSchema( any(), any() );
        verify( this.eventPublisher, never() ).publish( any() );

        assertNull( this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( source ).force( true ).build() ).getClassLoader() );
        verify( this.repoService ).persistApplicationSchema( eq( ApplicationKey.from( "my.codeless" ) ), any() );
    }

    @Test
    void install_local_codeless_jar_is_refused()
    {
        final ByteSource source = codelessJar( CODELESS_DESCRIPTOR, "1.2.3" );

        assertThatThrownBy( () -> this.service.installLocalApplication( source ) ).isInstanceOf( ApplicationBundleException.class )
            .hasMessage( "Cannot install codeless application my.codeless locally: it has no bundle" );

        assertNull( applicationRegistry.get( ApplicationKey.from( "my.codeless" ) ) );
        assertFalse( this.service.isLocalApplication( ApplicationKey.from( "my.codeless" ) ) );
    }

    @Test
    void install_global()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();

        final String bundleName = "my.bundle";

        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        final ByteSource byteSource = createBundleSource( bundleName );

        final Application application = this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).build() );

        assertNotNull( application );
        assertEquals( bundleName, application.getKey().getName() );
        assertFalse( this.service.isLocalApplication( application.getKey() ) );
        assertEquals( application, this.service.getInstalledApplication( application.getKey() ) );

        verifyInstallEvents( ApplicationKey.from( "my.bundle" ), node.id(), times( 1 ) );
        verifyInstalledEvents( ApplicationKey.from( "my.bundle" ), node.id(), times( 1 ) );
        verifyStartedEvent( application.getKey(), times( 1 ) );
    }

    @Test
    void install_global_with_cms_descriptor_persists_schema()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );

        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        final ByteSource byteSource = createSchemaBundleSource( bundleName );

        final Application application = this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).build() );

        assertNotNull( application );
        assertFalse( this.service.isLocalApplication( applicationKey ) );

        verify( this.repoService ).persistApplicationSchema( eq( applicationKey ), argThat(
            resources -> resources.size() == 7 && APP_DESCRIPTOR_WITH_VERSION.equals( readResource( resources, "enonic.yaml" ) ) &&
                "<svg>app</svg>".equals( readResource( resources, "enonic.svg" ) ) &&
                CMS_DESCRIPTOR.equals( readResource( resources, "cms/cms.yaml" ) ) &&
                CONTENT_TYPE.equals( readResource( resources, "cms/content-types/mytype.yaml" ) ) &&
                "<svg/>".equals( readResource( resources, "cms/content-types/mytype.svg" ) ) &&
                MACRO.equals( readResource( resources, "cms/macros/mymacro.yaml" ) ) &&
                "phrases".equals( readResource( resources, "cms/i18n/phrases/phrases_en.properties" ) ) ) );

        // the schema is persisted before the bundle is installed (install event published, bundle tracked)
        final InOrder inOrder = Mockito.inOrder( this.repoService, this.eventPublisher );
        inOrder.verify( this.repoService ).upsertApplicationNode( any(), any() );
        inOrder.verify( this.repoService ).persistApplicationSchema( eq( applicationKey ), any() );
        inOrder.verify( this.eventPublisher ).publish( argThat( new ApplicationEventMatcher( ApplicationClusterEvents.install( applicationKey ) ) ) );
    }

    @Test
    void install_global_ignores_controllers_without_descriptor()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );

        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( wrap( newBundle( bundleName, true )
                                                         .addResource( "cms/cms.yaml", stream( CMS_DESCRIPTOR ) )
                                                         .addResource( "cms/parts/mypart/mypart.js", stream( "controller" ) )
                                                         .addResource( "cms/pages/mypage/mypage.js", stream( "controller" ) )
                                                         .addResource( "cms/macros/mymacro/mymacro.js", stream( "controller" ) )
                                                         .addResource( "cms/macros/mymacro/mymacro.yaml", stream( MACRO ) )
                                                         .addResource( "cms/layouts/mylayout/mylayout.js", stream( "controller" ) )
                                                         .build() ) ).build() );

        // a controller declares nothing: only the components with a descriptor are persisted
        verify( this.repoService ).persistApplicationSchema( eq( applicationKey ), argThat(
            resources -> resources.size() == 3 && APP_DESCRIPTOR_WITH_VERSION.equals( readResource( resources, "enonic.yaml" ) ) &&
                CMS_DESCRIPTOR.equals( readResource( resources, "cms/cms.yaml" ) ) &&
                MACRO.equals( readResource( resources, "cms/macros/mymacro.yaml" ) ) ) );
    }

    @Test
    void install_global_without_cms_descriptor_persists_descriptor_and_icon_only()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );

        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        // no cms/cms.yaml: the bundle does not own a schema, its descriptor and icon are persisted all the same (and whatever
        // an earlier version persisted is replaced by them) while anything below cms/ stays in the bundle
        this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( wrap( newBundle( bundleName, true )
                                                         .addResource( "enonic.yaml", stream( "kind: \"Application\"\n" ) )
                                                         .addResource( "enonic.svg", stream( "<svg>app</svg>" ) )
                                                         .addResource( "cms/content-types/mytype/mytype.yaml", stream( CONTENT_TYPE ) )
                                                         .addResource( "lib/util.js", stream( "library" ) )
                                                         .addResource( "assets/app.js", stream( "asset" ) )
                                                         .build() ) ).build() );

        verify( this.repoService ).persistApplicationSchema( eq( applicationKey ), argThat(
            resources -> resources.size() == 2 && APP_DESCRIPTOR_WITH_VERSION.equals( readResource( resources, "enonic.yaml" ) ) &&
                "<svg>app</svg>".equals( readResource( resources, "enonic.svg" ) ) ) );
    }

    @Test
    void install_global_declares_the_versions_of_the_manifest_in_the_descriptor()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );

        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        // the descriptor declares neither a version nor a system version range: both are taken from the manifest
        this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( wrap( newBundle( bundleName, true, "2.3.4" )
                                                         .setHeader( ApplicationManifestConstants.X_SYSTEM_VERSION, "[5.0,99)" )
                                                         .addResource( "enonic.yaml", stream( "kind: \"Application\"\ntitle: \"My app\"\n" ) )
                                                         .build() ) ).build() );

        verify( this.repoService ).persistApplicationSchema( eq( applicationKey ), argThat( resources -> (
            "kind: \"Application\"\nname: \"my.bundle\"\nversion: \"2.3.4\"\nminSystemVersion: \"5.0.0\"\n" +
                "maxSystemVersion: \"99.0.0\"\ntitle: \"My app\"\n" ).equals( readResource( resources, "enonic.yaml" ) ) ) );
    }

    @Test
    void install_global_leaves_out_a_manifest_bound_the_descriptor_cannot_declare()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );

        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        // the maximum of the manifest is inclusive, the one of the descriptor is not: the descriptor declares the minimum alone
        this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( wrap( newBundle( bundleName, true, "2.3.4" )
                                                         .setHeader( ApplicationManifestConstants.X_SYSTEM_VERSION, "[5.0,8.1]" )
                                                         .build() ) ).build() );

        verify( this.repoService ).persistApplicationSchema( eq( applicationKey ), argThat(
            resources -> "kind: \"Application\"\nname: \"my.bundle\"\nversion: \"2.3.4\"\nminSystemVersion: \"5.0.0\"\n".equals(
                readResource( resources, "enonic.yaml" ) ) ) );
    }

    @Test
    void install_global_declares_the_version_of_the_manifest_as_a_semantic_version()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );

        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        // the qualifier of the bundle version is the pre-release of the semantic version
        this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( wrap( newBundle( bundleName, true, "2.3.4.SNAPSHOT" ).build() ) ).build() );

        verify( this.repoService ).persistApplicationSchema( eq( applicationKey ), argThat(
            resources -> "kind: \"Application\"\nname: \"my.bundle\"\nversion: \"2.3.4-SNAPSHOT\"\n".equals(
                readResource( resources, "enonic.yaml" ) ) ) );
    }

    @Test
    void install_global_accepts_a_semantic_version_matching_the_bundle_version()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );

        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        final String descriptor = "kind: \"Application\"\nname: \"my.bundle\"\nversion: \"2.3.4-SNAPSHOT\"\n";
        this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( wrap( newBundle( bundleName, true, "2.3.4.SNAPSHOT" ).addResource( "enonic.yaml", stream( descriptor ) ).build() ) ).build() );

        verify( this.repoService ).persistApplicationSchema( eq( applicationKey ), argThat(
            resources -> descriptor.equals( readResource( resources, "enonic.yaml" ) ) ) );
    }

    @Test
    void install_global_keeps_the_versions_the_descriptor_declares()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );

        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        // the same version as the manifest, and a range of its own declared by one end: nothing to complete
        final String descriptor = "kind: \"Application\"\nname: \"my.bundle\"\nversion: \"2.3.4\"\nminSystemVersion: \"5.0.0\"\n";
        this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( wrap( newBundle( bundleName, true, "2.3.4" )
                                                         .setHeader( ApplicationManifestConstants.X_SYSTEM_VERSION, "[5.0,99)" )
                                                         .addResource( "enonic.yaml", stream( descriptor ) )
                                                         .build() ) ).build() );

        verify( this.repoService ).persistApplicationSchema( eq( applicationKey ), argThat(
            resources -> descriptor.equals( readResource( resources, "enonic.yaml" ) ) ) );
    }

    @Test
    void install_global_rejects_versions_differing_between_descriptor_and_manifest()
    {
        final String bundleName = "my.bundle";

        // the manifest declares 2.3.4 and [5.0,99)
        for ( final String versions : List.of( "version: \"2.3.5\"\n", "minSystemVersion: \"6.0.0\"\n", "maxSystemVersion: \"98.0.0\"\n" ) )
        {
            final ByteSource source = wrap( newBundle( bundleName, true, "2.3.4" )
                                                .setHeader( ApplicationManifestConstants.X_SYSTEM_VERSION, "[5.0,99)" )
                                                .addResource( "enonic.yaml", stream( "kind: \"Application\"\n" + versions ) )
                                                .build() );

            assertThatThrownBy(
                () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( source ).build() ) )
                .isInstanceOf( ApplicationInstallException.class )
                .hasMessageStartingWith( "Application [my.bundle] declares " )
                .hasMessageContaining( "in its manifest" );
        }

        // nothing is written for a rejected application
        verify( this.repoService, never() ).upsertApplicationNode( any(), any() );
        verify( this.repoService, never() ).persistApplicationSchema( any(), any() );
    }

    @Test
    void install_global_without_any_schema_resource_persists_nothing_but_replaces_the_old()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();
        final String bundleName = "my.bundle";

        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( wrap( newBundle( bundleName, true ).addResource( "lib/util.js", stream( "library" ) ).build() ) ).build() );

        // nothing but the descriptor declaring the version of the manifest: the repo service removes what an earlier version persisted
        verify( this.repoService ).persistApplicationSchema( eq( ApplicationKey.from( bundleName ) ), argThat(
            resources -> resources.size() == 1 && APP_DESCRIPTOR_WITH_VERSION.equals( readResource( resources, "enonic.yaml" ) ) ) );
    }

    @Test
    void install_stored_application_without_bundle_is_skipped()
    {
        // an application node holding nothing but a persisted descriptor (created through the descriptor service): no bundle to install
        final Node descriptorOnly = Node.create()
            .id( NodeId.from( "descriptor-only" ) )
            .name( "my.descriptor" )
            .parentPath( ApplicationRepoServiceImpl.APPLICATIONS_ROOT )
            .build();
        final Node withBundle = Node.create()
            .id( NodeId.from( "with-bundle" ) )
            .name( "my.bundle" )
            .parentPath( ApplicationRepoServiceImpl.APPLICATIONS_ROOT )
            .data( bundleNodeData() )
            .build();

        when( this.repoService.getApplications() ).thenReturn( Nodes.from( descriptorOnly, withBundle ) );
        when( this.repoService.getApplicationNode( ApplicationKey.from( "my.descriptor" ) ) ).thenReturn( descriptorOnly );
        when( this.repoService.getApplicationNode( ApplicationKey.from( "my.bundle" ) ) ).thenReturn( withBundle );
        when( this.repoService.getApplicationSource( withBundle.id() ) ).thenReturn( createBundleSource( "my.bundle" ) );

        this.service.installAllStoredApplications();

        verify( this.repoService, never() ).getApplicationSource( descriptorOnly.id() );
        assertNull( this.service.getInstalledApplication( ApplicationKey.from( "my.descriptor" ) ) );
        assertNotNull( this.service.getInstalledApplication( ApplicationKey.from( "my.bundle" ) ) );
    }

    private static PropertyTree bundleNodeData()
    {
        final PropertyTree data = new PropertyTree();
        data.setBinaryReference( ApplicationNodeTransformer.APPLICATION_BINARY_REF,
                                 BinaryReference.from( ApplicationNodeTransformer.APPLICATION_BINARY_REF ) );
        return data;
    }

    @Test
    void install_global_with_cms_yml_descriptor_persists_schema()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );

        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        // no application descriptor at all, cms/cms.yml variant: still owns the schema
        this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( wrap( newBundle( bundleName, true )
                                                         .addResource( "cms/cms.yml", stream( CMS_DESCRIPTOR ) )
                                                         .addResource( "cms/parts/mypart/mypart.yaml", stream( PART ) )
                                                         .addResource( "cms/parts/mypart/mypart.js", stream( "controller" ) )
                                                         .build() ) ).build() );

        verify( this.repoService ).persistApplicationSchema( eq( applicationKey ), argThat(
            resources -> resources.size() == 3 && APP_DESCRIPTOR_WITH_VERSION.equals( readResource( resources, "enonic.yaml" ) ) &&
                CMS_DESCRIPTOR.equals( readResource( resources, "cms/cms.yaml" ) ) &&
                PART.equals( readResource( resources, "cms/parts/mypart.yaml" ) ) ) );
    }

    @Test
    void install_global_with_wrong_kind_changes_nothing()
    {
        // cms/style/style.yaml is reserved for the Style descriptor, a schema declares the kind of its folder
        final ByteSource byteSource = wrap( newBundle( "my.bundle", true ).addResource( "cms/cms.yaml", stream( CMS_DESCRIPTOR ) )
                                                .addResource( "cms/style/style.yaml", stream( CMS_DESCRIPTOR ) )
                                                .addResource( "cms/content-types/mytype/mytype.yaml", stream( PART ) )
                                                .addResource( "cms/parts/mypart.yaml", stream( PART ) )
                                                .build() );

        assertThatThrownBy(
            () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).build() ) )
            .isInstanceOf( ApplicationInstallException.class )
            .hasMessageContaining( "cms/style/style.yaml: invalid kind \"CMS\", expected \"Style\"" )
            .hasMessageContaining( "cms/content-types/mytype.yaml: invalid kind \"Part\", expected \"ContentType\"" )
            .hasMessageNotContaining( "cms/parts/mypart.yaml" );

        // nothing of the application is persisted: no node writes, no events, no bundle
        verify( this.repoService, never() ).upsertApplicationNode( any(), any() );
        verify( this.repoService, never() ).persistApplicationSchema( any(), any() );
        verify( this.eventPublisher, never() ).publish( any() );
        assertNull( this.service.getInstalledApplication( ApplicationKey.from( "my.bundle" ) ) );
    }

    @Test
    void install_global_with_missing_kind_changes_nothing()
    {
        final ByteSource byteSource = wrap( newBundle( "my.bundle", true ).addResource( "cms/cms.yaml", stream( "title: \"no kind\"" ) )
                                                .build() );

        assertThatThrownBy(
            () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).build() ) )
            .isInstanceOf( ApplicationInstallException.class )
            .hasMessageContaining( "cms/cms.yaml: missing kind" );

        verify( this.repoService, never() ).upsertApplicationNode( any(), any() );
        verify( this.repoService, never() ).persistApplicationSchema( any(), any() );
    }

    @Test
    void install_global_unreadable_schema_changes_nothing()
    {
        final ByteSource bundleSource = wrap( newBundle( "my.bundle", true )
                                                  .addResource( "enonic.yaml", stream( "kind: \"Application\"\n" ) )
                                                  .addResource( "cms/cms.yaml", stream( CMS_DESCRIPTOR ) )
                                                  .build() );

        // readable while AppInfo is resolved (first open), unreadable when the schema is extracted
        final ByteSource failingSource = new ByteSource()
        {
            private int opens;

            @Override
            public InputStream openStream()
                throws IOException
            {
                if ( ++opens > 1 )
                {
                    throw new IOException( "unreadable jar" );
                }
                return bundleSource.openStream();
            }
        };

        assertThatThrownBy(
            () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( failingSource ).build() ) )
            .isInstanceOf( ApplicationInstallException.class );

        // schema extraction fails before anything is changed: no node writes, no events, no bundle
        verify( this.repoService, never() ).upsertApplicationNode( any(), any() );
        verify( this.repoService, never() ).persistApplicationSchema( any(), any() );
        verify( this.eventPublisher, never() ).publish( any() );
        assertNull( this.service.getInstalledApplication( ApplicationKey.from( "my.bundle" ) ) );
    }

    @Test
    void install_local_with_cms_descriptor_does_not_persist_schema()
    {
        final String bundleName = "my.bundle";

        final Application application = this.service.installLocalApplication( createSchemaBundleSource( bundleName ) );

        assertNotNull( application );
        assertTrue( this.service.isLocalApplication( application.getKey() ) );

        verify( this.repoService, never() ).persistApplicationSchema( any(), any() );
        verify( this.repoService, never() ).upsertApplicationNode( any(), any() );
    }

    @Test
    void install_global_invalid()
    {
        final Node applicationNode = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "myNode" ).build();

        final String bundleName = "my.bundle";

        mockRepoCreateNode( applicationNode );
        mockRepoGetNode( applicationNode, bundleName );

        final ByteSource byteSource = createBundleSource( bundleName, false );

        assertThatThrownBy(
            () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).build() ) )
            .isInstanceOf( ApplicationInstallException.class )
            .hasMessage( "Cannot install application: Not a valid application." );
    }

    @Test
    void install_global_descriptor_name_mismatch()
    {
        // "name" in enonic.yaml must denote the bundle itself
        final ByteSource byteSource = wrap( newBundle( "my.bundle", true )
                                                .addResource( "enonic.yaml", stream( "kind: \"Application\"\nname: \"other.bundle\"\n" ) )
                                                .build() );

        assertThatThrownBy(
            () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).build() ) )
            .isInstanceOf( ApplicationInstallException.class );

        verify( this.repoService, never() ).upsertApplicationNode( any(), any() );
        assertNull( this.service.getInstalledApplication( ApplicationKey.from( "my.bundle" ) ) );
    }

    @Test
    void codeless_application_is_on_this_node_whatever_the_filter_says()
    {
        final ApplicationKey excluded = ApplicationKey.from( "excluded" );
        when( appFilterService.accept( excluded ) ).thenReturn( false );
        when( this.repoService.getApplications() ).thenReturn( Nodes.from( applicationNode( "excluded", persistedNodeData() ) ) );

        final Application result = this.service.list().get( 0 );

        assertEquals( excluded, result.getKey() );
        assertTrue( result.isCodeless() );
        assertTrue( result.isOnThisNode() );
        assertTrue( result.isStarted() );
    }

    @Test
    void install_global_denied()
    {
        when( appFilterService.accept( any( ApplicationKey.class ) ) ).thenReturn( false );

        final Node applicationNode = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "myNode" ).build();

        final String bundleName = "my.bundle";

        mockRepoCreateNode( applicationNode );
        mockRepoGetNode( applicationNode, bundleName );

        final ByteSource byteSource = createBundleSource( bundleName );

        assertThatThrownBy(
            () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).build() ) )
            .isInstanceOf( ApplicationInstallException.class )
            .hasMessage( "Application my.bundle is not permitted on this instance" );
    }

    @Test
    void install_local()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();

        final String bundleName = "my.bundle";

        mockRepoCreateNode( node );
        mockRepoGetNode( node, bundleName );

        final ByteSource byteSource = createBundleSource( bundleName );
        final Application application = this.service.installLocalApplication( byteSource );

        assertNotNull( application );
        assertEquals( bundleName, application.getKey().getName() );
        assertTrue( this.service.isLocalApplication( application.getKey() ) );
        assertEquals( application, this.service.getInstalledApplication( application.getKey() ) );

        verifyInstalledEvents( ApplicationKey.from( "my.bundle" ), node.id(), never() );
        verifyStartedEvent( application.getKey(), never() );
    }

    @Test
    void install_local_invalid()
    {
        final Node applicationNode = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();

        final String bundleName = "my.bundle";

        mockRepoCreateNode( applicationNode );
        mockRepoGetNode( applicationNode, bundleName );

        final ByteSource source = createBundleSource( bundleName, false );

        assertThrows( ApplicationBundleException.class, () -> this.service.installLocalApplication( source ) );
    }

    @Test
    void update_installed_application()
        throws Exception
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();

        final String bundleName = "my.bundle";

        mockRepoCreateNode( node );

        when( this.repoService.upsertApplicationNode( Mockito.isA( AppInfo.class ), Mockito.isA( ByteSource.class ) ) ).thenReturn( node );

        mockRepoGetNode( node, bundleName );

        final Application originalApplication = this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( ByteSource.wrap( ByteStreams.toByteArray( newBundle( bundleName, true, "1.0.0" ).build() ) ) ).build() );

        mockRepoGetNode( node, bundleName );

        final Application updatedApplication = this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( ByteSource.wrap( ByteStreams.toByteArray( newBundle( bundleName, true, "1.0.1" ).build() ) ) ).build() );

        assertEquals( "1.0.0", bundleVersion( originalApplication ) );
        assertEquals( "1.0.1", bundleVersion( updatedApplication ) );
        assertFalse( this.service.isLocalApplication( updatedApplication.getKey() ) );
    }

    @Test
    void update_installed_local_application()
        throws Exception
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "my.bundle" ).build();

        final String bundleName = "my.bundle";

        mockRepoCreateNode( node );

        when( this.repoService.upsertApplicationNode( Mockito.isA( AppInfo.class ), Mockito.isA( ByteSource.class ) ) ).thenReturn( node );

        mockRepoGetNode( node, bundleName );

        final Application originalApplication = this.service.installLocalApplication(
            ByteSource.wrap( ByteStreams.toByteArray( newBundle( bundleName, true, "1.0.0" ).build() ) ) );

        final Application updatedApplication = this.service.installLocalApplication(
            ByteSource.wrap( ByteStreams.toByteArray( newBundle( bundleName, true, "1.0.1" ).build() ) ) );

        assertEquals( "1.0.0", originalApplication.getVersion().toString() );
        assertEquals( "1.0.1", updatedApplication.getVersion().toString() );
        assertTrue( this.service.isLocalApplication( updatedApplication.getKey() ) );
        assertEquals( updatedApplication, this.service.getInstalledApplication( updatedApplication.getKey() ) );

        verifyInstalledEvents( ApplicationKey.from( "my.bundle" ), node.id(), never() );
        verifyStartedEvent( updatedApplication.getKey(), never() );
    }

    @Test
    void install_stored_applications()
    {
        final String bundleName1 = "my.bundle1";
        final String bundleName2 = "my.bundle2";

        ApplicationKey applicationKey1 = ApplicationKey.from( bundleName1 );
        ApplicationKey applicationKey2 = ApplicationKey.from( bundleName2 );

        when( appFilterService.accept( applicationKey2 ) ).thenReturn( false );

        final Node node1 = Node.create()
            .id( NodeId.from( "mynodeid1" ) )
            .name( bundleName1 )
            .parentPath( ApplicationRepoServiceImpl.APPLICATIONS_ROOT )
            .data( bundleNodeData() )
            .build();

        final Node node2 = Node.create()
            .id( NodeId.from( "mynodeid2" ) )
            .name( bundleName2 )
            .parentPath( ApplicationRepoServiceImpl.APPLICATIONS_ROOT )
            .data( bundleNodeData() )
            .timestamp( Instant.parse( "2026-10-12T12:00:00Z" ) )
            .build();

        when( this.repoService.getApplications() ).thenReturn( Nodes.from( node1, node2 ) );

        when( this.repoService.getApplicationNode( applicationKey1 ) ).thenReturn( node1 );
        when( this.repoService.getApplicationNode( applicationKey2 ) ).thenReturn( node2 );
        when( this.repoService.getApplicationSource( node1.id() ) ).thenReturn( createBundleSource( bundleName1 ) );
        when( this.repoService.getApplicationSource( node2.id() ) ).thenReturn( createBundleSource( bundleName2 ) );

        this.service.installAllStoredApplications();

        assertFalse( this.service.isLocalApplication( applicationKey1 ) );
        assertNotNull( this.service.getInstalledApplication( applicationKey1 ) );

        // the excluded application is installed here too, the filter keeps it stopped
        final Application excluded = this.service.getInstalledApplication( applicationKey2 );
        assertSame( this.applicationRegistry.get( applicationKey2 ), excluded );
        assertFalse( excluded.isCodeless() );
        assertFalse( excluded.isOnThisNode() );
        assertFalse( excluded.isStarted() );

        verifyInstalledEvents( applicationKey1, node1.id(), never() );
        verifyStartedEvent( applicationKey1, never() );
    }


    @Test
    void install_stored_applications_filtered_started_flag_ignored()
    {
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );

        final ApplicationRegistryImpl registry = spy( this.applicationRegistry );
        final ApplicationServiceImpl filteredService =
            new ApplicationServiceImpl( getBundleContext(), registry, repoService, eventPublisher, appFilterService,
                                        new ApplicationAuditLogSupportImpl( mock( AuditLogService.class ) ) );

        when( appFilterService.accept( applicationKey ) ).thenReturn( false );

        final PropertyTree data = bundleNodeData();
        data.setBoolean( ApplicationPropertyNames.STARTED, true );
        final Node node = applicationNode( bundleName, data );

        when( this.repoService.getApplications() ).thenReturn( Nodes.from( node ) );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( node );
        when( this.repoService.getApplicationSource( node.id() ) ).thenReturn( createBundleSource( bundleName ) );
        stubApplicationNode( node );

        filteredService.installAllStoredApplications();

        // installed, and kept stopped here by the filter: the cluster state it reports is the one of the node
        final Application excluded = filteredService.getInstalledApplication( applicationKey );
        assertNotNull( registry.get( applicationKey ) );
        assertTrue( excluded.isStarted() );
        verify( registry, never() ).start( applicationKey );
        verify( this.eventPublisher, never() ).publish( argThat( new ApplicationEventMatcher( ApplicationEvents.started( applicationKey ) ) ) );
    }

    @Test
    void uninstall_global_application()
    {
        final Bundle bundle = deployAppBundle( "myBundle" );
        applicationRegistry.registerApplication( bundle );

        final ApplicationKey application = ApplicationKey.from( "myBundle" );

        this.service.uninstallApplication( UninstallApplicationParams.create().key( application ).build() );

        assertNull( this.service.getInstalledApplication( application ) );

        verify( this.eventPublisher, times( 1 ) ).publish(
            argThat( new ApplicationEventMatcher( ApplicationClusterEvents.uninstall( application ) ) ) );
        verify( this.eventPublisher, times( 1 ) ).publish(
            argThat( new ApplicationEventMatcher( ApplicationEvents.uninstalled( application ) ) ) );
        verify( this.eventPublisher, times( 1 ) ).publish(
            argThat( new ApplicationEventMatcher( ApplicationClusterEvents.uninstalled( application ) ) ) );
    }

    @Test
    void uninstall_missing_application()
    {
        final ApplicationKey application = ApplicationKey.from( "myBundle" );

        assertThrows( ApplicationNotFoundException.class, () -> this.service.uninstallApplication( UninstallApplicationParams.create().key( application ).build() ) );
    }

    @Test
    void install_local_overriding_global()
        throws Exception
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "myNode" ).build();

        final String bundleName = "my.bundle";

        mockRepoCreateNode( node );

        when( this.repoService.upsertApplicationNode( Mockito.isA( AppInfo.class ), Mockito.isA( ByteSource.class ) ) ).thenReturn( node );

        mockRepoGetNode( node, bundleName );

        final Application originalApplication = this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( ByteSource.wrap( ByteStreams.toByteArray( newBundle( bundleName, true, "1.0.0" ).build() ) ) ).build() );

        assertFalse( this.service.isLocalApplication( originalApplication.getKey() ) );

        final Application updatedApplication = this.service.installLocalApplication(
            ByteSource.wrap( ByteStreams.toByteArray( newBundle( bundleName, true, "1.0.1" ).build() ) ) );

        assertEquals( "1.0.0", bundleVersion( originalApplication ) );
        assertEquals( "1.0.1", updatedApplication.getVersion().toString() );
        assertTrue( this.service.isLocalApplication( updatedApplication.getKey() ) );
        assertEquals( updatedApplication, this.service.getInstalledApplication( updatedApplication.getKey() ) );

        assertTrue( this.service.isLocalApplication( updatedApplication.getKey() ) );
    }


    @Test
    void install_global_system_application_throws()
    {
        final ByteSource byteSource;
        try
        {
            byteSource = ByteSource.wrap( ByteStreams.toByteArray(
                newBundle( "my.system.bundle", true ).setHeader( ApplicationManifestConstants.X_BUNDLE_TYPE, "system" ).build() ) );
        }
        catch ( IOException e )
        {
            throw new UncheckedIOException( e );
        }

        assertThatThrownBy(
            () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).build() ) )
            .isInstanceOf( ApplicationInstallException.class )
            .hasMessage( "Cannot install system application globally" );
    }

    @Test
    void uninstall_local_application()
    {
        final String bundleName = "my.bundle";
        final ByteSource byteSource = createBundleSource( bundleName );
        final Application application = this.service.installLocalApplication( byteSource );

        assertTrue( this.service.isLocalApplication( application.getKey() ) );

        this.service.uninstallLocalApplication( application.getKey() );

        assertFalse( this.service.isLocalApplication( application.getKey() ) );
    }

    @Test
    void uninstall_local_application_not_local_throws()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "non.local.app" );

        assertThrows( ApplicationNotFoundException.class, () -> this.service.uninstallLocalApplication( applicationKey ) );
    }

    @Test
    void uninstall_local_reinstall_global_throws()
        throws Exception
    {
        PropertyTree data = new PropertyTree();
        data.setBoolean( ApplicationPropertyNames.STARTED, true );

        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "myNode" ).data( data ).build();

        final String bundleName = "my.bundle";

        mockRepoCreateNode( node );

        when( this.repoService.upsertApplicationNode( Mockito.isA( AppInfo.class ), Mockito.isA( ByteSource.class ) ) ).thenReturn( node );

        mockRepoGetNode( node, bundleName );

        final Application originalApplication = this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( ByteSource.wrap( ByteStreams.toByteArray( newBundle( bundleName, true, "1.0.0" ).build() ) ) ).build() );

        final ApplicationKey applicationKey = originalApplication.getKey();

        assertFalse( this.service.isLocalApplication( applicationKey ) );
        assertEquals( "1.0.0", bundleVersion( originalApplication ) );

        final Application updatedApplication = this.service.installLocalApplication(
            ByteSource.wrap( ByteStreams.toByteArray( newBundle( bundleName, true, "1.0.1" ).build() ) ) );

        assertEquals( "1.0.1", updatedApplication.getVersion().toString() );

        assertTrue( this.service.isLocalApplication( applicationKey ) );
        assertEquals( updatedApplication, this.service.getInstalledApplication( applicationKey ) );
        assertTrue( this.service.isLocalApplication( applicationKey ) );

        assertThrows( ApplicationBundleException.class, () -> this.service.uninstallApplication( UninstallApplicationParams.create().key( updatedApplication.getKey() ).build() ) );
        assertTrue( this.service.isLocalApplication( applicationKey ) );
    }

    @Test
    void install_global_when_local_installed()
    {
        final Node node = Node.create().id( NodeId.from( "mynode" ) ).parentPath( NodePath.ROOT ).name( "myNode" ).build();

        final String bundleName = "my.bundle";

        mockRepoCreateNode( node );

        final ByteSource byteSource = createBundleSource( bundleName );

        final Application application = this.service.installLocalApplication( byteSource );
        assertTrue( this.service.isLocalApplication( application.getKey() ) );

        when( this.repoService.getApplicationNode( application.getKey() ) ).thenReturn( node );

        assertThatThrownBy(
            () -> this.service.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).build() ) )
            .isInstanceOf( ApplicationInstallException.class )
            .hasMessage( "Local application my.bundle exists on this instance" );

        assertTrue( this.service.isLocalApplication( application.getKey() ) );

        verifyInstalledEvents( ApplicationKey.from( "myNode" ), node.id(), never() );
    }

    @Test
    void deactivate()
        throws Exception
    {
        final Bundle bundle1 = deployAppBundle( "app1" );
        final Bundle bundle2 = deployAppBundle( "app2" );
        final Bundle bundle3 = deploySystemAppBundle( "systemApp" );
        bundle3.start();

        applicationRegistry.registerApplication( bundle1 );
        applicationRegistry.registerApplication( bundle2 );
        applicationRegistry.configure( bundle3, mock( Configuration.class ) );

        service.deactivate();

        // the launcher owns the system application: its bundle stays installed
        assertThat( applicationRegistry.getAll() ).extracting( Application::getKey ).containsExactly( ApplicationKey.from( "systemApp" ) );
        assertEquals( Bundle.UNINSTALLED, bundle1.getState() );
        assertEquals( Bundle.UNINSTALLED, bundle2.getState() );
        assertEquals( Bundle.ACTIVE, bundle3.getState() );
    }

    @Test
    void filter_change_reactivates_the_application_layer()
        throws Exception
    {
        final String bundleName = "my.bundle";
        final ApplicationKey applicationKey = ApplicationKey.from( bundleName );
        final ApplicationKey systemKey = ApplicationKey.from( "systemApp" );

        final Bundle systemBundle = deploySystemAppBundle( "systemApp" );
        systemBundle.start();
        applicationRegistry.configure( systemBundle, ConfigBuilder.create().build() );

        final PropertyTree data = bundleNodeData();
        data.setBoolean( ApplicationPropertyNames.STARTED, true );
        final Node node = applicationNode( bundleName, data );
        when( this.repoService.getApplications() ).thenReturn( Nodes.from( node ) );
        when( this.repoService.getApplicationNode( applicationKey ) ).thenReturn( node );
        when( this.repoService.getApplicationSource( node.id() ) ).thenReturn( createBundleSource( bundleName ) );

        this.service.installAllStoredApplications();
        assertTrue( this.applicationRegistry.get( applicationKey ).isStarted() );

        // the filter excludes the stored application: the configuration change deactivates the
        // application layer and activates it again
        when( appFilterService.accept( applicationKey ) ).thenReturn( false );

        this.service.deactivate();
        this.applicationRegistry.deactivate();

        final ApplicationRegistryImpl registry = new ApplicationRegistryImpl( getBundleContext(), new ApplicationListenerHub(),
                                                                             new ApplicationFactoryServiceMock( appFilterService ) );
        final ApplicationServiceImpl service =
            new ApplicationServiceImpl( getBundleContext(), registry, repoService, eventPublisher, appFilterService,
                                        new ApplicationAuditLogSupportImpl( mock( AuditLogService.class ) ) );
        registry.configure( systemBundle, ConfigBuilder.create().build() );
        service.installAllStoredApplications();

        assertEquals( Bundle.ACTIVE, systemBundle.getState() );
        assertSame( registry.get( systemKey ), service.getInstalledApplication( systemKey ) );
        // one service per running application: the system one, the excluded one stays stopped
        assertThat( getBundleContext().getServiceReferences( Application.class, null ) ).map( getBundleContext()::getService )
            .extracting( Application::getKey )
            .containsExactly( systemKey );

        final Application excluded = service.getInstalledApplication( applicationKey );
        assertSame( registry.get( applicationKey ), excluded );
        assertFalse( excluded.isOnThisNode() );
        assertFalse( excluded.isStarted() );
    }

    @Test
    void configuration_comes_first()
        throws Exception
    {
        final ApplicationKey key = ApplicationKey.from( "myapp" );
        final Bundle bundle = deployAppBundle( "myapp" );
        bundle.start();
        applicationRegistry.configure( bundle, ConfigBuilder.create().add( "a", "b" ).build() );

        final Application app = service.getInstalledApplication( key );

        assertEquals( ConfigBuilder.create().add( "a", "b" ).build(), app.getConfig() );
    }

    @Test
    void configuration_comes_last()
        throws Exception
    {
        final ApplicationKey key = ApplicationKey.from( "myapp" );
        final Bundle bundle = deployAppBundle( "myapp" );
        bundle.start();
        applicationRegistry.registerApplication( bundle );

        final Application app = service.getInstalledApplication( key );

        applicationRegistry.configure( bundle, ConfigBuilder.create().add( "a", "b" ).build() );

        assertEquals( ConfigBuilder.create().add( "a", "b" ).build(), app.getConfig() );
    }

    @Test
    void configuration_comes_twice()
        throws Exception
    {
        final ApplicationKey key = ApplicationKey.from( "myapp" );
        final Bundle bundle = deployAppBundle( "myapp" );
        bundle.start();
        applicationRegistry.registerApplication( bundle );

        final Application app = service.getInstalledApplication( key );

        final ApplicationInvalidator mock = mock( ApplicationInvalidator.class );
        applicationRegistry.addInvalidator( mock );

        applicationRegistry.configure( bundle, ConfigBuilder.create().add( "a", "b" ).build() );

        applicationRegistry.configure( bundle, ConfigBuilder.create().add( "c", "d" ).build() );

        assertEquals( ConfigBuilder.create().add( "c", "d" ).build(), app.getConfig() );
    }

    @Test
    void configuration_comes_twice_invalidators_called()
        throws Exception
    {
        final ApplicationKey key = ApplicationKey.from( "myapp" );
        final Bundle bundle = deployAppBundle( "myapp" );
        bundle.start();

        applicationRegistry.registerApplication( bundle );

        service.getInstalledApplication( key );

        final ApplicationInvalidator mock = mock( ApplicationInvalidator.class );
        applicationRegistry.addInvalidator( mock );

        applicationRegistry.configure( bundle, ConfigBuilder.create().add( "a", "b" ).build() );

        applicationRegistry.configure( bundle, ConfigBuilder.create().add( "c", "d" ).build() );

        verify( mock, times( 1 ) ).invalidate( eq( key ), eq( ApplicationInvalidationLevel.FULL ) );
    }


    private void verifyInstalledEvents( final ApplicationKey applicationKey, final NodeId nodeId, final VerificationMode times )
    {
        verify( this.eventPublisher, times ).publish(
            argThat( new ApplicationEventMatcher( ApplicationClusterEvents.installed( applicationKey ) ) ) );
    }

    private void verifyInstallEvents( final ApplicationKey applicationKey, final NodeId nodeId, final VerificationMode times )
    {
        verify( this.eventPublisher, times ).publish(
            argThat( new ApplicationEventMatcher( ApplicationClusterEvents.install( applicationKey ) ) ) );
    }

    private void verifyStartedEvent( final ApplicationKey applicationKey, final VerificationMode never )
    {
        verify( this.eventPublisher, never ).publish(
            argThat( new ApplicationEventMatcher( ApplicationClusterEvents.start( applicationKey ) ) ) );
        verify( this.eventPublisher, never ).publish(
            argThat( new ApplicationEventMatcher( ApplicationClusterEvents.started( applicationKey ) ) ) );
    }

    private void verifyNoEvents( final Event event )
    {
        verify( this.eventPublisher, never() ).publish( argThat( new ApplicationEventMatcher( event ) ) );
    }

    private void mockRepoCreateNode( final Node node )
    {
        when( this.repoService.upsertApplicationNode( Mockito.isA( AppInfo.class ), Mockito.isA( ByteSource.class ) ) ).thenReturn( node );
    }

    private void mockRepoGetNode( final Node applicationNode, final String appName )
    {
        when( this.repoService.getApplicationNode( ApplicationKey.from( appName ) ) ).thenReturn( applicationNode );
    }

    // the node of a bundle application the install replaces, or no node at all, before the install; the node given after it
    private void mockRepoGetNodeAfterInstall( final Node applicationNode, final String appName )
    {
        when( this.repoService.getApplicationNode( ApplicationKey.from( appName ) ) ).thenReturn( null, applicationNode );
    }

    private ByteSource createBundleSource( final String bundleName )
    {
        return createBundleSource( bundleName, true );
    }

    private ByteSource createBundleSource( final String bundleName, final boolean isApp )
    {
        return wrap( newBundle( bundleName, isApp ).build() );
    }

    private static final String APP_DESCRIPTOR_WITH_VERSION = "kind: \"Application\"\nname: \"my.bundle\"\nversion: \"1.0.0\"\n";

    private static final String CODELESS_DESCRIPTOR =
        "kind: \"Application\"\nname: \"my.codeless\"\nversion: \"1.2.3\"\nminSystemVersion: \"8.0.0\"\n";

    private static final String CMS_DESCRIPTOR = "kind: \"CMS\"\n";

    private static final String CONTENT_TYPE = "kind: \"ContentType\"\nsuperType: \"base:structured\"\n";

    private static final String MACRO = "kind: \"Macro\"\n";

    private static final String PART = "kind: \"Part\"\n";

    private ByteSource createSchemaBundleSource( final String bundleName )
    {
        return wrap( newBundle( bundleName, true ).addResource( "enonic.yaml", stream( "kind: \"Application\"\n" ) )
                         .addResource( "enonic.svg", stream( "<svg>app</svg>" ) )
                         .addResource( "cms/cms.yaml", stream( CMS_DESCRIPTOR ) )
                         .addResource( "cms/content-types/mytype/mytype.yml", stream( CONTENT_TYPE ) )
                         .addResource( "cms/content-types/mytype/mytype.svg", stream( "<svg/>" ) )
                         .addResource( "cms/macros/mymacro/mymacro.yaml", stream( MACRO ) )
                         .addResource( "cms/i18n/phrases/phrases_en.properties", stream( "phrases" ) )
                         .addResource( "i18n/phrases_en.properties", stream( "root-phrases" ) )
                         .build() );
    }

    // a codeless application jar: no manifest, nothing but the descriptor and the schema
    private static ByteSource codelessJar( final String descriptor, final String version )
    {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream( out ))
        {
            for ( final Map.Entry<String, String> entry : Map.of( "enonic.yaml", descriptor, "cms/cms.yaml", CMS_DESCRIPTOR,
                                                                    "cms/content-types/mytype.yaml", CONTENT_TYPE ).entrySet() )
            {
                zip.putNextEntry( new ZipEntry( entry.getKey() ) );
                zip.write( entry.getValue().getBytes( StandardCharsets.UTF_8 ) );
                zip.closeEntry();
            }
        }
        catch ( IOException e )
        {
            throw new UncheckedIOException( e );
        }
        return ByteSource.wrap( out.toByteArray() );
    }

    private static ByteSource wrap( final InputStream in )
    {
        try
        {
            return ByteSource.wrap( ByteStreams.toByteArray( in ) );
        }
        catch ( IOException e )
        {
            throw new UncheckedIOException( e );
        }
    }

    private static InputStream stream( final String content )
    {
        return new ByteArrayInputStream( content.getBytes( StandardCharsets.UTF_8 ) );
    }

    private static String readResource( final Map<String, ByteSource> resources, final String path )
    {
        final ByteSource byteSource = resources.get( path );
        if ( byteSource == null )
        {
            return null;
        }
        try
        {
            return byteSource.asCharSource( StandardCharsets.UTF_8 ).read();
        }
        catch ( IOException e )
        {
            throw new UncheckedIOException( e );
        }
    }

    private Bundle deployBundle( final String key )
    {
        final InputStream in = newBundle( key, false ).build();

        return deploy( key, in );
    }

    private Bundle deployAppBundle( final String key )
    {
        final InputStream in = newBundle( key, true ).build();

        return deploy( key, in );
    }

    private Bundle deployAppBundle( final String key, final VersionRange systemVersionRange )
    {
        final InputStream in = newBundle( key, true ).setHeader( ApplicationManifestConstants.X_SYSTEM_VERSION,
                                                                 systemVersionRange != null ? systemVersionRange.toString() : null )
            .build();

        return deploy( key, in );
    }

    private Bundle deploySystemAppBundle( final String key )
    {
        final InputStream in = newBundle( key, true ).setHeader( ApplicationManifestConstants.X_BUNDLE_TYPE, "system" ).build();

        return deploy( key, in );
    }

    private static class ApplicationEventMatcher
        implements ArgumentMatcher<Event>
    {
        Event thisObject;

        ApplicationEventMatcher( Event thisObject )
        {
            this.thisObject = thisObject;
        }

        @Override
        public boolean matches( Event argument )
        {
            if ( argument == null || thisObject.getClass() != argument.getClass() )
            {
                return false;
            }

            return thisObject.getType().equals( argument.getType() ) && this.thisObject.getData().equals( argument.getData() );
        }
    }
}
