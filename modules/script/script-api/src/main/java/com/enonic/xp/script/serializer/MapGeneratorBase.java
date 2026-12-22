package com.enonic.xp.script.serializer;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import com.google.common.collect.Multimap;
import com.google.common.io.ByteSource;


public abstract class MapGeneratorBase
    implements MapGenerator
{
    private static final long JS_MAX_SAFE_INTEGER = ( 1L << 53 ) - 1;

    private static final long JS_MIN_SAFE_INTEGER = -JS_MAX_SAFE_INTEGER;

    private Object root;

    private final Deque<Object> stack = new ArrayDeque<>();

    private Object current;

    protected void initRoot()
    {
        this.root = newMap();
        this.current = this.root;
    }

    public final Object getRoot()
    {
        return this.root;
    }

    protected abstract Object newMap();

    protected abstract Object newArray();

    protected abstract Object newFunction( Function<?, ?> function );

    protected abstract boolean isMap( Object value );

    protected abstract boolean isArray( Object value );

    private void checkIfMap()
    {
        if ( !isMap( this.current ) )
        {
            throw new IllegalArgumentException( "Current object should be of type map" );
        }
    }

    private void checkIfArray()
    {
        if ( !isArray( this.current ) )
        {
            throw new IllegalArgumentException( "Current object should be of type array" );
        }
    }

    private Object putInMap( final String key, final Object value )
    {
        checkIfMap();
        putInMap( this.current, key, value );
        return value;
    }

    private void putRawValueInMap( final String key, final Object value )
    {
        checkIfMap();
        putRawValueInMap( this.current, key, value );
    }

    protected abstract void putInMap( Object map, String key, Object value );

    protected abstract void putRawValueInMap( Object map, String key, Object value );

    /**
     * Puts a lazily evaluated value into the given map.
     * <p>
     * A generator with support for lazy values overrides this method to defer the invocation of the supplier until the
     * value is first read. This implementation invokes the supplier immediately.
     *
     * @param map   the map to put the value into
     * @param key   the key of the value
     * @param value the supplier of the value
     */
    protected void putLazyInMap( final Object map, final String key, final Supplier<Object> value )
    {
        putInMap( map, key, value.get() );
    }

    private Object addToArray( final Object value )
    {
        checkIfArray();
        addToArray( this.current, value );
        return value;
    }

    protected abstract void addToArray( Object array, Object value );

    private void setCurrent( final Object object )
    {
        this.stack.addFirst( this.current );
        this.current = object;
    }

    @Override
    public final MapGenerator array()
    {
        setCurrent( addToArray( newArray() ) );
        return this;
    }

    @Override
    public final MapGenerator array( final String key )
    {
        setCurrent( putInMap( key, newArray() ) );
        return this;
    }

    @Override
    public final MapGenerator map()
    {
        setCurrent( addToArray( newMap() ) );
        return this;
    }

    @Override
    public final MapGenerator map( final String key )
    {
        setCurrent( putInMap( key, newMap() ) );
        return this;
    }

    @Override
    public final MapGenerator value( final Object value )
    {
        if ( value instanceof Map )
        {
            this.map();
            serializeMap( (Map<?, ?>) value );
            return this.end();
        }

        if ( value instanceof List )
        {
            this.array();
            serializeList( (List<?>) value );
            return end();
        }

        if ( value instanceof Multimap )
        {
            this.map();
            serializeMultimap( (Multimap<?, ?>) value );
            return this.end();
        }

        return rawValue( convertValue( value ) );
    }

    @Override
    public final MapGenerator value( final String key, final Object value )
    {
        if ( value instanceof Map )
        {
            this.map( key );
            serializeMap( (Map<?, ?>) value );
            return this.end();
        }

        if ( value instanceof List )
        {
            this.array( key );
            serializeList( (List<?>) value );
            return end();
        }

        if ( value instanceof Multimap )
        {
            this.map( key );
            serializeMultimap( (Multimap<?, ?>) value );
            return this.end();
        }

        putInMap( key, convertValue( value ) );
        return this;
    }

    @Override
    public MapGenerator rawValue( final Object value )
    {
        addToArray( convertRaw( value ) );
        return this;
    }

    @Override
    public MapGenerator rawValue( final String key, final Object value )
    {
        putRawValueInMap( key, convertRaw( value ) );
        return this;
    }

    @Override
    public final MapGenerator lazyValue( final String key, final Supplier<?> value )
    {
        checkIfMap();
        putLazyInMap( this.current, key, () -> detached( value.get() ) );
        return this;
    }

    private Object detached( final Object value )
    {
        if ( value instanceof Map<?, ?> map )
        {
            return newGenerator().serializeMap( map ).getRoot();
        }
        if ( value instanceof Multimap<?, ?> multimap )
        {
            return newGenerator().serializeMultimap( multimap ).getRoot();
        }
        if ( value instanceof List<?> list )
        {
            return newGenerator().arrayRoot().serializeList( list ).getRoot();
        }
        return convertValue( value );
    }

    private MapGeneratorBase arrayRoot()
    {
        this.root = newArray();
        this.current = this.root;
        return this;
    }

    @Override
    public final MapGenerator end()
    {
        if ( !this.stack.isEmpty() )
        {
            this.current = this.stack.removeFirst();
        }

        return this;
    }

    private Object convertRaw( final Object value )
    {
        if ( value == null )
        {
            return null;
        }

        if ( value instanceof MapSerializable )
        {
            return convertValue( (MapSerializable) value );
        }

        if ( value instanceof Number )
        {
            return convertNumber( (Number) value );
        }

        return value;
    }

    private Object convertValue( final Object value )
    {
        if ( value == null )
        {
            return null;
        }

        if ( value instanceof MapSerializable )
        {
            return convertValue( (MapSerializable) value );
        }

        if ( value instanceof Number )
        {
            return convertNumber( (Number) value );
        }

        if ( value instanceof Boolean )
        {
            return value;
        }

        if ( value instanceof ByteSource )
        {
            return value;
        }

        if ( value instanceof Exception )
        {
            return value;
        }

        if ( value instanceof Function )
        {
            return newFunction( (Function<?, ?>) value );
        }

        return value.toString();
    }

    private Number convertNumber( final Number value )
    {
        if ( value instanceof Long l )
        {
            if ( l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE )
            {
                return l.intValue();
            }
            if ( l >= JS_MIN_SAFE_INTEGER && l <= JS_MAX_SAFE_INTEGER )
            {
                return l.doubleValue();
            }
        }
        return value;
    }

    private Object convertValue( final MapSerializable value )
    {
        final MapGeneratorBase generator = newGenerator();
        value.serialize( generator );
        return generator.getRoot();
    }

    private MapGeneratorBase serializeMap( final Map<?, ?> map )
    {
        for ( final Map.Entry entry : map.entrySet() )
        {
            this.value( entry.getKey().toString(), entry.getValue() );
        }
        return this;
    }

    private MapGeneratorBase serializeList( final List<?> list )
    {
        for ( final Object item : list )
        {
            this.value( item );
        }
        return this;
    }


    private MapGeneratorBase serializeMultimap( final Multimap<?, ?> multimap )
    {
        final Map<?, ? extends Collection<?>> params = multimap.asMap();
        params.forEach( ( key, values ) -> {
            if ( values.size() == 1 )
            {
                this.value( key.toString(), values.iterator().next() );
            }
            else
            {
                this.array( key.toString() );
                values.forEach( this::value );
                this.end();
            }
        } );
        return this;
    }

    protected abstract MapGeneratorBase newGenerator();
}
