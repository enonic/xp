package com.enonic.xp.script.impl.service;

import java.io.Closeable;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.jspecify.annotations.NullMarked;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceEvent;
import org.osgi.framework.ServiceListener;
import org.osgi.framework.ServiceReference;

import static java.util.Objects.requireNonNull;

@NullMarked
public final class ServiceRegistryImpl
    implements ServiceRegistry, Closeable
{
    private final BundleContext context;

    private final ConcurrentMap<ServiceReference<?>, Object> services = new ConcurrentHashMap<>();

    private final ServiceListener listener = this::serviceChanged;

    private volatile boolean listening;

    private volatile boolean closed;

    private volatile long removals;

    public ServiceRegistryImpl( final BundleContext bundleContext )
    {
        this.context = requireNonNull( bundleContext );
    }

    @Override
    public <T> ServiceRef<T> getService( final Class<T> type )
    {
        return () -> resolve( type );
    }

    private synchronized void listen()
    {
        if ( !listening && !closed )
        {
            context.addServiceListener( listener );
            listening = true;
        }
    }

    private <T> T resolve( final Class<T> type )
    {
        if ( !listening )
        {
            listen();
        }

        while ( !closed )
        {
            final long removalsAtLookup = removals;
            final ServiceReference<T> ref = context.getServiceReference( type );
            if ( ref == null )
            {
                break;
            }
            final Object cached = services.get( ref );
            if ( cached != null )
            {
                return type.cast( cached );
            }

            final T service = context.getService( ref );
            if ( service == null )
            {
                break;
            }

            boolean retained = false;
            try
            {
                retained = retain( type, ref, service, removalsAtLookup );
                if ( retained )
                {
                    return service;
                }
            }
            finally
            {
                if ( !retained )
                {
                    context.ungetService( ref );
                }
            }
        }

        if ( closed )
        {
            throw new IllegalStateException( "Script service registry is closed" );
        }
        throw new IllegalArgumentException( "Service [" + type.getName() + "] not found" );
    }

    private <T> boolean retain( final Class<T> type, final ServiceReference<T> ref, final T service, final long removalsAtLookup )
    {
        long observedRemovals = removalsAtLookup;
        do
        {
            synchronized ( this )
            {
                if ( closed )
                {
                    return false;
                }
                if ( observedRemovals == removals )
                {
                    return services.putIfAbsent( ref, service ) == null;
                }
                observedRemovals = removals;
            }
        }
        while ( ref.equals( context.getServiceReference( type ) ) );
        return false;
    }

    private void serviceChanged( final ServiceEvent event )
    {
        if ( event.getType() == ServiceEvent.UNREGISTERING )
        {
            final var ref = event.getServiceReference();
            synchronized ( this )
            {
                removals++;
                if ( services.remove( ref ) == null )
                {
                    return;
                }
            }
            context.ungetService( ref );
        }
    }

    @Override
    public void close()
    {
        final List<ServiceReference<?>> refs;
        synchronized ( this )
        {
            if ( closed )
            {
                return;
            }
            closed = true;
            refs = List.copyOf( services.keySet() );
            services.clear();
        }
        if ( listening )
        {
            context.removeServiceListener( listener );
        }
        refs.forEach( context::ungetService );
    }
}
