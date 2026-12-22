package com.enonic.xp.script.graal.util;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.Value;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.google.common.collect.ImmutableListMultimap;

import com.enonic.xp.script.graal.GraalJSContextFactory;
import com.enonic.xp.script.impl.util.JavascriptHelper;
import com.enonic.xp.script.serializer.MapSerializable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GraalScriptMapGeneratorTest
{
    private Context context;

    private JavascriptHelper<Value> javascriptHelper;

    @BeforeEach
    void setUp()
    {
        this.context =new GraalJSContextFactory().create();

        GraalJavascriptHelperFactory instance = new GraalJavascriptHelperFactory();
        this.javascriptHelper = instance.create(context);
    }

    @AfterEach
    void destroy()
    {
        this.context.close();
    }

    @Test
    void testScriptMapGenerator()
    {
        Value value = context.eval( "js", "var array = [1, 2, 3]; array;" );

        GraalScriptMapGenerator generator = new GraalScriptMapGenerator( javascriptHelper );
        assertFalse( generator.isMap( value ) );

        value = context.eval( "js", "var obj = { key: 1 }; obj;" );
        assertTrue( generator.isMap( value ) );

        value = context.eval( "js", "var count = 1; count;" );
        assertFalse( generator.isMap( value ) );

        value = context.eval( "js", "var count = undefined; count;" );
        assertFalse( generator.isMap( value ) );
    }

    @Test
    void lazyMapIsProducedOnFirstRead()
    {
        final AtomicInteger loads = new AtomicInteger();
        final Value root = lazy( loads );

        assertThat( eval( "o => Object.keys(o).join(',')", root ).asString() ).isEqualTo( "a,lazy,b" );
        assertThat( eval( "o => 'lazy' in o && Object.prototype.hasOwnProperty.call(o, 'lazy')", root ).asBoolean() ).isTrue();
        assertThat( loads ).hasValue( 0 );

        assertThat( eval( "o => o.lazy.x", root ).asString() ).isEqualTo( "1" );
        assertThat( loads ).hasValue( 1 );
        assertThat( eval( "o => o.lazy === o.lazy && Object.getPrototypeOf(o.lazy) === Object.prototype && Array.isArray(o.lazy.y)",
                          root ).asBoolean() ).isTrue();
        assertThat( eval( "o => JSON.stringify(o)", root ).asString() ).isEqualTo( "{\"a\":1,\"lazy\":{\"x\":\"1\",\"y\":[\"2\",\"3\"]},\"b\":2}" );
        assertThat( eval( "o => JSON.stringify({...o})", root ).asString() ).isEqualTo(
            "{\"a\":1,\"lazy\":{\"x\":\"1\",\"y\":[\"2\",\"3\"]},\"b\":2}" );
        assertThat( root.getMember( "lazy" ).getMember( "x" ).asString() ).isEqualTo( "1" );

        assertThat( eval( "o => { o.lazy.z = 'added'; o.lazy = {replaced: o.lazy.z}; return JSON.stringify(o); }", root ).asString() ).isEqualTo(
            "{\"a\":1,\"lazy\":{\"replaced\":\"added\"},\"b\":2}" );
        assertThat( loads ).hasValue( 1 );
    }

    @Test
    void lazyMapThatIsNeverReadIsNotProduced()
    {
        final AtomicInteger loads = new AtomicInteger();
        final Value root = lazy( loads );

        assertThat( eval( "o => { o.lazy = 'replaced'; return JSON.stringify(o); }", root ).asString() ).isEqualTo(
            "{\"a\":1,\"lazy\":\"replaced\",\"b\":2}" );
        assertThat( eval( "o => { delete o.lazy; return Object.keys(o).join(','); }", root ).asString() ).isEqualTo( "a,b" );
        assertThat( loads ).hasValue( 0 );
    }

    @Test
    void lazyMapFailureReachesTheReader()
    {
        final IllegalStateException failure = new IllegalStateException( "can not be produced" );
        final GraalScriptMapGenerator generator = new GraalScriptMapGenerator( javascriptHelper );
        generator.lazyValue( "lazy", () -> {
            throw failure;
        } );

        assertThatThrownBy( () -> eval( "o => o.lazy", (Value) generator.getRoot() ) ).isInstanceOfSatisfying( PolyglotException.class,
                                                                                                             e -> assertThat(
                                                                                                                 e.asHostException() ).isSameAs(
                                                                                                                 failure ) );
    }

    @Test
    void lazyMapIsProducedAgainAfterFailure()
    {
        final AtomicInteger loads = new AtomicInteger();
        final GraalScriptMapGenerator generator = new GraalScriptMapGenerator( javascriptHelper );
        generator.lazyValue( "lazy", () -> {
            if ( loads.incrementAndGet() == 1 )
            {
                throw new IllegalStateException( "can not be produced" );
            }
            return Map.of( "x", "1" );
        } );
        final Value root = (Value) generator.getRoot();

        assertThat( eval( "o => { try { o.lazy; return 'read'; } catch (e) { return 'failed'; } }", root ).asString() ).isEqualTo( "failed" );
        assertThat( eval( "o => JSON.stringify(o)", root ).asString() ).isEqualTo( "{\"lazy\":{\"x\":\"1\"}}" );
        assertThat( loads ).hasValue( 2 );
    }

    @Test
    void lazyMapAssignedThroughAnInheritingObjectStaysWithThatObject()
    {
        final AtomicInteger loads = new AtomicInteger();
        final Value root = lazy( loads );

        assertThat( eval( "o => { const child = Object.create(o); child.lazy = 'own'; " +
                              "return child.lazy + ',' + Object.keys(child).join(',') + ',' + o.lazy.x; }", root ).asString() ).isEqualTo(
            "own,lazy,1" );
        assertThat( eval( "o => { const reader = Object.create(o); return reader.lazy === o.lazy && Object.keys(reader).length === 0; }",
                          root ).asBoolean() ).isTrue();
        assertThat( loads ).hasValue( 1 );
    }

    private Value lazy( final AtomicInteger loads )
    {
        final GraalScriptMapGenerator generator = new GraalScriptMapGenerator( javascriptHelper );
        generator.value( "a", 1 );
        generator.lazyValue( "lazy", () -> (MapSerializable) lazyGen -> {
            loads.incrementAndGet();
            lazyGen.value( "x", "1" );
            lazyGen.value( "y", List.of( "2", "3" ) );
        } );
        generator.value( "b", 2 );
        return (Value) generator.getRoot();
    }

    @Test
    void lazyValuesAreProducedOnFirstRead()
    {
        final AtomicInteger loads = new AtomicInteger();
        final GraalScriptMapGenerator generator = new GraalScriptMapGenerator( javascriptHelper );
        generator.lazyValue( "text", () -> {
            loads.incrementAndGet();
            return "hello";
        } );
        generator.lazyValue( "nothing", () -> null );
        generator.lazyValue( "list", () -> List.of( "1", "2" ) );
        generator.lazyValue( "map", () -> Map.of( "k", List.of( 1, 2 ) ) );
        generator.lazyValue( "multimap", () -> ImmutableListMultimap.of( "x", "1", "y", "2", "y", "3" ) );
        generator.lazyValue( "number", () -> 42L );
        final Value root = (Value) generator.getRoot();

        assertThat( eval( "o => Object.keys(o).join(',')", root ).asString() ).isEqualTo( "text,nothing,list,map,multimap,number" );
        assertThat( loads ).hasValue( 0 );

        assertThat( eval( "o => o.text === 'hello' && o.text === 'hello'", root ).asBoolean() ).isTrue();
        assertThat( loads ).hasValue( 1 );
        assertThat( eval( "o => o.nothing === undefined && 'nothing' in o", root ).asBoolean() ).isTrue();
        assertThat( eval( "o => Array.isArray(o.list) && o.list === o.list && o.number === 42", root ).asBoolean() ).isTrue();
        assertThat( eval( "o => JSON.stringify(o)", root ).asString() ).isEqualTo(
            "{\"text\":\"hello\",\"list\":[\"1\",\"2\"],\"map\":{\"k\":[1,2]},\"multimap\":{\"x\":\"1\",\"y\":[\"2\",\"3\"]}," +
                "\"number\":42}" );
    }

    @Test
    void lazyPropertyIsUnreadUntilItIsReadOrAssigned()
    {
        final AtomicInteger loads = new AtomicInteger();

        final Value read = lazy( loads );
        assertThat( javascriptHelper.isLazyPropertyUnread( read, "lazy" ) ).isTrue();
        assertThat( javascriptHelper.isLazyPropertyUnread( read, "a" ) ).isFalse();
        assertThat( javascriptHelper.isLazyPropertyUnread( read, "missing" ) ).isFalse();
        eval( "o => Object.keys(o).concat(Object.getOwnPropertyDescriptor(o, 'lazy'))", read );
        assertThat( javascriptHelper.isLazyPropertyUnread( read, "lazy" ) ).isTrue();
        assertThat( loads ).hasValue( 0 );

        eval( "o => o.lazy", read );
        assertThat( javascriptHelper.isLazyPropertyUnread( read, "lazy" ) ).isFalse();
        assertThat( loads ).hasValue( 1 );

        final Value assigned = lazy( loads );
        eval( "o => { o.lazy = 'assigned'; }", assigned );
        assertThat( javascriptHelper.isLazyPropertyUnread( assigned, "lazy" ) ).isFalse();
        assertThat( loads ).hasValue( 1 );
    }

    @Test
    void lazyPropertyOfAnotherObjectIsNotUnread()
    {
        final AtomicInteger loads = new AtomicInteger();

        final Value inheriting = eval( "o => Object.create(o)", lazy( loads ) );
        assertThat( javascriptHelper.isLazyPropertyUnread( inheriting, "lazy" ) ).isFalse();

        final Value copy = eval( "o => ({...o})", lazy( loads ) );
        assertThat( javascriptHelper.isLazyPropertyUnread( copy, "lazy" ) ).isFalse();
        assertThat( loads ).hasValue( 1 );

        final Value imitating = context.eval( "js", "(() => { const get = () => 'own'; get.unread = () => true; " +
            "return Object.defineProperty({}, 'lazy', {get: get, enumerable: true, configurable: true}); })()" );
        assertThat( javascriptHelper.isLazyPropertyUnread( imitating, "lazy" ) ).isFalse();

        assertThat( javascriptHelper.isLazyPropertyUnread( context.eval( "js", "'text'" ), "length" ) ).isFalse();
    }

    private Value eval( final String function, final Value argument )
    {
        return context.eval( "js", function ).execute( argument );
    }

    @Test
    void protoKeyDoesNotChangePrototype()
    {
        final GraalScriptMapGenerator generator = new GraalScriptMapGenerator( javascriptHelper );
        generator.array( "__proto__" );
        generator.value( "a" );
        generator.value( "b" );
        generator.end();
        generator.value( "key", "value" );

        final Value check = context.eval( "js", "(o) => Object.getPrototypeOf(o) === Object.prototype" +
            " && Array.isArray(o.__proto__) && o.key === 'value' && o.length === undefined" );
        assertTrue( check.execute( generator.getRoot() ).asBoolean() );
    }
}
