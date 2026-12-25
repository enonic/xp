package com.enonic.xp.script.impl.service;

import java.util.function.Function;
import java.util.function.Supplier;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public interface ServiceRef<T>
    extends Supplier<T>
{
    default <R extends @Nullable Object> R withService( Function<? super T, ? extends R> action )
    {
        return action.apply( get() );
    }
}
