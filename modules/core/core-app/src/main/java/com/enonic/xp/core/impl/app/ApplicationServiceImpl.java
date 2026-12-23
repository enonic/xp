package com.enonic.xp.core.impl.app;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.osgi.framework.BundleContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.io.ByteSource;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationConflictException;
import com.enonic.xp.app.ApplicationInstallException;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationNotFoundException;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.app.Applications;
import com.enonic.xp.app.InstallGlobalApplicationParams;
import com.enonic.xp.app.UninstallApplicationParams;
import com.enonic.xp.core.impl.app.event.ApplicationClusterEvents;
import com.enonic.xp.core.impl.app.event.ApplicationEvents;
import com.enonic.xp.event.Event;
import com.enonic.xp.event.EventListener;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.Nodes;
import com.enonic.xp.schema.SchemaNodePropertyNames;

@Component
public final class ApplicationServiceImpl
    implements ApplicationService, EventListener
{
    private static final Logger LOG = LoggerFactory.getLogger( ApplicationServiceImpl.class );

    private final Set<ApplicationKey> localApplicationSet = Collections.newSetFromMap( new ConcurrentHashMap<>() );

    private final BundleContext context;

    private final ApplicationRegistry registry;

    private final ApplicationRepoService repoService;

    private final EventPublisher eventPublisher;

    private final AppFilterService appFilterService;

    private final ApplicationAuditLogSupport applicationAuditLogSupport;

    @Activate
    public ApplicationServiceImpl( final BundleContext context, @Reference final ApplicationRegistry applicationRegistry,
                                   @Reference final ApplicationRepoService repoService, @Reference final EventPublisher eventPublisher,
                                   @Reference final AppFilterService appFilterService,
                                   @Reference final ApplicationAuditLogSupport applicationAuditLogSupport )
    {
        this.context = context;
        this.registry = applicationRegistry;
        this.repoService = repoService;
        this.eventPublisher = eventPublisher;
        this.appFilterService = appFilterService;
        this.applicationAuditLogSupport = applicationAuditLogSupport;
    }

    /**
     * Uninstalls the applications this service installed, global and local, so that a reactivation installs them again: the
     * deployers run on activation, and a changed application filter applies to the installation. A system application is
     * provisioned by the launcher and installed by nobody else; its bundle stays, its registration is rebuilt when the
     * configuration of its bundle is read again.
     */
    @Deactivate
    public void deactivate()
    {
        for ( Application application : registry.getAll() )
        {
            if ( application.isSystem() )
            {
                continue;
            }
            try
            {
                registry.uninstall( application.getKey() );
            }
            catch ( Exception e )
            {
                LOG.warn( "Failed to uninstall application [{}] during deactivation", application.getKey(), e );
            }
        }
    }

    @Override
    public Application getInstalledApplication( final ApplicationKey key )
    {
        return doGet( key );
    }

    @Override
    public Application get( final ApplicationKey key )
    {
        return doGet( key );
    }

    @Override
    public Applications getInstalledApplications()
    {
        return doList();
    }

    @Override
    public Applications list()
    {
        return doList();
    }

    /**
     * The applications installed from a bundle, and the codeless applications, existing as nodes only.
     */
    private Applications doList()
    {
        final List<Application> installed = this.registry.getAll();
        final Set<ApplicationKey> installedKeys = installed.stream().map( Application::getKey ).collect( Collectors.toSet() );

        final Stream<Application> persisted = ApplicationHelper.runAsAdmin( this.repoService::getApplications )
            .stream()
            .filter( ApplicationServiceImpl::isCodeless )
            .filter( node -> !installedKeys.contains( ApplicationKey.from( node.name().toString() ) ) )
            .map( this::persistedApplication );

        return Applications.from( Stream.concat( installed.stream(), persisted ).toList() );
    }

    private PersistedApplication persistedApplication( final Node applicationNode )
    {
        return new PersistedApplication( applicationNode );
    }

    private Application doGet( final ApplicationKey key )
    {
        final Application installed = this.registry.get( key );
        return installed != null ? installed : findPersistedApplication( key );
    }

    /**
     * The codeless application, served from its node. The application nodes live in the application repository, whatever the
     * context of the caller.
     */
    private Application findPersistedApplication( final ApplicationKey key )
    {
        final Node node = ApplicationHelper.runAsAdmin( () -> this.repoService.getApplicationNode( key ) );
        return node != null && isCodeless( node ) ? persistedApplication( node ) : null;
    }

    /**
     * The application filter of this cluster node keeps a global application it excludes from starting here: its bundle is
     * installed, and stopping it is allowed. A local application is deployed here and a system application is provisioned by
     * the launcher: both are started whatever the filter says.
     */
    private void requireOnThisNode( final ApplicationKey key )
    {
        if ( !startsOnThisNode( key ) )
        {
            throw new ApplicationBundleException( String.format( "Application %s is not permitted on this instance", key ) );
        }
    }

    private boolean startsOnThisNode( final ApplicationKey key )
    {
        if ( localApplicationSet.contains( key ) || appFilterService.accept( key ) )
        {
            return true;
        }
        final Application installed = this.registry.get( key );
        return installed != null && installed.isSystem();
    }

    /**
     * Installing over an application replaces its persisted descriptor and schema: what exists as nodes only is lost without
     * {@code force}. The descriptor and schema of a codeless application are all it has, and the schema of an application
     * installed from a bundle, once modified through the schema service, no longer matches the bundle. The modifications are
     * counted on the node, see {@link ApplicationPropertyNames#SCHEMA_REVISION}.
     * The application nodes live in the application repository, whatever the context of the caller.
     */
    private void requireForceToInstallOver( final ApplicationKey key, final boolean force )
    {
        final Node applicationNode = ApplicationHelper.runAsAdmin( () -> this.repoService.getApplicationNode( key ) );
        if ( applicationNode == null || force )
        {
            return;
        }
        if ( isCodeless( applicationNode ) )
        {
            throw new ApplicationConflictException( key, String.format(
                "Cannot install over codeless application %s without force: its descriptor and schema are replaced", key ) );
        }
        if ( isSchemaModified( applicationNode ) )
        {
            throw new ApplicationConflictException( key, String.format(
                "Cannot install over application %s without force: its schema was modified after it was installed, the modifications are lost",
                key ) );
        }
    }

    /**
     * The schema of an application installed from a bundle was modified through the schema service after the install: it no
     * longer matches the bundle, and what differs exists as nodes only.
     */
    private static boolean isSchemaModified( final Node applicationNode )
    {
        final Long schemaRevision = applicationNode.data().getLong( ApplicationPropertyNames.SCHEMA_REVISION );
        return ApplicationHelper.hasBundle( applicationNode ) && schemaRevision != null && schemaRevision > 0;
    }

    /**
     * A codeless application exists as nodes only: an application node without a bundle, holding a persisted descriptor.
     */
    private static boolean isCodeless( final Node applicationNode )
    {
        return !ApplicationHelper.hasBundle( applicationNode ) && applicationNode.data().getString( SchemaNodePropertyNames.DESCRIPTOR ) != null;
    }

    @Override
    public boolean isLocalApplication( final ApplicationKey key )
    {
        return localApplicationSet.contains( key );
    }

    @Override
    public void startApplication( final ApplicationKey key )
    {
        requireOnThisNode( key );
        requireStartableApplication( key, "start" );
        final boolean global = !localApplicationSet.contains( key );
        ApplicationHelper.runWithContext( () -> {
            if ( global )
            {
                this.eventPublisher.publish( ApplicationClusterEvents.start( key ) );
            }

            doStartApplication( key );

            if ( global )
            {
                this.repoService.updateStartedState( key, true );
                this.eventPublisher.publish( ApplicationClusterEvents.started( key ) );
                this.applicationAuditLogSupport.startApplication( key );
            }
        } );
    }

    @Override
    public void stopApplication( final ApplicationKey key )
    {
        final Application app = doGet( key );
        if ( app != null && app.isSystem() )
        {
            throw new IllegalArgumentException( "Cannot stop system application: " + key );
        }
        requireStartableApplication( key, "stop" );
        final boolean global = !localApplicationSet.contains( key );
        ApplicationHelper.runWithContext( () -> {
            if ( global )
            {
                this.eventPublisher.publish( ApplicationClusterEvents.stop( key ) );
            }

            this.registry.stop( key );

            if ( global )
            {
                this.repoService.updateStartedState( key, false );
            }
            this.eventPublisher.publish( ApplicationEvents.stopped( key ) );

            if ( global )
            {
                this.eventPublisher.publish( ApplicationClusterEvents.stopped( key ) );
                this.applicationAuditLogSupport.stopApplication( key );
            }
        } );
    }

    @Override
    @Deprecated
    public Application installGlobalApplication( final ByteSource byteSource )
    {
        return installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( byteSource ).build() );
    }

    @Override
    public Application installGlobalApplication( final InstallGlobalApplicationParams params )
    {
        final ByteSource byteSource = params.getByteSource();
        final boolean force = params.isForce();
        return ApplicationHelper.callWithContext( () -> {
            final Application application = doInstallGlobalApplication( byteSource, force );
            applicationAuditLogSupport.installApplication( application.getKey() );
            return application;
        } );
    }

    @Override
    public Application installLocalApplication( final ByteSource byteSource )
    {
        return ApplicationHelper.callWithContext( () -> doInstallLocalApplication( byteSource ) );
    }

    @Override
    public void installAllStoredApplications()
    {
        ApplicationHelper.runWithContext( this::doInstallStoredApplications );
    }

    @Override
    @Deprecated
    public void uninstallApplication( final ApplicationKey key )
    {
        uninstallApplication( UninstallApplicationParams.create().key( key ).build() );
    }

    @Override
    public void uninstallApplication( final UninstallApplicationParams params )
    {
        final ApplicationKey key = params.getKey();
        final boolean force = params.isForce();
        if ( localApplicationSet.contains( key ) )
        {
            throw new ApplicationBundleException(
                String.format( "Cannot uninstall application %s since it is installed as local application on this instance", key ) );
        }
        ApplicationHelper.runWithContext( () -> {
            // the bundle is uninstalled when this cluster node holds it; whether the application is codeless is read from its
            // node, the registry of this cluster node may still hold the bundle a codeless application replaced on another
            final boolean installed = this.registry.get( key ) != null;
            final Node applicationNode = ApplicationHelper.runAsAdmin( () -> this.repoService.getApplicationNode( key ) );
            final boolean codeless = applicationNode != null && isCodeless( applicationNode );
            if ( !installed && !codeless )
            {
                throw new ApplicationNotFoundException( key );
            }
            if ( codeless && !force )
            {
                throw new ApplicationConflictException( key, String.format(
                    "Cannot uninstall codeless application %s without force: its descriptor and schema are removed along with it", key ) );
            }
            if ( applicationNode != null && isSchemaModified( applicationNode ) && !force )
            {
                throw new ApplicationConflictException( key, String.format(
                    "Cannot uninstall application %s without force: its schema was modified after it was installed, the modifications are lost",
                    key ) );
            }

            if ( installed )
            {
                this.registry.uninstall( key );
            }

            this.repoService.deleteApplicationNode( key );
            this.applicationAuditLogSupport.uninstallApplication( key );

            // published once the nodes are gone, on every cluster node: a listener listing the applications on this event no
            // longer finds it
            this.eventPublisher.publish( ApplicationClusterEvents.uninstall( key ) );
            this.eventPublisher.publish( ApplicationEvents.uninstalled( key ) );
            this.eventPublisher.publish( ApplicationClusterEvents.uninstalled( key ) );
        } );
    }

    @Override
    public void uninstallLocalApplication( final ApplicationKey key )
    {
        final boolean removed = localApplicationSet.remove( key );
        if ( !removed )
        {
            throw new ApplicationNotFoundException( key );
        }
        doUninstallApplication( key );
        ApplicationHelper.runWithContext( () -> doReinstallStoredApplication( key ) );
    }

    private Application doInstallGlobalApplication( final ByteSource byteSource, final boolean force )
    {
        final PreparedApplication prepared = PreparedApplication.prepare( byteSource );
        final ApplicationKey applicationKey = prepared.key();

        final Application localApp = findLocal( applicationKey );
        if ( localApp != null )
        {
            throw new ApplicationInstallException( String.format( "Local application %s exists on this instance", applicationKey ) );
        }

        if ( !appFilterService.accept( applicationKey ) )
        {
            throw new ApplicationInstallException( String.format( "Application %s is not permitted on this instance", applicationKey ) );
        }

        // an upload and a pull both end here
        requireForceToInstallOver( applicationKey, force );

        if ( prepared.codeless() )
        {
            return doInstallCodelessApplication( prepared, byteSource );
        }

        repoService.upsertApplicationNode( prepared.appInfo(), byteSource );

        // the schema is persisted before the bundle is installed: the application created for the bundle (and the
        // application descriptor built on bundle install) must see the persisted nodes from the start, on this
        // cluster node as well as on the others receiving the install event. Whatever an earlier version persisted
        // (a schema the new version no longer ships, for instance) is replaced.
        repoService.persistApplicationSchema( applicationKey, prepared.schemaResources() );

        this.eventPublisher.publish( ApplicationClusterEvents.install( applicationKey ) );

        final Application application = doInstallApplication( byteSource, applicationKey, false );

        LOG.info( "Global Application [{}] installed successfully", applicationKey );

        this.eventPublisher.publish( ApplicationClusterEvents.installed( applicationKey ) );

        this.eventPublisher.publish( ApplicationClusterEvents.start( applicationKey ) );

        final boolean started = tryStartApplication( applicationKey );
        if ( started )
        {
            this.repoService.updateStartedState( applicationKey, true );
            this.eventPublisher.publish( ApplicationClusterEvents.started( applicationKey ) );
        }
        return application;
    }

    private boolean doInstallStoredApplication( final ApplicationKey applicationKey )
    {
        final Application localApp = findLocal( applicationKey );
        if ( localApp != null )
        {
            return false;
        }

        final Node applicationNode = this.repoService.getApplicationNode( applicationKey );
        if ( applicationNode == null )
        {
            throw new ApplicationBundleException( "Cannot install application [" + applicationKey + "], node not found" );
        }

        if ( !ApplicationHelper.hasBundle( applicationNode ) )
        {
            replaceBundleByCodelessApplication( applicationKey );
            LOG.info( "Codeless application [{}] installed successfully", applicationKey );
            return true;
        }

        final ByteSource byteSource = this.repoService.getApplicationSource( applicationNode.id() );
        if ( byteSource == null )
        {
            throw new ApplicationBundleException( "Cannot install application [" + applicationKey + "], source not found" );
        }

        if ( getAppInfo( byteSource ).system )
        {
            throw new ApplicationBundleException(
                "Cannot install application [" + applicationKey + "], system app must not be stored" );
        }

        doInstallApplication( byteSource, applicationKey, false );

        LOG.info( "Stored application [{}] installed successfully", applicationKey );
        return true;
    }

    /**
     * A codeless application is never installed as a bundle: its node holds no binary, its descriptor, icon and schema are
     * persisted and served from nodes, and it is started by existing. The bundle of an application it replaces is uninstalled,
     * here on this cluster node, on the others when they receive the install event.
     */
    private Application doInstallCodelessApplication( final PreparedApplication prepared, final ByteSource byteSource )
    {
        final ApplicationKey applicationKey = prepared.key();
        ApplicationHelper.checkSystemVersion( prepared.appInfo().minSystemVersion, prepared.appInfo().maxSystemVersion,
                                              this.context.getBundle().getVersion() );

        repoService.upsertApplicationNode( prepared.appInfo(), byteSource );
        repoService.persistApplicationSchema( applicationKey, prepared.schemaResources() );

        this.eventPublisher.publish( ApplicationClusterEvents.install( applicationKey ) );

        replaceBundleByCodelessApplication( applicationKey );

        LOG.info( "Codeless application [{}] installed successfully", applicationKey );

        this.eventPublisher.publish( ApplicationClusterEvents.installed( applicationKey ) );

        return Objects.requireNonNull( findPersistedApplication( applicationKey ), "codeless application not found after install" );
    }

    private void replaceBundleByCodelessApplication( final ApplicationKey applicationKey )
    {
        if ( this.registry.get( applicationKey ) != null )
        {
            doUninstallApplication( applicationKey );
        }
        this.eventPublisher.publish( ApplicationEvents.installed( applicationKey ) );
    }

    private void doInstallStoredApplications()
    {
        LOG.info( "Searching for installed applications" );

        final Nodes applicationNodes = repoService.getApplications();

        LOG.info( "Found [{}] installed applications", applicationNodes.getSize() );

        for ( final Node applicationNode : applicationNodes )
        {
            try
            {
                doInstallAndStartStoredApplication( applicationNode );
            }
            catch ( Exception e )
            {
                LOG.error( "Cannot install stored application [{}]", applicationNode.name(), e );
            }
        }
    }

    private void doReinstallStoredApplication( final ApplicationKey applicationKey )
    {
        try
        {
            final Node applicationNode = this.repoService.getApplicationNode( applicationKey );
            if ( applicationNode != null )
            {
                doInstallAndStartStoredApplication( applicationNode );
            }
        }
        catch ( Exception e )
        {
            LOG.error( "Cannot reinstall stored application [{}]", applicationKey, e );
        }
    }

    private Application doInstallLocalApplication( final ByteSource byteSource )
    {
        final AppInfo appInfo = getAppInfo( byteSource );
        if ( appInfo.codeless )
        {
            throw new ApplicationBundleException(
                String.format( "Cannot install codeless application %s locally: it has no bundle", appInfo.name ) );
        }
        final ApplicationKey applicationKey = ApplicationKey.from( appInfo.name );

        final Application application = doInstallApplication( byteSource, applicationKey, true );
        localApplicationSet.add( applicationKey );

        LOG.info( "Local application [{}] installed successfully", applicationKey );

        tryStartApplication( applicationKey );
        return application;
    }

    // a codeless application has no bundle: nothing to start or stop, it is always started
    private void requireStartableApplication( final ApplicationKey key, final String action )
    {
        final Application app = doGet( key );
        if ( app != null && app.isCodeless() )
        {
            throw new IllegalArgumentException( "Cannot " + action + " codeless application: " + key );
        }
    }

    private void doInstallAndStartStoredApplication( final Node applicationNode )
    {
        final ApplicationKey applicationKey = ApplicationKey.from( applicationNode.name().toString() );
        if ( !ApplicationHelper.hasBundle( applicationNode ) )
        {
            LOG.debug( "Application [{}] has no bundle, nothing to install", applicationKey );
            return;
        }
        if ( !doInstallStoredApplication( applicationKey ) )
        {
            return;
        }
        if ( Boolean.TRUE.equals( applicationNode.data().getBoolean( ApplicationPropertyNames.STARTED ) ) && startsOnThisNode( applicationKey ) )
        {
            tryStartApplication( applicationKey );
        }
    }

    private Application doInstallApplication( final ByteSource byteSource, final ApplicationKey applicationKey, final boolean local )
    {
        final Application application = this.registry.install( applicationKey, byteSource, local );
        this.eventPublisher.publish( ApplicationEvents.installed( applicationKey ) );
        return application;
    }

    private void doUninstallApplication( final ApplicationKey applicationKey )
    {
        registry.uninstall( applicationKey );
        this.eventPublisher.publish( ApplicationEvents.uninstalled( applicationKey ) );
    }

    private void doStartApplication( final ApplicationKey applicationKey )
    {
        this.registry.start( applicationKey );
        this.eventPublisher.publish( ApplicationEvents.started( applicationKey ) );
    }

    private void doStopApplication( final ApplicationKey applicationKey )
    {
        this.registry.stop( applicationKey );
        this.eventPublisher.publish( ApplicationEvents.stopped( applicationKey ) );
    }

    private boolean tryStartApplication( final ApplicationKey applicationKey )
    {
        try
        {
            doStartApplication( applicationKey );
            return true;
        }
        catch ( ApplicationInvalidVersionException e )
        {
            LOG.warn( "Application [{}] has an invalid system version range [{}]. Current system version is [{}]", applicationKey,
                      e.getAppSystemVersionRange(), e.getSystemVersion() );
        }
        catch ( Exception e )
        {
            LOG.error( "Failed to start application [{}]", applicationKey, e );
        }
        return false;
    }

    private Application findLocal( final ApplicationKey applicationKey )
    {
        final boolean ignoreLocalUpdate = localApplicationSet.contains( applicationKey );
        if ( ignoreLocalUpdate )
        {
            final Application existingApplication = this.registry.get( applicationKey );
            if ( existingApplication != null )
            {
                LOG.info( "Ignoring global application [{}] install/update since local application exists", applicationKey );
                return existingApplication;
            }
        }
        return null;
    }

    private AppInfo getAppInfo( final ByteSource byteSource )
    {
        try
        {
            return AppInfoResolver.resolve( byteSource );
        }
        catch ( Exception e )
        {
            throw new ApplicationBundleException( "Cannot install application", e );
        }
    }


    @Override
    public void onEvent( final Event event )
    {
        if ( !event.isLocalOrigin() && ApplicationClusterEvents.EVENT_TYPE.equals( event.getType() ) )
        {
            event.getValueAs( String.class, ApplicationClusterEvents.EVENT_TYPE_KEY ).ifPresent( eventSubType -> {
                switch ( eventSubType )
                {
                    case ApplicationClusterEvents.INSTALL:
                        handleEvent( event, this::doInstallStoredApplication );
                        break;
                    case ApplicationClusterEvents.UNINSTALL:
                        // an application existing as nodes only is in the registry of no cluster node, it leaves the list all the same
                        handleEvent( event, applicationKey -> {
                            if ( this.registry.get( applicationKey ) != null )
                            {
                                this.registry.uninstall( applicationKey );
                            }
                            this.eventPublisher.publish( ApplicationEvents.uninstalled( applicationKey ) );
                        } );
                        break;
                    case ApplicationClusterEvents.START:
                        handleInstalledEvent( event, key -> {
                            if ( startsOnThisNode( key ) )
                            {
                                doStartApplication( key );
                            }
                        } );
                        break;
                    case ApplicationClusterEvents.STOP:
                        handleInstalledEvent( event, key -> {
                            if ( startsOnThisNode( key ) )
                            {
                                doStopApplication( key );
                            }
                        } );
                        break;
                    case ApplicationClusterEvents.STATE_CHANGE:
                        handleInstalledEvent( event, key -> {
                            if ( !startsOnThisNode( key ) )
                            {
                                final boolean started =
                                    event.getValueAs( Boolean.class, ApplicationClusterEvents.STARTED_PARAM ).orElse( false );
                                this.eventPublisher.publish(
                                    started ? ApplicationEvents.started( key ) : ApplicationEvents.stopped( key ) );
                            }
                        } );
                        break;
                    default:
                        LOG.debug( "Ignoring {} {}", ApplicationClusterEvents.EVENT_TYPE, eventSubType );
                        break;
                }
            } );
        }
    }

    // an application existing as nodes only is in the registry of no cluster node: there is nothing to start or stop
    private void handleInstalledEvent( final Event event, final Consumer<ApplicationKey> callback )
    {
        handleEvent( event, applicationKey -> {
            if ( this.registry.get( applicationKey ) != null )
            {
                callback.accept( applicationKey );
            }
        } );
    }

    private void handleEvent( final Event event, final Consumer<ApplicationKey> callback )
    {
        event.getValueAs( String.class, ApplicationClusterEvents.APPLICATION_KEY_PARAM )
            .map( ApplicationKey::from )
            .filter( key -> !localApplicationSet.contains( key ) )
            .ifPresent( applicationKey -> ApplicationHelper.runAsAdmin( () -> callback.accept( applicationKey ) ) );
    }
}
