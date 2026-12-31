package com.enonic.xp.repo.impl.node.json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.google.common.io.ByteSource;

import static org.assertj.core.api.Assertions.assertThat;

class ImmutableVersionDataTest
{
    @Test
    void propertyNamesSharedBetweenNodes()
        throws IOException
    {
        final ImmutableProperty first = deserializeSingleProperty( "first" );
        final ImmutableProperty second = deserializeSingleProperty( "second" );

        assertThat( first.name ).isEqualTo( "title" ).isSameAs( second.name );
    }

    private static ImmutableProperty deserializeSingleProperty( final String value )
        throws IOException
    {
        final String json = """
            {
              "id": "node-id",
              "data": [{"name": "title", "type": "String", "values": [{"v": "%s"}]}],
              "childOrder": "_ts DESC",
              "nodeType": "default",
              "attachedBinaries": []
            }
            """.formatted( value );
        return ImmutableVersionData.deserialize( ByteSource.wrap( json.getBytes( StandardCharsets.UTF_8 ) ) ).data.getFirst();
    }
}
