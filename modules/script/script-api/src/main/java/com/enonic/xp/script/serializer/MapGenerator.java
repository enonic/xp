package com.enonic.xp.script.serializer;

import java.util.function.Supplier;

public interface MapGenerator
{
    MapGenerator map();

    MapGenerator map( String key );

    MapGenerator array();

    MapGenerator array( String key );

    MapGenerator value( Object value );

    MapGenerator value( String key, Object value );

    MapGenerator rawValue( Object value );

    MapGenerator rawValue( String key, Object value );

    /**
     * Adds a lazily evaluated value under the given key.
     * <p>
     * The supplier is invoked when the value is first read, and its result is cached. A value that is assigned before
     * it is read never invokes the supplier. If the supplier throws, the exception propagates to the reader, and the
     * next read invokes the supplier again. The supplier may return any value accepted by
     * {@link #value(String, Object)}; a {@code null} result reads as a missing value.
     * <p>
     * A generator without support for lazy values invokes the supplier immediately.
     *
     * @param key   the key of the value
     * @param value the supplier of the value
     * @return this generator
     */
    default MapGenerator lazyValue( final String key, final Supplier<?> value )
    {
        return value( key, value.get() );
    }

    MapGenerator end();
}
