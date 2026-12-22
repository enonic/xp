package com.enonic.xp.script.impl.util;

import java.util.function.Function;
import java.util.function.Supplier;

import com.enonic.xp.script.serializer.MapGeneratorBase;

final class ScriptMapGenerator
    extends MapGeneratorBase
{
    private final JavascriptHelper<?> helper;

    ScriptMapGenerator( final JavascriptHelper<?> helper )
    {
        this.helper = helper;
        initRoot();
    }

    @Override
    protected Object newMap()
    {
        return this.helper.newJsObject();
    }

    @Override
    protected Object newFunction( Function<?, ?> function )
    {
        return this.helper.newFunction( function );
    }

    @Override
    protected Object newArray()
    {
        return this.helper.newJsArray();
    }

    @Override
    protected boolean isMap( final Object value )
    {
        return NashornHelper.isNativeObject( value );
    }

    @Override
    protected boolean isArray( final Object value )
    {
        return NashornHelper.isNativeArray( value );
    }

    @Override
    protected void putInMap( final Object map, final String key, final Object value )
    {
        if ( value != null )
        {
            this.helper.defineDataProperty( map, key, value );
        }
    }

    @Override
    protected void putRawValueInMap( final Object map, final String key, final Object value )
    {
        this.helper.defineDataProperty( map, key, value );
    }

    @Override
    protected void putLazyInMap( final Object map, final String key, final Supplier<Object> value )
    {
        this.helper.defineLazyProperty( map, key, value );
    }

    @Override
    protected void addToArray( final Object array, final Object value )
    {
        NashornHelper.addToNativeArray( array, value );
    }

    @Override
    protected MapGeneratorBase newGenerator()
    {
        return new ScriptMapGenerator( this.helper );
    }
}
