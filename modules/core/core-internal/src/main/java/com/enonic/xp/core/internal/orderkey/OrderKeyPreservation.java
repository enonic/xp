package com.enonic.xp.core.internal.orderkey;

import java.util.function.Function;

import org.jspecify.annotations.NullMarked;

@NullMarked
public final class OrderKeyPreservation
{
    private static final ScopedValue<Object> PRESERVED_REQUEST = ScopedValue.newInstance();

    private OrderKeyPreservation()
    {
    }

    public static <P, R> R preserve( final P params, final Function<P, R> operation )
    {
        return ScopedValue.where( PRESERVED_REQUEST, params ).call( () -> operation.apply( params ) );
    }

    public static boolean preserves( final Object params )
    {
        return PRESERVED_REQUEST.isBound() && PRESERVED_REQUEST.get() == params;
    }
}
