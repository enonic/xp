package com.enonic.xp.node;

import java.util.concurrent.Callable;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.core.internal.cache.ScopedCache;
import com.enonic.xp.util.Exceptions;
import com.enonic.xp.util.GlobPatternMatcher;

/**
 * Caches node lookups while a block of code runs. Use it around code that reads the same nodes many times, such as rendering a page.
 * <p>
 * A node that has been read in the block may stay as it was first read when another thread or server changes it.
 * A node that was missing may stay missing. Changes made by the current thread are visible right away.
 * Permissions are checked on every read.
 * <p>
 * The cache belongs to the current thread and ends with the outermost cached block. Its size is limited:
 * when it is full, further lookups read current data.
 * <p>
 * To change a node based on its current data, make the change in the editor given to {@link NodeService#update(UpdateNodeParams)}.
 * The editor always receives a freshly read node.
 */
@NullMarked
public final class NodeCache
{
    private NodeCache()
    {
    }

    /**
     * Runs the callable and caches its node lookups in repositories with a matching id.
     * In the pattern {@code *} matches one dot-separated part of the id and {@code **} matches any number of parts:
     * {@code com.enonic.cms.*} matches the repositories of all projects.
     * <p>
     * Inside another cached block, the matching repositories are added to those already cached.
     * Inside {@link #uncached(Callable)} lookups stay uncached.
     *
     * @param repositories pattern for repository ids
     * @param callable code to run
     * @param <T> type of the result
     * @return result of the callable
     */
    public static <T extends @Nullable Object> T cached( final String repositories, final Callable<T> callable )
    {
        try
        {
            return ScopedCache.cached( repositoryId -> GlobPatternMatcher.match( repositories, repositoryId, "." ), callable );
        }
        catch ( final Exception e )
        {
            throw Exceptions.unchecked( e );
        }
    }

    /**
     * Runs the callable with node lookups that read current data, also inside a cached block.
     *
     * @param callable code to run
     * @param <T> type of the result
     * @return result of the callable
     */
    public static <T extends @Nullable Object> T uncached( final Callable<T> callable )
    {
        try
        {
            return ScopedCache.uncached( callable );
        }
        catch ( final Exception e )
        {
            throw Exceptions.unchecked( e );
        }
    }
}
