package com.enonic.xp.portal.impl.mapper;

import java.util.Collection;
import java.util.Map;
import java.util.function.Supplier;

import com.enonic.xp.script.serializer.MapGenerator;
import com.enonic.xp.script.serializer.MapSerializable;

public final class MapperHelper
{
    public static void serializeMultimap( final String name, final MapGenerator gen,
                                          final Map<String, ? extends Collection<String>> params )
    {
        gen.map( name );
        serializeEntries( gen, params );
        gen.end();
    }

    public static void serializeLazyMultimap( final String name, final MapGenerator gen,
                                              final Supplier<? extends Map<String, ? extends Collection<String>>> params )
    {
        gen.lazyValue( name, () -> (MapSerializable) lazyGen -> serializeEntries( lazyGen, params.get() ) );
    }

    private static void serializeEntries( final MapGenerator gen, final Map<String, ? extends Collection<String>> params )
    {
        params.forEach( ( key, values ) -> {
            if ( values.size() == 1 )
            {
                gen.value( key, values.iterator().next() );
            }
            else
            {
                gen.array( key );
                values.forEach( gen::value );
                gen.end();
            }
        } );
    }
}
