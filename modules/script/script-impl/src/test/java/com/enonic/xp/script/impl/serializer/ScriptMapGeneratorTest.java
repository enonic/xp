package com.enonic.xp.script.impl.serializer;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.google.common.collect.HashMultimap;

import com.enonic.xp.script.ScriptExports;
import com.enonic.xp.script.impl.AbstractScriptTest;
import com.enonic.xp.script.serializer.MapSerializable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScriptMapGeneratorTest
    extends AbstractScriptTest
{
    @Test
    void testLazyMap()
    {
        final AtomicInteger loads = new AtomicInteger();

        final ScriptExports exports = runTestScript( "serializer/serializer-test.js" );
        exports.executeMethod( "testLazyMap", lazy( loads ), loads );

        assertThat( loads ).hasValue( 1 );
    }

    @Test
    void testLazyMapNeverRead()
    {
        final AtomicInteger loads = new AtomicInteger();

        final ScriptExports exports = runTestScript( "serializer/serializer-test.js" );
        exports.executeMethod( "testLazyMapNeverRead", lazy( loads ) );

        assertThat( loads ).hasValue( 0 );
    }

    @Test
    void testLazyMapFailure()
    {
        final IllegalStateException failure = new IllegalStateException( "can not be produced" );
        final Object obj = (MapSerializable) gen -> gen.lazyMap( "lazy", lazyGen -> {
            throw failure;
        } );

        final ScriptExports exports = runTestScript( "serializer/serializer-test.js" );

        assertThatThrownBy( () -> exports.executeMethod( "testLazyMapFailure", obj ) ).isSameAs( failure );
    }

    @Test
    void testLazyMapIsProducedAgainAfterFailure()
    {
        final AtomicInteger loads = new AtomicInteger();
        final Object obj = (MapSerializable) gen -> gen.lazyMap( "lazy", lazyGen -> {
            if ( loads.incrementAndGet() == 1 )
            {
                throw new IllegalStateException( "can not be produced" );
            }
            lazyGen.value( "x", "1" );
        } );

        final ScriptExports exports = runTestScript( "serializer/serializer-test.js" );
        exports.executeMethod( "testLazyMapIsProducedAgainAfterFailure", obj );

        assertThat( loads ).hasValue( 2 );
    }

    @Test
    void testLazyMapInherited()
    {
        final AtomicInteger loads = new AtomicInteger();

        final ScriptExports exports = runTestScript( "serializer/serializer-test.js" );
        exports.executeMethod( "testLazyMapInherited", lazy( loads ) );

        assertThat( loads ).hasValue( 1 );
    }

    private static Object lazy( final AtomicInteger loads )
    {
        return (MapSerializable) gen -> {
            gen.value( "a", 1 );
            gen.lazyMap( "lazy", lazyGen -> {
                loads.incrementAndGet();
                lazyGen.value( "x", "1" );
                lazyGen.value( "y", List.of( "2", "3" ) );
            } );
            gen.value( "b", 2 );
        };
    }

    @Test
    void testObject()
    {
        final Object obj = (MapSerializable) gen -> {
            gen.value( "a", 1 );
            gen.value( "b", "2" );
            gen.value( "c", 3L );
            gen.value( "d", 4.0f );
        };

        final ScriptExports exports = runTestScript( "serializer/serializer-test.js" );
        exports.executeMethod( "testObject", obj );
    }

    @Test
    void testNumber()
    {
        final Object obj = (MapSerializable) gen -> {
            gen.value( "maxLong", Long.MAX_VALUE );
            gen.value( "longEnough", Integer.MAX_VALUE + 1L );
            gen.value( "maxSafe", (1L << 53) - 1 );
            gen.value( "minSafe", - ((1L << 53) -1) );
            gen.value( "longAsInt", 42L );
            gen.value( "integer", Integer.MAX_VALUE );
            gen.value( "float", Float.MAX_VALUE );
            gen.value( "double", Double.MAX_VALUE );
            gen.value( "short", Short.MAX_VALUE );
            gen.value( "byte", Byte.MAX_VALUE );
            gen.value( "bigInteger", BigInteger.valueOf( Long.MAX_VALUE ) );
            gen.value( "bigDecimal", BigDecimal.valueOf( Double.MAX_VALUE ) );
        };

        final ScriptExports exports = runTestScript( "serializer/serializer-test.js" );
        exports.executeMethod( "testNumber", obj );
    }

    @Test
    void testArray()
    {
        final Object obj = (MapSerializable) gen -> {
            gen.value( "a", 1 );
            gen.value( "b", 2 );
        };

        final List<Object> list = List.of( obj, 2 );
        final ScriptExports exports = runTestScript( "serializer/serializer-test.js" );
        exports.executeMethod( "testArray", list );
    }

    @Test
    void testMapValue()
    {
        final Map<String, Object> submap = new HashMap<>();
        submap.put( "child1", 1 );
        submap.put( "child2", 2 );

        final Map<String, Object> map = new HashMap<>();
        map.put( "value1", 1 );
        map.put( "value2", true );
        map.put( "value3", "string" );
        map.put( "value4", submap );

        final Object obj = (MapSerializable) gen -> {
            gen.value( "map", map );
            gen.value( "b", 2 );
        };

        final ScriptExports exports = runTestScript( "serializer/serializer-test.js" );
        exports.executeMethod( "testMapValue", obj );
    }

    @Test
    void testListValue()
    {
        final List<Object> level2List = new ArrayList<>();
        level2List.add( "list2A" );
        level2List.add( "list2B" );
        final List<Object> level1List = new ArrayList<>();
        level1List.add( "list1A" );
        level1List.add( "list1B" );
        level1List.add( level2List );

        final Map<String, Object> map = new HashMap<>();
        map.put( "mapValue", 1 );
        final HashMultimap<Object, Object> multimap = HashMultimap.create();
        multimap.put( "multimapValue", 1 );
        multimap.put( "multimapValue", 2 );

        final List<Object> list = new ArrayList<>();
        list.add( 1 );
        list.add( true );
        list.add( "string" );
        list.add( level1List );
        list.add( map );
        list.add( multimap );

        final MapSerializable value = gen -> gen.value( "root", list );

        final ScriptExports exports = runTestScript( "serializer/serializer-test.js" );
        exports.executeMethod( "testListValue", value );
    }

    @Test
    void testMultimapValue()
    {
        final HashMultimap<Object, Object> submap = HashMultimap.create();
        submap.put( "children", 5 );
        submap.put( "children", 6 );
        submap.put( "children", 7 );

        final HashMultimap<Object, Object> map = HashMultimap.create();
        map.put( "value1", 1 );
        map.put( "value1", 2 );
        map.put( "value1", 3 );
        map.put( "value2", true );
        map.put( "value2", false );
        map.put( "value3", "string1" );
        map.put( "value4", submap );

        final Object obj = (MapSerializable) gen -> gen.value( "multimap", map );

        final ScriptExports exports = runTestScript( "serializer/serializer-test.js" );
        exports.executeMethod( "testMultimapValue", obj );
    }
}
