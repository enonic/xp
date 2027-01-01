package com.enonic.xp.core.internal.cache;

import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ScopedCacheTest
{
    @Test
    void nothing_is_remembered_outside_block()
    {
        ScopedCache.remember( "repo", "key", "value" );

        assertThat( ScopedCache.find( "repo", "key" ) ).isEmpty();
    }

    @Test
    void forget_and_forget_all()
        throws Exception
    {
        ScopedCache.cached( _ -> true, () -> {
            ScopedCache.remember( "repo", "a", 1 );
            ScopedCache.remember( "repo", "b", 2 );
            ScopedCache.remember( "repo", "c", 3 );

            ScopedCache.forget( "a" );
            assertThat( ScopedCache.find( "repo", "a" ) ).isEmpty();
            assertThat( ScopedCache.find( "repo", "b" ) ).contains( 2 );

            ScopedCache.forgetAll();
            assertThat( ScopedCache.find( "repo", "b" ) ).isEmpty();
            return null;
        } );
    }

    @Test
    void forget_works_in_uncached_block()
        throws Exception
    {
        ScopedCache.cached( _ -> true, () -> {
            ScopedCache.remember( "repo", "key", "value" );
            ScopedCache.uncached( () -> {
                ScopedCache.forget( "key" );
                return null;
            } );
            assertThat( ScopedCache.find( "repo", "key" ) ).isEmpty();
            return null;
        } );
    }

    @Test
    void size_is_limited()
        throws Exception
    {
        ScopedCache.cached( _ -> true, () -> {
            IntStream.range( 0, 10_001 ).forEach( i -> ScopedCache.remember( "repo", i, i ) );

            assertThat( ScopedCache.find( "repo", 9_999 ) ).contains( 9_999 );
            assertThat( ScopedCache.find( "repo", 10_000 ) ).isEmpty();
            return null;
        } );
    }
}
