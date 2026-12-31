package com.enonic.xp.node;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.enonic.xp.util.GenericValue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttributesTest
{
    private static final GenericValue VALUE = GenericValue.stringValue( "value" );

    @Test
    void longest_key()
    {
        final String key = "k".repeat( 32_766 );

        assertThat( Attributes.create().attribute( key, VALUE ).build().get( key ) ).isEqualTo( VALUE );
    }

    @Test
    void too_long_key()
    {
        final String key = "k".repeat( 32_767 );

        assertThatThrownBy( () -> Attributes.create().attribute( key, VALUE ) ).isInstanceOf( IllegalArgumentException.class )
            .hasMessage( "Attribute key cannot be longer than 32766 bytes" );
        assertThatThrownBy( () -> Attributes.create().addAll( List.of( Map.entry( key, VALUE ) ) ) ).isInstanceOf(
            IllegalArgumentException.class );
    }

    @Test
    void key_with_unpaired_surrogate()
    {
        assertThatThrownBy( () -> Attributes.create().attribute( "\ud800", VALUE ) ).isInstanceOf( IllegalArgumentException.class );
    }

    @Test
    void key_length_is_measured_in_bytes()
    {
        final String longest = "\u20ac".repeat( 10_922 );

        assertThat( Attributes.create().attribute( longest, VALUE ).build().get( longest ) ).isEqualTo( VALUE );
        assertThatThrownBy( () -> Attributes.create().attribute( longest + "k", VALUE ) ).isInstanceOf( IllegalArgumentException.class );
    }
}
