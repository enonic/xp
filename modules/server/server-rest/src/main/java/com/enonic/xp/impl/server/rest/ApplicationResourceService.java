package com.enonic.xp.impl.server.rest;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.io.ByteSource;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationConflictException;
import com.enonic.xp.app.ApplicationDescriptor;
import com.enonic.xp.app.ApplicationDescriptorService;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.app.InstallGlobalApplicationParams;
import com.enonic.xp.app.UninstallApplicationParams;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.icon.Icon;
import com.enonic.xp.impl.server.rest.model.ApplicationActionResultJson;
import com.enonic.xp.impl.server.rest.model.ApplicationInstallParams;
import com.enonic.xp.impl.server.rest.model.ApplicationInfoJson;
import com.enonic.xp.impl.server.rest.model.ApplicationParams;
import com.enonic.xp.util.ByteSizeParser;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.multipart.MultipartForm;
import com.enonic.xp.web.multipart.MultipartItem;

@Component(service = ApplicationResourceService.class, configurationPid = "com.enonic.xp.server.management.app")
public class ApplicationResourceService
{
    private static final Logger LOG = LoggerFactory.getLogger( ApplicationResourceService.class );

    static final String CODELESS_APPLICATION_MESSAGE = "Codeless application is always started and cannot be started or stopped";

    private final ApplicationService applicationService;

    private final ApplicationDescriptorService applicationDescriptorService;

    private final EventPublisher eventPublisher;

    volatile ApplicationLoader applicationLoader;

    @Activate
    public ApplicationResourceService( final @Reference ApplicationService applicationService,
                                       final @Reference ApplicationDescriptorService applicationDescriptorService,
                                       final @Reference EventPublisher eventPublisher )
    {
        this.applicationService = applicationService;
        this.applicationDescriptorService = applicationDescriptorService;
        this.eventPublisher = eventPublisher;
    }

    @Activate
    @Modified
    public void activate( final AppManagementConfig config )
    {
        this.applicationLoader = new ApplicationLoader( allowedUrls( config ), checksumRequired( config ), maxSize( config ),
                                                        maxRedirects( config ), connectTimeoutMillis( config ),
                                                        readTimeoutMillis( config ) );
    }

    static String allowedUrls( final AppManagementConfig config )
    {
        final String pull = config.pull_allowedUrls();
        return pull == null ? config.installUrl_allowedUrls() : pull;
    }

    static boolean checksumRequired( final AppManagementConfig config )
    {
        final String pull = config.pull_checksumRequired();
        return pull.isBlank() ? config.installUrl_checksumRequired() : Boolean.parseBoolean( pull.strip() );
    }

    static long maxSize( final AppManagementConfig config )
    {
        return ByteSizeParser.parse( config.pull_maxSize().strip() );
    }

    static int maxRedirects( final AppManagementConfig config )
    {
        return config.pull_maxRedirects();
    }

    static int connectTimeoutMillis( final AppManagementConfig config )
    {
        return parseTimeoutMillis( config.pull_connectTimeout() );
    }

    static int readTimeoutMillis( final AppManagementConfig config )
    {
        return parseTimeoutMillis( config.pull_readTimeout() );
    }

    private static int parseTimeoutMillis( final String duration )
    {
        return Math.toIntExact( Duration.parse( duration.strip() ).toMillis() );
    }

    public ApplicationInfoJson install( final MultipartForm form )
    {
        final MultipartItem appFile = form.get( "file" );
        if ( appFile == null )
        {
            throw WebException.badRequest( "Missing file item" );
        }

        final boolean force = Boolean.parseBoolean( form.getAsString( "force" ) );
        final Application application = this.applicationService.installGlobalApplication(
            InstallGlobalApplicationParams.create().byteSource( appFile.getBytes() ).force( force ).build() );
        return ApplicationInfoJson.create( application, applicationDescriptorService.get( application.getKey() ), false );
    }

    public ApplicationInfoJson installUrl( final ApplicationInstallParams params )
    {
        final ByteSource source = applicationLoader.load( params.getUrl(), params.getSha512(), eventPublisher::publish );
        final Application application = this.applicationService.installGlobalApplication(
            InstallGlobalApplicationParams.create().byteSource( source ).force( params.isForce() ).build() );
        return ApplicationInfoJson.create( application, applicationDescriptorService.get( application.getKey() ), false );
    }

    public ApplicationActionResultJson start( final ApplicationParams params )
    {
        final List<ApplicationActionResultJson.ActionResult> results = new ArrayList<>();
        for ( final String key : params.getKey() )
        {
            if ( isCodelessApplication( key ) )
            {
                results.add( new ApplicationActionResultJson.ActionResult( key, false, CODELESS_APPLICATION_MESSAGE ) );
                continue;
            }
            try
            {
                this.applicationService.startApplication( ApplicationKey.from( key ) );
                results.add( new ApplicationActionResultJson.ActionResult( key, true ) );
            }
            catch ( Exception e )
            {
                LOG.warn( "Failed to start application [{}]", key, e );
                results.add( new ApplicationActionResultJson.ActionResult( key, false ) );
            }
        }
        return new ApplicationActionResultJson( results );
    }

    public ApplicationActionResultJson stop( final ApplicationParams params )
    {
        final List<ApplicationActionResultJson.ActionResult> results = new ArrayList<>();
        for ( final String key : params.getKey() )
        {
            if ( isCodelessApplication( key ) )
            {
                results.add( new ApplicationActionResultJson.ActionResult( key, false, CODELESS_APPLICATION_MESSAGE ) );
                continue;
            }
            try
            {
                this.applicationService.stopApplication( ApplicationKey.from( key ) );
                results.add( new ApplicationActionResultJson.ActionResult( key, true ) );
            }
            catch ( Exception e )
            {
                LOG.warn( "Failed to stop application [{}]", key, e );
                results.add( new ApplicationActionResultJson.ActionResult( key, false ) );
            }
        }
        return new ApplicationActionResultJson( results );
    }

    private boolean isCodelessApplication( final String key )
    {
        final Application application = applicationService.getInstalledApplication( ApplicationKey.from( key ) );
        return application != null && application.getClassLoader() == null;
    }

    public List<ApplicationInfoJson> getInstalledApplications()
    {
        return applicationService.getInstalledApplications().stream()
            .map( application -> ApplicationInfoJson.create( application, applicationDescriptorService.get( application.getKey() ),
                                                             applicationService.isLocalApplication( application.getKey() ) ) )
            .toList();
    }

    public List<ApplicationInfoJson> getGlobalApplications()
    {
        return getInstalledApplications().stream().filter( application -> !application.getLocal() && !application.getSystem() ).toList();
    }

    public boolean isLocalApplication( final ApplicationKey applicationKey )
    {
        return applicationService.isLocalApplication( applicationKey );
    }

    public ApplicationInfoJson getInstalledApplication( final ApplicationKey applicationKey )
    {
        final Application application = applicationService.getInstalledApplication( applicationKey );
        if ( application == null )
        {
            return null;
        }
        return ApplicationInfoJson.create( application, applicationDescriptorService.get( applicationKey ),
                                        applicationService.isLocalApplication( application.getKey() ) );
    }

    public Optional<Icon> getApplicationIcon( final ApplicationKey applicationKey )
    {
        if ( applicationService.getInstalledApplication( applicationKey ) == null )
        {
            return Optional.empty();
        }
        return Optional.ofNullable( applicationDescriptorService.get( applicationKey ) ).map( ApplicationDescriptor::getIcon );
    }

    public ApplicationActionResultJson uninstall( final ApplicationParams params )
    {
        final List<ApplicationActionResultJson.ActionResult> results = new ArrayList<>();
        for ( final String key : params.getKey() )
        {
            try
            {
                this.applicationService.uninstallApplication(
                    UninstallApplicationParams.create().key( ApplicationKey.from( key ) ).force( params.isForce() ).build() );
                results.add( new ApplicationActionResultJson.ActionResult( key, true ) );
            }
            catch ( ApplicationConflictException e )
            {
                results.add( ApplicationActionResultJson.ActionResult.forceRequired( key, e.getMessage() ) );
            }
            catch ( Exception e )
            {
                LOG.warn( "Failed to uninstall application [{}]", key, e );
                results.add( new ApplicationActionResultJson.ActionResult( key, false ) );
            }
        }
        return new ApplicationActionResultJson( results );
    }
}
