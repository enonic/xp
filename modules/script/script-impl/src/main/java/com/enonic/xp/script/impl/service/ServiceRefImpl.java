package com.enonic.xp.script.impl.service;

import java.util.function.Function;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;

@NullMarked
final class ServiceRefImpl<T>
    implements ServiceRef<T>
{
    private final Class<T> type;

    private final BundleContext bundleContext;

    ServiceRefImpl( final Class<T> type, final BundleContext bundleContext )
    {
        this.type = type;
        this.bundleContext = bundleContext;
    }

    @Override
    public T get()
    {
        return acquire( this.bundleContext.getServiceReference( this.type ) );
    }

    @Override
    public <R extends @Nullable Object> R withService( final Function<? super T, ? extends R> action )
    {
        final ServiceReference<T> ref = this.bundleContext.getServiceReference( this.type );
        final T service = acquire( ref );
        try
        {
            return action.apply( service );
        }
        finally
        {
            this.bundleContext.ungetService( ref );
        }
    }

    private T acquire( final @Nullable ServiceReference<T> ref )
    {
        final T service = ref == null ? null : this.bundleContext.getService( ref );
        if ( service == null )
        {
            throw new IllegalArgumentException( "Service [" + this.type.getName() + "] not found" );
        }
        return service;
    }
}
