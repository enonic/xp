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
        final String key = "k".repeat( 255 );

        assertThat( Attributes.create().attribute( key, VALUE ).build().get( key ) ).isEqualTo( VALUE );
    }

    @Test
    void too_long_key()
    {
        final String key = "k".repeat( 256 );

        assertThatThrownBy( () -> Attributes.create().attribute( key, VALUE ) ).isInstanceOf( IllegalArgumentException.class )
            .hasMessage( "Attribute key cannot exceed 255 characters" );
        assertThatThrownBy( () -> Attributes.create().addAll( List.of( Map.entry( key, VALUE ) ) ) ).isInstanceOf(
            IllegalArgumentException.class );
    }
}
