package com.enonic.xp.node;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.google.common.base.Preconditions;
import com.google.common.base.Utf8;
import com.google.common.collect.ImmutableMap;

import com.enonic.xp.util.GenericValue;

public final class Attributes
{
    private static final int MAX_KEY_BYTES = 32_766;

    private final ImmutableMap<String, GenericValue> attrs;

    private Attributes( final ImmutableMap<String, GenericValue> list )
    {
        this.attrs = list;
    }

    public Set<Map.Entry<String, GenericValue>> entrySet()
    {
        return attrs.entrySet();
    }

    public GenericValue get( final String key )
    {
        return attrs.get( key );
    }

    @Override
    public boolean equals( final Object o )
    {
        return o instanceof final Attributes that && Objects.equals( attrs, that.attrs );
    }

    @Override
    public int hashCode()
    {
        return Objects.hashCode( attrs );
    }

    public static Builder create()
    {
        return new Builder();
    }

    public static class Builder
    {
        private final ImmutableMap.Builder<String, GenericValue> builder = ImmutableMap.builder();

        /**
         * Adds an attribute.
         *
         * @param key   attribute key, at most 32766 bytes in UTF-8
         * @param value attribute value
         * @return this builder
         * @throws IllegalArgumentException if the key is too long or has an unpaired surrogate
         */
        public Builder attribute( final String key, final GenericValue value )
        {
            checkKey( key );
            builder.put( key, value );
            return this;
        }

        /**
         * Adds all given attributes.
         *
         * @param values attributes to add, each key at most 32766 bytes in UTF-8
         * @return this builder
         * @throws IllegalArgumentException if a key is too long or has an unpaired surrogate
         */
        public Builder addAll( final Iterable<Map.Entry<String, GenericValue>> values )
        {
            for ( var value : values )
            {
                attribute( value.getKey(), value.getValue() );
            }
            return this;
        }

        public Attributes build()
        {
            return new Attributes( builder.buildOrThrow() );
        }

        public Attributes buildKeepingLast()
        {
            return new Attributes( builder.buildKeepingLast() );
        }

        private static void checkKey( final String key )
        {
            Preconditions.checkArgument( Utf8.encodedLength( key ) <= MAX_KEY_BYTES, "Attribute key cannot be longer than %s bytes",
                                         MAX_KEY_BYTES );
        }
    }
}
