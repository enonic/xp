package com.enonic.xp.node;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

import com.enonic.xp.core.internal.cache.ScopedCache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NodeCacheTest
{
    @Test
    void only_matching_repositories_are_cached()
    {
        NodeCache.cached( "com.enonic.cms.*", () -> {
            assertThat( isCached( "com.enonic.cms.default" ) ).isTrue();
            assertThat( isCached( "com.enonic.cms.my-project" ) ).isTrue();
            assertThat( isCached( "com.enonic.cms.more.parts" ) ).isFalse();
            assertThat( isCached( "system-repo" ) ).isFalse();
            return null;
        } );
        NodeCache.cached( "com.enonic.**", () -> {
            assertThat( isCached( "com.enonic.cms.more.parts" ) ).isTrue();
            return null;
        } );
    }

    @Test
    void nested_block_adds_repositories()
    {
        NodeCache.cached( "first", () -> {
            ScopedCache.remember( "first", "key", "value" );
            NodeCache.cached( "second", () -> {
                assertThat( ScopedCache.find( "first", "key" ) ).contains( "value" );
                assertThat( isCached( "second" ) ).isTrue();
                return null;
            } );
            assertThat( isCached( "second" ) ).isFalse();
            return null;
        } );
    }

    @Test
    void uncached()
    {
        NodeCache.cached( "repo", () -> {
            ScopedCache.remember( "repo", "key", "value" );
            NodeCache.uncached( () -> {
                assertThat( ScopedCache.find( "repo", "key" ) ).isEmpty();
                NodeCache.cached( "repo", () -> {
                    assertThat( isCached( "repo" ) ).isFalse();
                    return null;
                } );
                return null;
            } );
            assertThat( ScopedCache.find( "repo", "key" ) ).contains( "value" );
            return null;
        } );
    }

    @Test
    void cache_ends_with_block()
    {
        NodeCache.cached( "repo", () -> {
            ScopedCache.remember( "repo", "key", "value" );
            return null;
        } );

        final boolean found = NodeCache.cached( "repo", () -> ScopedCache.find( "repo", "key" ).isPresent() );

        assertThat( found ).isFalse();
    }

    @Test
    void other_thread_is_not_cached()
    {
        final boolean cached = NodeCache.cached( "repo", () -> CompletableFuture.supplyAsync( () -> isCached( "repo" ) ).get() );

        assertThat( cached ).isFalse();
    }

    @Test
    void result_is_returned()
    {
        assertThat( NodeCache.<String>cached( "repo", () -> "result" ) ).isEqualTo( "result" );
        assertThat( NodeCache.<String>uncached( () -> "result" ) ).isEqualTo( "result" );
    }

    @Test
    void exceptions_reach_caller()
    {
        final IOException checked = new IOException();
        final IllegalStateException unchecked = new IllegalStateException();

        assertThatThrownBy( () -> NodeCache.cached( "repo", () -> {
            throw checked;
        } ) ).isSameAs( checked );
        assertThatThrownBy( () -> NodeCache.cached( "repo", () -> NodeCache.uncached( () -> {
            throw unchecked;
        } ) ) ).isSameAs( unchecked );
        assertThat( isCached( "repo" ) ).isFalse();
    }

    private static boolean isCached( final String repository )
    {
        ScopedCache.remember( repository, "probe", true );
        return ScopedCache.find( repository, "probe" ).isPresent();
    }
}
