package com.enonic.xp.core.internal.orderkey;

import java.time.Instant;
import java.util.SplittableRandom;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class OrderKeyCodecTest
{
    private static final Instant T0 = Instant.parse( "2026-08-23T12:00:00Z" );

    private final OrderKeyCodec codec = new OrderKeyCodec();

    @Test
    void initial_sorts_newest_first_within_the_same_second()
    {
        String previous = codec.initial( T0, "a" );
        for ( int i = 1; i < 1_000; i++ )
        {
            final String next = codec.initial( T0.plusMillis( i ), "a" );
            assertThat( next.compareTo( previous ) ).isNegative();
            previous = next;
        }
    }

    @Test
    void between_keys_born_at_the_same_instant()
    {
        final String lower = codec.initial( T0, "node-a" );
        final String upper = codec.initial( T0, "node-b" );
        assertBetween( codec.between( lower, upper, "node-c" ), lower, upper );
    }

    @Test
    void between_keys_minted_independently_in_the_same_gap()
    {
        final String lower = codec.initial( T0.plusSeconds( 60 ), "lo" );
        final String upper = codec.initial( T0, "hi" );
        final String first = codec.between( lower, upper, "node-a" );
        final String second = codec.between( lower, upper, "node-b" );

        assertBetween( first, lower, upper );
        assertBetween( second, lower, upper );
        assertBetween( codec.between( first, second, "node-c" ), first, second );
    }

    @Test
    void between_stays_strictly_between_under_random_nesting()
    {
        String lower = codec.initial( T0.plusSeconds( 3600 ), "lo" );
        String upper = codec.initial( T0, "hi" );
        final SplittableRandom sides = new SplittableRandom( 1 );
        for ( int i = 0; i < 1_500; i++ )
        {
            final String id = "n" + i;
            final String picked = codec.between( lower, upper, id );
            assertBetween( picked, lower, upper );
            assertDoesNotThrow( () -> OrderKeyCodec.requireValidKey( picked ) );
            if ( sides.nextBoolean() )
            {
                lower = picked;
            }
            else
            {
                upper = picked;
            }
        }
    }

    @Test
    void refuses_to_grow_past_position_length_limit()
    {
        final String sharedPrefix = "a".repeat( 512 );
        final String lower = sharedPrefix + "/node-a/";
        final String upper = sharedPrefix + "/node-b/";

        assertThatThrownBy( () -> codec.between( lower, upper, "node-c" ) )
            .isInstanceOf( IllegalStateException.class )
            .hasMessageContaining( "space exhausted" );
    }

    @Test
    void repeated_edge_insertions_keep_key_length_stable()
    {
        String first = codec.initial( T0, "n" );
        String last = first;
        final int length = first.length();
        for ( int i = 0; i < 10_000; i++ )
        {
            final String before = codec.before( first, "n" );
            final String after = codec.after( last, "n" );
            assertThat( before.compareTo( first ) ).isNegative();
            assertThat( after.compareTo( last ) ).isPositive();
            first = before;
            last = after;
        }
        assertThat( first ).hasSize( length );
        assertThat( last ).hasSize( length );
    }

    @Test
    void before_and_after_near_the_fraction_boundaries()
    {
        final String first = "-".repeat( 9 ) + "/n/";
        final String last = "z".repeat( 9 ) + "/n/";
        assertThat( codec.before( first, "node-a" ).compareTo( first ) ).isNegative();
        assertThat( codec.after( last, "node-z" ).compareTo( last ) ).isPositive();
    }

    @Test
    void anchors_out_of_order_are_rejected()
    {
        final String newer = codec.initial( T0.plusSeconds( 60 ), "a" );
        final String older = codec.initial( T0, "b" );
        assertThatThrownBy( () -> codec.between( older, newer, "c" ) ).isInstanceOf( IllegalArgumentException.class );
    }

    @Test
    void validation_rejects_malformed_keys()
    {
        for ( final String key : new String[]{"", "a", "/x/", "a//", "a/x", "a!/x/", "a/X/", "a".repeat( 513 ) + "/x/",
            "a/" + "x".repeat( 257 ) + "/"} )
        {
            assertThatThrownBy( () -> OrderKeyCodec.requireValidKey( key ) ).isInstanceOf( IllegalArgumentException.class );
            assertThatThrownBy( () -> codec.before( key, "a" ) ).isInstanceOf( IllegalArgumentException.class );
        }
    }

    @Test
    void accepts_a_discriminator_with_maximum_length_and_punctuation()
    {
        final String id = "id-with.punctuation:_-" + "x".repeat( 234 );
        final String key = codec.initial( T0, id );
        assertThat( OrderKeyCodec.requireValidKey( key ) ).isEqualTo( key );
    }

    @Test
    void instants_outside_the_encodable_range_are_rejected()
    {
        assertThatThrownBy( () -> codec.initial( Instant.ofEpochSecond( -1 ), "a" ) ).isInstanceOf( IllegalArgumentException.class );
        assertThatThrownBy( () -> codec.initial( Instant.parse( "5000-01-01T00:00:00Z" ), "a" ) )
            .isInstanceOf( IllegalArgumentException.class );
    }

    private static void assertBetween( final String key, final String lower, final String upper )
    {
        assertThat( key.compareTo( lower ) ).isPositive();
        assertThat( key.compareTo( upper ) ).isNegative();
    }
}
