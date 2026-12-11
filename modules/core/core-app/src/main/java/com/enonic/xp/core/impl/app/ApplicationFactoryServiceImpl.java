package com.enonic.xp.core.impl.app;

import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.osgi.util.tracker.BundleTracker;
import org.osgi.util.tracker.BundleTrackerCustomizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.core.impl.app.resolver.ApplicationUrlResolver;
import com.enonic.xp.core.impl.app.resolver.FilteredApplicationUrlResolver;
import com.enonic.xp.core.internal.ApplicationBundleUtils;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.schema.SchemaNodePropertyNames;

@Component(immediate = true)
public class ApplicationFactoryServiceImpl
    implements ApplicationFactoryService
{
    private static final Logger LOG = LoggerFactory.getLogger( ApplicationFactoryServiceImpl.class );

    private final BundleTracker<ApplicationAdaptor> bundleTracker;

    private final ApplicationFactory factory;

    private final NodeService nodeService;

    private final AppFilterService appFilterService;

    @Activate
    public ApplicationFactoryServiceImpl( final BundleContext context, @Reference final NodeService nodeService,
                                          @Reference final AppFilterService appFilterService )
    {
        this.nodeService = nodeService;
        this.appFilterService = appFilterService;
        this.factory = new ApplicationFactory( nodeService );

        this.bundleTracker =
            new BundleTracker<>( context, Bundle.INSTALLED + Bundle.RESOLVED + Bundle.STARTING + Bundle.STOPPING + Bundle.ACTIVE,
                                 new Customizer( factory ) );
    }

    @Activate
    public void activate()
    {
        bundleTracker.open();
    }

    @Deactivate
    public void deactivate()
    {
        bundleTracker.close();
    }

    @Override
    public ApplicationAdaptor getApplication( final Bundle bundle )
    {
        return bundleTracker.getObject( bundle );
    }

    @Override
    public Optional<ApplicationAdaptor> findActiveApplication( final ApplicationKey applicationKey )
    {
        return findActiveEntry( applicationKey ).map( Map.Entry::getValue );
    }

    @Override
    public Optional<Bundle> findBundle( final ApplicationKey applicationKey )
    {
        return entries( applicationKey ).findAny().map( Map.Entry::getKey );
    }

    @Override
    public ResourceSource findResourceSource( final ApplicationKey applicationKey, final String source )
    {
        // the bundle and the resolver of one entry: a bundle stopping after the lookup leaves what is derived stamped with it
        final Optional<Map.Entry<Bundle, ApplicationAdaptor>> active = findActiveEntry( applicationKey );
        final Bundle bundle = active.map( Map.Entry::getKey ).orElse( null );

        if ( source != null )
        {
            return new ResourceSource( bundle, bundle == null ? null : factory.createUrlResolver( bundle, source ) );
        }

        final ApplicationUrlResolver resolver = active.map( Map.Entry::getValue )
            .map( ApplicationAdaptor::getUrlResolver )
            .or( () -> findInactiveResolver( applicationKey ) )
            .or( () -> findPersistedResolver( applicationKey ) )
            .orElse( null );
        return new ResourceSource( bundle, resolver );
    }

    // a stopped application still serves its persisted schema, the schema belongs to the installation, not to the running bundle;
    // a stopped local application, never persisted, serves its descriptor and icon from the bundle
    private Optional<ApplicationUrlResolver> findInactiveResolver( final ApplicationKey applicationKey )
    {
        return findBundle( applicationKey ).map( factory::createInactiveUrlResolver );
    }

    // an application the application filter of this cluster node excludes is listed here and nothing more: its persisted descriptor
    // and icon are served, its schema is not, whether the application has a bundle on the other cluster nodes or is codeless
    private Optional<ApplicationUrlResolver> findPersistedResolver( final ApplicationKey applicationKey )
    {
        final Node applicationNode =
            ApplicationHelper.runAsAdmin( () -> nodeService.getByPath( ApplicationRepoServiceImpl.applicationNodePath( applicationKey ) ) );
        if ( applicationNode == null || applicationNode.data().getString( SchemaNodePropertyNames.DESCRIPTOR ) == null )
        {
            return Optional.empty();
        }
        final ApplicationUrlResolver resolver = ApplicationFactory.createPersistedSchemaResolver( applicationKey, nodeService );
        return Optional.of( appFilterService.accept( applicationKey )
                                ? resolver
                                : new FilteredApplicationUrlResolver( resolver, () -> SchemaResourcePaths::isAppDescriptorOrIconPath ) );
    }

    private Optional<Map.Entry<Bundle, ApplicationAdaptor>> findActiveEntry( final ApplicationKey applicationKey )
    {
        return entries( applicationKey ).filter( bundleEntry -> bundleEntry.getKey().getState() == Bundle.ACTIVE ).findAny();
    }

    private Stream<Map.Entry<Bundle, ApplicationAdaptor>> entries( final ApplicationKey applicationKey )
    {
        return bundleTracker.getTracked()
            .entrySet()
            .stream()
            .filter( bundleEntry -> applicationKey.equals( ApplicationHelper.getApplicationKey( bundleEntry.getKey() ) ) );
    }

    private static class Customizer
        implements BundleTrackerCustomizer<ApplicationAdaptor>
    {
        private final ApplicationFactory factory;

        private Customizer( final ApplicationFactory factory )
        {
            this.factory = factory;
        }

        @Override
        public ApplicationImpl addingBundle( final Bundle bundle, final BundleEvent event )
        {
            if ( ApplicationBundleUtils.isApplication( bundle ) )
            {
                LOG.debug( "Creating new application instance from bundle {} {}", ApplicationBundleUtils.getApplicationName( bundle ),
                           bundle.getBundleId() );
                return factory.create( bundle );
            }
            else
            {
                return null;
            }
        }

        @Override
        public void modifiedBundle( final Bundle bundle, final BundleEvent event, final ApplicationAdaptor object )
        {
        }

        @Override
        public void removedBundle( final Bundle bundle, final BundleEvent event, final ApplicationAdaptor object )
        {
        }
    }
}