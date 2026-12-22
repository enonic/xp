package com.enonic.xp.script.graal.util;

import java.util.function.Function;
import java.util.function.Supplier;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Value;

import com.enonic.xp.script.impl.util.JavascriptHelper;

public final class GraalJavascriptHelperFactory
{
    private static final String DEFINE_DATA_PROPERTY =
        "(object, key, value) => { Object.defineProperty(object, key, {value: value, writable: true, enumerable: true, configurable: true}); }";

    private static final String LAZY_PROPERTIES =
        "(function () { var token = {}; return { " +
            "define: function (object, key, loader) { var loaded = false, value; " +
            "function assign(v) { value = v; loaded = true; loader = null; } " +
            "function produced(v) { assign(v === null ? undefined : v); } " +
            "function get() { if (!loaded) { produced(loader.get()); } return value; } " +
            "Object.defineProperty(get, 'unread', {value: function (t) { return t === token && !loaded ? token : undefined; }}); " +
            "Object.defineProperty(object, key, {get: get, " +
            "set: function (v) { if (this === object) { assign(v); } else { " +
            "Object.defineProperty(this, key, {value: v, writable: true, enumerable: true, configurable: true}); } }, " +
            "enumerable: true, configurable: true}); }, " +
            "isUnread: function (object, key) { " +
            "if (object === null || (typeof object !== 'object' && typeof object !== 'function')) { return false; } " +
            "var descriptor = Object.getOwnPropertyDescriptor(object, key); " +
            "var unread = descriptor && descriptor.get && descriptor.get.unread; " +
            "return typeof unread === 'function' && unread(token) === token; } }; })()";

    public JavascriptHelper<Value> create( final Context context )
    {
        final Value defineDataProperty;
        final Value defineLazyProperty;
        final Value isLazyPropertyUnread;
        synchronized ( context )
        {
            defineDataProperty = context.eval( "js", DEFINE_DATA_PROPERTY );
            final Value lazyProperties = context.eval( "js", LAZY_PROPERTIES );
            defineLazyProperty = lazyProperties.getMember( "define" );
            isLazyPropertyUnread = lazyProperties.getMember( "isUnread" );
        }
        return new JavascriptHelper<>()
        {
            @Override
            public Value newJsArray()
            {
                synchronized ( context )
                {
                    return context.getBindings( "js" ).getMember( "Array" ).newInstance();
                }
            }

            @Override
            public Value newJsObject()
            {
                synchronized ( context )
                {
                    return context.getBindings( "js" ).getMember( "Object" ).newInstance();
                }
            }

            @Override
            public void defineDataProperty( final Object object, final String key, final Object value )
            {
                synchronized ( context )
                {
                    defineDataProperty.execute( object, key, value );
                }
            }

            @Override
            public void defineLazyProperty( final Object object, final String key, final Supplier<Object> value )
            {
                synchronized ( context )
                {
                    defineLazyProperty.execute( object, key, value );
                }
            }

            @Override
            public boolean isLazyPropertyUnread( final Object object, final String key )
            {
                synchronized ( context )
                {
                    return isLazyPropertyUnread.execute( object, key ).asBoolean();
                }
            }

            @Override
            public Value newFunction( final Function<?, ?> function )
            {
                synchronized ( context )
                {
                    return context.eval( "js","f => a => f.apply(a)" ).execute( function );
                }
            }

            @Override
            public Value parseJson( final String text )
            {
                synchronized ( context )
                {
                    return context.getBindings( "js" ).getMember( "JSON" ).getMember( "parse" ).execute( text );
                }
            }

            @Override
            public Value eval( final String script )
            {
                synchronized ( context )
                {
                    return context.eval( "js", script );
                }
            }

            @Override
            public GraalObjectConverter objectConverter() {
                return new GraalObjectConverter( this, context );
            }
        };
    }
}
