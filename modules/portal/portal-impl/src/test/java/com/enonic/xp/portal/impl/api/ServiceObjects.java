package com.enonic.xp.portal.impl.api;

import org.osgi.framework.ServiceReference;
import org.osgi.service.component.ComponentServiceObjects;

import static org.mockito.Mockito.mock;

public final class ServiceObjects
{
    private ServiceObjects()
    {
    }

    @SuppressWarnings("unchecked")
    public static <T> ComponentServiceObjects<T> of( final T service )
    {
        final ServiceReference<T> reference = mock( ServiceReference.class );
        return new ComponentServiceObjects<>()
        {
            @Override
            public T getService()
            {
                return service;
            }

            @Override
            public void ungetService( final T service )
            {
            }

            @Override
            public ServiceReference<T> getServiceReference()
            {
                return reference;
            }
        };
    }
}
