package com.enonic.xp.node;

import java.util.concurrent.Callable;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.core.internal.cache.ScopedCache;
import com.enonic.xp.util.Exceptions;
import com.enonic.xp.util.GlobPatternMatcher;

/**
 * Provides a thread-bound cache of node lookups for the duration of a block of code. It is intended for operations that
 * repeatedly read the same nodes, such as the rendering of a page.
 * <p>
 * Within a cached block, a node that has already been read may be returned in the state in which it was first read, even if it has
 * since been modified by another thread or cluster member. Likewise, a node that was found to be absent may continue to be reported
 * as absent. Modifications performed by the current thread are visible immediately. Permissions are evaluated on every read.
 * <p>
 * The cache is confined to the current thread and is discarded upon completion of the outermost cached block. Its capacity is
 * limited; once the capacity is reached, additional lookups return current data.
 * <p>
 * Modifications that depend on the current data of a node must be performed within the editor supplied to
 * {@link NodeService#update(UpdateNodeParams)}. The editor always receives the current state of the node.
 */
@NullMarked
public final class NodeCache
{
    private NodeCache()
    {
    }

    /**
     * Executes the specified callable with caching of node lookups enabled for the repositories whose identifiers match the specified
     * pattern.
     * <p>
     * In the pattern, {@code *} matches exactly one dot-separated segment of the identifier, and {@code **} matches any number of
     * segments. For example, {@code com.enonic.cms.*} matches the repositories of all projects.
     * <p>
     * If invoked within another cached block, the matching repositories are added to those for which caching is already enabled.
     * If invoked within {@link #uncached(Callable)}, this method does not enable caching.
     *
     * @param repositories the pattern to match repository identifiers against
     * @param callable the callable to execute
     * @param <T> the type of the result
     * @return the result of the callable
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
     * Executes the specified callable with caching of node lookups disabled. All lookups performed by the callable return current
     * data, including when this method is invoked within a cached block.
     *
     * @param callable the callable to execute
     * @param <T> the type of the result
     * @return the result of the callable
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
