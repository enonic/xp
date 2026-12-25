package com.enonic.xp.script.bean;

import java.util.function.Function;
import java.util.function.Supplier;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.resource.ResourceKey;

/**
 * Provides the script resource, bindings and services available to a script bean.
 */
public interface BeanContext
{
    /**
     * Returns the application containing the script.
     */
    ApplicationKey getApplicationKey();

    /**
     * Returns the script resource that created the bean.
     */
    ResourceKey getResourceKey();

    /**
     * Returns a supplier for the script binding of the given type.
     */
    <T> Supplier<T> getBinding( Class<T> type );

    /**
     * Returns a supplier that looks up the service on each call. Prefer {@link #withService}
     * when the service is needed for a single operation.
     */
    <T> Supplier<T> getService( Class<T> type );

    /**
     * Runs the action synchronously with the current service of the given type. XP releases
     * the service when the action returns or throws. Keep all use of the service inside the action.
     *
     * @return the action's result, which may be {@code null}
     * @throws IllegalArgumentException if the service is unavailable
     */
    @NullMarked
    default <T, R extends @Nullable Object> R withService( Class<T> type, Function<? super T, ? extends R> action )
    {
        return action.apply( getService( type ).get() );
    }
}
