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
     * Adds a value that is produced when it is first read. The supplier returns anything
     * {@link #value(String, Object)} accepts, and a value of null reads as a missing value. A generator may also
     * produce the value right away.
     *
     * @param key   the key of the value
     * @param value produces the value
     * @return this generator
     */
    default MapGenerator lazyValue( final String key, final Supplier<?> value )
    {
        return value( key, value.get() );
    }

    MapGenerator end();
}
