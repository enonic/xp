package com.enonic.xp.core.impl.app.config;

import java.util.Collection;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.osgi.framework.AllServiceListener;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.framework.BundleException;
import org.osgi.framework.Constants;
import org.osgi.framework.FrameworkEvent;
import org.osgi.framework.InvalidSyntaxException;
import org.osgi.framework.ServiceEvent;
import org.osgi.framework.ServiceReference;
import org.osgi.framework.SynchronousBundleListener;
import org.osgi.service.cm.ManagedService;

import com.enonic.xp.core.impl.app.ApplicationRegistry;
import com.enonic.xp.core.impl.app.BundleBasedTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

class ApplicationConfigInvalidatorTest
    extends BundleBasedTest
{
    @Test
    void configuresTheApplicationAfterSynchronousStartListenersOnEveryStart()
        throws Exception
    {
        final BundleContext bundleContext = getBundleContext();

        final ApplicationConfigInvalidator service =
            new ApplicationConfigInvalidator( bundleContext, mock( ApplicationRegistry.class, withSettings().stubOnly() ) );

        service.activate();

        final String appName = "app1";

        final Bundle bundle = deploy( appName, newBundle( appName, true ) );
        final var serviceAvailableAtRegistration = new LinkedBlockingQueue<Boolean>();
        bundleContext.addServiceListener( (AllServiceListener) event -> {
            if ( event.getType() == ServiceEvent.REGISTERED )
            {
                final var reference = bundleContext.getServiceReference( Runnable.class );
                serviceAvailableAtRegistration.add( reference != null && reference.getBundle() == bundle );
            }
        }, "(" + Constants.SERVICE_PID + "=" + appName + ")" );

        bundleContext.addBundleListener( (SynchronousBundleListener) event -> {
            if ( event.getType() == BundleEvent.STARTED && event.getBundle() == bundle )
            {
                bundle.getBundleContext().registerService( Runnable.class, mock( Runnable.class ), null );
            }
        } );

        assertIterableEquals( Collections.emptyList(), getManagedServiceReferences( bundleContext, appName ),
                              "Must be no ManagedService before bundle starts" );

        bundle.start();

        assertThat( serviceAvailableAtRegistration.poll( 5, TimeUnit.SECONDS ) ).isTrue();
        assertEquals( 1, getManagedServiceReferences( bundleContext, appName ).size(),
                      "Must be one ManagedService after bundle is started" );

        bundle.stop();

        assertIterableEquals( Collections.emptyList(), getManagedServiceReferences( bundleContext, appName ),
                              "Must be no ManagedService after bundle is stopped" );

        bundle.start();

        assertThat( serviceAvailableAtRegistration.poll( 5, TimeUnit.SECONDS ) ).isTrue();
        assertEquals( 1, getManagedServiceReferences( bundleContext, appName ).size(),
                      "Must be one ManagedService after bundle is started again" );

        service.deactivate();

        assertIterableEquals( Collections.emptyList(), getManagedServiceReferences( bundleContext, appName ),
                              "Must be no ManagedService after ApplicationConfigInvalidator is deactivated " );
    }

    @Test
    void tracksAlreadyActiveApplicationsAndSkipsNonApplications()
        throws Exception
    {
        final BundleContext bundleContext = getBundleContext();

        final ApplicationConfigInvalidator service =
            new ApplicationConfigInvalidator( bundleContext, mock( ApplicationRegistry.class, withSettings().stubOnly() ) );

        final String appName = "app1";

        final String nonAppName = "nonApp";

        final Bundle bundle1 = deploy( appName, newBundle( appName, true ) );
        final Bundle bundle2 = deploy( nonAppName, newBundle( nonAppName, false ) );

        bundle1.start();
        bundle2.start();
        service.activate();

        assertEquals( 1, getManagedServiceReferences( bundleContext, appName ).size(), "Must be one ManagedService for app bundle" );

        assertIterableEquals( Collections.emptyList(), getManagedServiceReferences( bundleContext, nonAppName ),
                              "Must be no ManagedService for nonApp bundle" );

        service.deactivate();
    }

    @Test
    void aFailedStartCleansUpTheListenerAfterTheApplicationContextIsInvalidated()
        throws Exception
    {
        final BundleContext context = getBundleContext();
        final var service = new ApplicationConfigInvalidator( context, mock( ApplicationRegistry.class ) );
        service.activate();

        final Bundle bundle = deploy( "broken", newBundle( "broken", true ).setHeader( Constants.BUNDLE_ACTIVATOR, "MissingActivator" ) );
        final var uninstalled = new CompletableFuture<Void>();
        context.addFrameworkListener( event -> {
            if ( event.getType() == FrameworkEvent.ERROR )
            {
                uninstalled.completeExceptionally( event.getThrowable() );
            }
        } );
        context.addBundleListener( event -> {
            if ( event.getType() == BundleEvent.UNINSTALLED && event.getBundle() == bundle )
            {
                uninstalled.complete( null );
            }
        } );

        assertThatThrownBy( bundle::start ).isInstanceOf( BundleException.class );
        bundle.uninstall();
        uninstalled.get( 5, TimeUnit.SECONDS );
        service.deactivate();
    }

    private static Collection<ServiceReference<ManagedService>> getManagedServiceReferences( final BundleContext bundleContext,
                                                                                             final String appName )
        throws InvalidSyntaxException
    {
        return bundleContext.getServiceReferences( ManagedService.class, "(" + Constants.SERVICE_PID + "=" + appName + ")" );
    }
}
