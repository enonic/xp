package com.enonic.xp.script.impl.service;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.Constants;
import org.osgi.framework.ServiceFactory;
import org.osgi.framework.ServiceRegistration;

import com.enonic.xp.core.impl.app.BundleBasedTest;
import com.enonic.xp.core.internal.Dictionaries;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;

@NullMarked
class ServiceRegistryImplTest
    extends BundleBasedTest
{
    @Test
    void releasesUsesAcrossSuppliersOnClose()
    {
        final var context = getBundleContext();
        final var service = mock( Runnable.class );
        final var ref = context.registerService( Runnable.class, service, null ).getReference();

        try (var registry = new ServiceRegistryImpl( context ))
        {
            final var supplier = registry.getService( Runnable.class );
            assertSame( service, supplier.get() );
            assertSame( service, supplier.get() );
            assertSame( service, registry.getService( Runnable.class ).get() );
            assertNotNull( ref.getUsingBundles() );
        }

        assertNull( ref.getUsingBundles() );
    }

    @Test
    void followsAvailabilityAndRanking()
    {
        final var context = getBundleContext();
        try (var registry = new ServiceRegistryImpl( context ))
        {
            final var supplier = registry.getService( Runnable.class );
            assertThatThrownBy( supplier::get ).isInstanceOf( IllegalArgumentException.class );

            final var first = mock( Runnable.class );
            context.registerService( Runnable.class, first, null );
            assertSame( first, supplier.get() );

            final var second = mock( Runnable.class );
            final var preferred = context.registerService( Runnable.class, second, Dictionaries.of( Constants.SERVICE_RANKING, 1 ) );
            assertSame( second, supplier.get() );
            preferred.setProperties( Dictionaries.of( Constants.SERVICE_RANKING, -1 ) );
            assertSame( first, supplier.get() );
            preferred.setProperties( Dictionaries.of( Constants.SERVICE_RANKING, 1 ) );
            assertSame( second, supplier.get() );
            preferred.unregister();
            assertSame( first, supplier.get() );
        }
    }

    @Test
    void retainsServiceWhenFactoryUnregistersAnotherService()
    {
        final var context = getBundleContext();
        final var service = mock( Runnable.class );
        context.registerService( Runnable.class, new ServiceFactory<Runnable>()
        {
            private boolean created;

            @Override
            public Runnable getService( final Bundle bundle, final ServiceRegistration<Runnable> registration )
            {
                if ( created )
                {
                    throw new AssertionError( "Service acquired twice" );
                }
                created = true;
                context.registerService( CharSequence.class, "temporary", null ).unregister();
                return service;
            }

            @Override
            public void ungetService( final Bundle bundle, final ServiceRegistration<Runnable> registration, final Runnable instance )
            {
            }
        }, null );

        try (var registry = new ServiceRegistryImpl( context ))
        {
            assertSame( service, registry.getService( Runnable.class ).get() );
        }
    }
}
