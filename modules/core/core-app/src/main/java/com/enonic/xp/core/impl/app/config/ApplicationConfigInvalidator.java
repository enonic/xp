package com.enonic.xp.core.impl.app.config;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.framework.BundleListener;
import org.osgi.framework.Constants;
import org.osgi.framework.ServiceRegistration;
import org.osgi.service.cm.ManagedService;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.osgi.util.tracker.BundleTracker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.enonic.xp.core.impl.app.ApplicationRegistry;
import com.enonic.xp.core.internal.ApplicationBundleUtils;
import com.enonic.xp.core.internal.Dictionaries;

@NullMarked
@Component(immediate = true)
public class ApplicationConfigInvalidator
{
    private static final Logger LOG = LoggerFactory.getLogger( ApplicationConfigInvalidator.class );

    private final BundleTracker<Registration> tracker;

    @Activate
    public ApplicationConfigInvalidator( final BundleContext context, @Reference final ApplicationRegistry applicationRegistry )
    {
        this.tracker = new BundleTracker<>( context, Bundle.STARTING | Bundle.ACTIVE, null )
        {
            @Override
            public @Nullable Registration addingBundle( final Bundle bundle, final @Nullable BundleEvent event )
            {
                if ( !ApplicationBundleUtils.isApplication( bundle ) )
                {
                    return null;
                }

                final Registration registration = new Registration( context, bundle, applicationRegistry );
                registration.open();
                return registration;
            }

            @Override
            public void removedBundle( final Bundle bundle, final @Nullable BundleEvent event, final Registration registration )
            {
                registration.close();
            }
        };
    }

    @Activate
    public void activate()
    {
        tracker.open();
    }

    @Deactivate
    public void deactivate()
    {
        tracker.close();
    }

    private static final class Registration
        implements BundleListener
    {
        private final Bundle bundle;

        private final BundleContext listenerContext;

        private final ApplicationConfigReloader reloader;

        private @Nullable ServiceRegistration<ManagedService> service;

        private boolean closed;

        Registration( final BundleContext listenerContext, final Bundle bundle, final ApplicationRegistry applicationRegistry )
        {
            this.bundle = bundle;
            this.listenerContext = listenerContext;
            this.reloader = new ApplicationConfigReloader( bundle, applicationRegistry );
        }

        void open()
        {
            listenerContext.addBundleListener( this );
            registerIfActive();
        }

        @Override
        public void bundleChanged( final BundleEvent event )
        {
            if ( event.getType() == BundleEvent.STARTED && event.getBundle() == bundle )
            {
                registerIfActive();
            }
        }

        private synchronized void registerIfActive()
        {
            if ( closed || service != null || bundle.getState() != Bundle.ACTIVE )
            {
                return;
            }

            listenerContext.removeBundleListener( this );
            final String appName = ApplicationBundleUtils.getApplicationName( bundle );
            LOG.debug( "Register app {} config reloader for bundle {}", appName, bundle.getBundleId() );
            final BundleContext appContext = bundle.getBundleContext();
            service = appContext.registerService( ManagedService.class, reloader, Dictionaries.of( Constants.SERVICE_PID, appName ) );
            if ( closed && bundle.getBundleContext() == appContext )
            {
                service.unregister();
            }
        }

        synchronized void close()
        {
            closed = true;
            if ( service == null )
            {
                listenerContext.removeBundleListener( this );
            }
            else
            {
                LOG.debug( "Unregister app config reloader for bundle {}", bundle.getBundleId() );
                service.unregister();
            }
        }
    }
}
