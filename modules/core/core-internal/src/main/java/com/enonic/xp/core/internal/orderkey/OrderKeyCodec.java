package com.enonic.xp.core.internal.orderkey;

import java.time.Instant;
import java.util.regex.Pattern;

import org.jspecify.annotations.NullMarked;

/**
 * Allocates lexicographically sorted fractional keys. A key ends with a discriminator between two delimiters.
 * Different discriminators distinguish keys allocated independently between the same anchors.
 */
@NullMarked
public final class OrderKeyCodec
{
    private static final String ALPHABET = "-./0123456789:_abcdefghijklmnopqrstuvwxyz";

    private static final char SEPARATOR = '/';

    private static final int RADIX = ALPHABET.length();

    private static final char ZERO = ALPHABET.charAt( 0 );

    private static final int MAX_POSITION_LENGTH = 512;

    private static final Pattern DISCRIMINATOR = Pattern.compile( "[a-z0-9_.:-]{1,256}" );

    private static final int INSTANT_DIGITS = 9;

    private static final long MAX_SECONDS = 78_364_164_095L;

    public String initial( final Instant instant, final String discriminator )
    {
        requireValidDiscriminator( discriminator );
        final long seconds = instant.getEpochSecond();
        if ( seconds < 0 || seconds >= MAX_SECONDS )
        {
            throw new IllegalArgumentException( "Instant out of order key range: " + instant );
        }

        long remaining = MAX_SECONDS * 1000 - instant.toEpochMilli();
        final char[] position = new char[INSTANT_DIGITS];
        for ( int i = position.length - 1; i >= 0; i-- )
        {
            position[i] = ALPHABET.charAt( (int) ( remaining % RADIX ) );
            remaining /= RADIX;
        }
        return key( new String( position ), discriminator );
    }

    public String between( final String lower, final String upper, final String discriminator )
    {
        requireValidDiscriminator( discriminator );
        requireValidKey( lower );
        requireValidKey( upper );
        if ( lower.compareTo( upper ) >= 0 )
        {
            throw new IllegalArgumentException( "Anchors out of order" );
        }
        return key( interiorPosition( lower, upper ), discriminator );
    }

    public String after( final String anchor, final String discriminator )
    {
        return edge( anchor, discriminator, 1 );
    }

    public String before( final String anchor, final String discriminator )
    {
        return edge( anchor, discriminator, -1 );
    }

    public static String requireValidKey( final String key )
    {
        positionEnd( key );
        return key;
    }

    private String edge( final String anchor, final String discriminator, final int step )
    {
        requireValidDiscriminator( discriminator );
        final int length = Math.max( positionEnd( anchor ), INSTANT_DIGITS );
        final char[] position = new char[length];
        for ( int i = 0; i < length; i++ )
        {
            position[i] = i < anchor.length() ? anchor.charAt( i ) : ZERO;
        }
        for ( int i = length - 1; i >= 0; i-- )
        {
            final int digit = ALPHABET.indexOf( position[i] ) + step;
            if ( digit >= 0 && digit < RADIX )
            {
                position[i] = ALPHABET.charAt( digit );
                return key( new String( position ), discriminator );
            }
            position[i] = ALPHABET.charAt( step > 0 ? 0 : RADIX - 1 );
        }
        return key( step > 0 ? interiorPosition( anchor, "" ) : interiorPosition( "", anchor ), discriminator );
    }

    private static String interiorPosition( final String lower, final String upper )
    {
        final StringBuilder position = new StringBuilder();
        boolean upperUnbounded = upper.isEmpty();
        for ( int i = 0; i < MAX_POSITION_LENGTH; i++ )
        {
            final int low = digitAt( lower, i );
            final int high = upperUnbounded ? RADIX : digitAt( upper, i );
            if ( high - low > 1 )
            {
                return position.append( ALPHABET.charAt( ( low + high ) / 2 ) ).toString();
            }
            position.append( ALPHABET.charAt( low ) );
            upperUnbounded |= low < high;
        }
        throw new IllegalStateException( "Order key space exhausted at this spot" );
    }

    private static int digitAt( final String key, final int index )
    {
        return index < key.length() ? ALPHABET.indexOf( key.charAt( index ) ) : 0;
    }

    private static int positionEnd( final String key )
    {
        final int discriminatorEnd = key.length() - 1;
        final int end = key.lastIndexOf( SEPARATOR, discriminatorEnd - 1 );
        if ( end < 1 || end > MAX_POSITION_LENGTH || key.charAt( discriminatorEnd ) != SEPARATOR ||
            !DISCRIMINATOR.matcher( key ).region( end + 1, discriminatorEnd ).matches() )
        {
            throw new IllegalArgumentException( "Invalid order key" );
        }
        for ( int i = 0; i < end; i++ )
        {
            if ( ALPHABET.indexOf( key.charAt( i ) ) < 0 )
            {
                throw new IllegalArgumentException( "Invalid order key digit" );
            }
        }
        return end;
    }

    private static void requireValidDiscriminator( final String discriminator )
    {
        if ( !DISCRIMINATOR.matcher( discriminator ).matches() )
        {
            throw new IllegalArgumentException( "Invalid order key discriminator" );
        }
    }

    private static String key( final String position, final String discriminator )
    {
        return position + SEPARATOR + discriminator + SEPARATOR;
    }
}
