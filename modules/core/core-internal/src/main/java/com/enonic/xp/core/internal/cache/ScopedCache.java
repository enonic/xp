package com.enonic.xp.core.internal.cache;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Predicate;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public final class ScopedCache
{
    private static final int MAX_SIZE = 10_000;

    private static final ScopedValue<ScopedCache> CURRENT = ScopedValue.newInstance();

    private final Map<Object, Object> entries;

    private final Predicate<String> repositories;

    private final Map<String, Boolean> covered = new HashMap<>();

    private final boolean bypassed;

    private ScopedCache( final Map<Object, Object> entries, final Predicate<String> repositories, final boolean bypassed )
    {
        this.entries = entries;
        this.repositories = repositories;
        this.bypassed = bypassed;
    }

    public static <T extends @Nullable Object> T cached( final Predicate<String> repositories, final Callable<T> callable )
        throws Exception
    {
        if ( !CURRENT.isBound() )
        {
            return bind( new ScopedCache( new HashMap<>(), repositories, false ), callable );
        }
        final ScopedCache outer = CURRENT.get();
        return outer.bypassed
            ? callable.call()
            : bind( new ScopedCache( outer.entries, outer.repositories.or( repositories ), false ), callable );
    }

    public static <T extends @Nullable Object> T uncached( final Callable<T> callable )
        throws Exception
    {
        return CURRENT.isBound() && !CURRENT.get().bypassed
            ? bind( new ScopedCache( CURRENT.get().entries, CURRENT.get().repositories, true ), callable )
            : callable.call();
    }

    public static Optional<Object> find( final String repository, final Object key )
    {
        return covers( repository ) ? Optional.ofNullable( CURRENT.get().entries.get( key ) ) : Optional.empty();
    }

    public static void remember( final String repository, final Object key, final Object value )
    {
        if ( covers( repository ) && CURRENT.get().entries.size() < MAX_SIZE )
        {
            CURRENT.get().entries.put( key, value );
        }
    }

    public static void forget( final Object key )
    {
        if ( CURRENT.isBound() )
        {
            CURRENT.get().entries.remove( key );
        }
    }

    public static void forgetAll()
    {
        if ( CURRENT.isBound() )
        {
            CURRENT.get().entries.clear();
        }
    }

    private static boolean covers( final String repository )
    {
        return CURRENT.isBound() && !CURRENT.get().bypassed &&
            CURRENT.get().covered.computeIfAbsent( repository, CURRENT.get().repositories::test );
    }

    private static <T extends @Nullable Object> T bind( final ScopedCache cache, final Callable<T> callable )
        throws Exception
    {
        return ScopedValue.where( CURRENT, cache ).call( callable::call );
    }
}
