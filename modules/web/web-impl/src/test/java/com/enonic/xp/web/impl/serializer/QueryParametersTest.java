package com.enonic.xp.web.impl.serializer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.google.common.collect.ListMultimap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QueryParametersTest
{
    @Test
    void noQuery()
    {
        assertThat( QueryParameters.parse( null ).isEmpty() ).isTrue();
        assertThat( QueryParameters.parse( "" ).isEmpty() ).isTrue();
        assertThat( QueryParameters.parse( "  " ).isEmpty() ).isTrue();
    }

    @Test
    void namesKeepOrderAndRepeatedValues()
    {
        final ListMultimap<String, String> params = QueryParameters.parse( "b=2&a=1&b=3&b=3" );

        assertThat( params.keySet() ).containsExactly( "b", "a" );
        assertThat( params.get( "b" ) ).containsExactly( "2", "3", "3" );
        assertThat( params.get( "a" ) ).containsExactly( "1" );
    }

    @Test
    void nameWithoutValue()
    {
        final ListMultimap<String, String> params = QueryParameters.parse( "a&b=&&c" );

        assertThat( params.keySet() ).containsExactly( "a", "b", "c" );
        assertThat( params.values() ).containsExactly( "", "", "" );
    }

    @Test
    void valueWithoutName()
    {
        assertThat( QueryParameters.parse( "=v" ).get( "" ) ).containsExactly( "v" );
        assertThat( QueryParameters.parse( "=" ).get( "" ) ).containsExactly( "" );
    }

    @Test
    void onlyFirstEqualsSeparatesNameFromValue()
    {
        assertThat( QueryParameters.parse( "a=1=2" ).get( "a" ) ).containsExactly( "1=2" );
    }

    @Test
    void plusIsSpace()
    {
        final ListMultimap<String, String> params = QueryParameters.parse( "a+b=c+d&e=%2B" );

        assertThat( params.get( "a b" ) ).containsExactly( "c d" );
        assertThat( params.get( "e" ) ).containsExactly( "+" );
    }

    @Test
    void percentEncodedSeparatorsAreData()
    {
        final ListMultimap<String, String> params = QueryParameters.parse( "a%3Db=c%26d%25" );

        assertThat( params.get( "a=b" ) ).containsExactly( "c&d%" );
    }

    @Test
    void percentEncodedUtf8()
    {
        final ListMultimap<String, String> params = QueryParameters.parse( "%C3%A6=%e2%82%ac%F0%9F%98%80&raw=\u00e6" );

        assertThat( params.get( "\u00e6" ) ).containsExactly( "\u20ac\uD83D\uDE00" );
        assertThat( params.get( "raw" ) ).containsExactly( "\u00e6" );
    }

    @ParameterizedTest
    @ValueSource(strings = {"a=%", "a=%4", "a=%zz", "a=%4g", "%C3=1", "a=%C3x", "a=%C3&b=1", "a=%FF", "a=%ED%A0%80", "a=%C0%80"})
    void malformedEncoding( final String query )
    {
        assertThatThrownBy( () -> QueryParameters.parse( query ) ).isInstanceOf( IllegalArgumentException.class );
    }
}
