package com.enonic.xp.script.serializer;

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
     * Adds a map whose content is produced when the map is first read. A generator may also produce the content
     * right away.
     *
     * @param key   the key of the map
     * @param value writes the content of the map
     * @return this generator
     */
    default MapGenerator lazyMap( final String key, final MapSerializable value )
    {
        return value( key, value );
    }

    MapGenerator end();
}
