package com.enonic.xp.script.graal.util;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.Value;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.script.graal.GraalJSContextFactory;
import com.enonic.xp.script.impl.util.JavascriptHelper;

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
        generator.lazyMap( "lazy", lazyGen -> {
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
        generator.lazyMap( "lazy", lazyGen -> {
            if ( loads.incrementAndGet() == 1 )
            {
                throw new IllegalStateException( "can not be produced" );
            }
            lazyGen.value( "x", "1" );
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
        generator.lazyMap( "lazy", lazyGen -> {
            loads.incrementAndGet();
            lazyGen.value( "x", "1" );
            lazyGen.value( "y", List.of( "2", "3" ) );
        } );
        generator.value( "b", 2 );
        return (Value) generator.getRoot();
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
