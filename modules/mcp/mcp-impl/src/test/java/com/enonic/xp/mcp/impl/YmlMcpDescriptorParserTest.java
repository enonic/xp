package com.enonic.xp.mcp.impl;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.security.PrincipalKey;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

@NullMarked
class YmlMcpDescriptorParserTest
{
    private static final DescriptorKey KEY = DescriptorKey.from( "myapp:search" );

    @Test
    void preserves_tool_schemas_metadata_and_nested_nulls()
        throws IOException
    {
        final String source;
        try ( var stream = requireNonNull( getClass().getResourceAsStream( "tools.yaml" ) ) )
        {
            source = new String( stream.readAllBytes(), StandardCharsets.UTF_8 );
        }
        final var descriptor = YmlMcpDescriptorParser.parse( source, KEY );

        assertThat( descriptor.descriptor().getKey() ).isEqualTo( KEY );
        assertThat( descriptor.descriptor().getAllowedPrincipals() ).containsExactly( PrincipalKey.from( "role:cms.admin" ),
                                                                        PrincipalKey.from( "role:system.everyone" ) );
        assertThat( descriptor.scope() ).contains( "myapp:search" );
        final var tool = descriptor.tool();
        assertThat( tool.name() ).isEqualTo( "search" );
        assertThat( tool.title() ).isEqualTo( "Search content" );
        assertThat( tool.description() ).isEqualTo( "Find matching content" );
        assertThat( tool.inputSchema() ).isEqualTo(
            Map.of( "type", "object", "properties", Map.of( "query", nullableSchema() ), "required", Arrays.asList( "query" ),
                    "additionalProperties", false ) );
        assertThat( tool.outputSchema() ).isEqualTo(
            Map.of( "type", "object", "properties", Map.of( "result", nullValue( "const" ) ) ) );
        assertThat( tool.annotations().readOnlyHint() ).isTrue();
        assertThat( tool.icons() ).hasSize( 1 );
        assertThat( tool.icons().getFirst().src() ).isEqualTo( "https://example.com/search.svg" );
        assertThat( tool.icons().getFirst().mimeType() ).isEqualTo( "image/svg+xml" );
        final var metadata = new LinkedHashMap<String, @Nullable Object>();
        metadata.put( "nullable", null );
        metadata.put( "values", Arrays.asList( "text", null, true, 42 ) );
        assertThat( tool.meta() ).isEqualTo( metadata );
    }

    @Test
    void rejects_invalid_scope_and_plural_scopes()
    {
        final var source = "inputSchema: {}\n";
        for ( final String invalid : List.of( "null", "42", "true", "{}", "[myapp:search]", "''", "'read all'" ) )
        {
            assertThatThrownBy( () -> YmlMcpDescriptorParser.parse( source + "scope: " + invalid, KEY ) )
                .isInstanceOf( IllegalArgumentException.class ).hasMessageContaining( "scope must be a valid scope ID" );
        }
        assertThatThrownBy( () -> YmlMcpDescriptorParser.parse( source + "scopes: [myapp:search]", KEY ) )
            .isInstanceOf( IllegalArgumentException.class ).hasMessageContaining( "single scope field" );
    }

    @Test
    void accepts_optional_kind_and_defaults_allow_to_empty()
    {
        final var descriptor = YmlMcpDescriptorParser.parse( "inputSchema: {}", KEY );
        assertThat( descriptor.descriptor().getAllowedPrincipals() ).isEmpty();
        assertThat( descriptor.scope() ).isEmpty();
        assertThat( descriptor.tool().inputSchema() ).isEmpty();
        assertThat( descriptor.tool().meta() ).isNull();
        assertThat( descriptor.tool().icons() ).isNull();
        assertDoesNotThrow( () -> YmlMcpDescriptorParser.parse( "kind: MCPTool\nallow: []\ninputSchema: {}", KEY ) );
    }

    @Test
    void rejects_invalid_roots_and_unknown_fields()
    {
        assertThatThrownBy( () -> YmlMcpDescriptorParser.parse( "", KEY ) )
            .isInstanceOf( IllegalArgumentException.class ).hasMessageContaining( "Invalid MCP YAML" );
        for ( var source : Arrays.asList( "null", "[]", "MCP" ) )
        {
            assertThatThrownBy( () -> YmlMcpDescriptorParser.parse( source, KEY ) )
                .isInstanceOf( IllegalArgumentException.class ).hasMessageContaining( "MCP" );
        }
        assertThatThrownBy( () -> YmlMcpDescriptorParser.parse( "inputSchema: {}\ntoolz: []", KEY ) )
            .hasMessageContaining( "toolz" );
        for ( var kind : Arrays.asList( "MCP", "API", "null", "42", "[]" ) )
        {
            assertThatThrownBy( () -> YmlMcpDescriptorParser.parse( "kind: " + kind + "\ninputSchema: {}", KEY ) )
                .hasMessageContaining( "kind" );
        }
    }

    @Test
    void preserves_all_principal_key_types()
    {
        final var descriptor = YmlMcpDescriptorParser.parse( """
            allow: ['role:cms.admin', 'user:system:su', 'group:system:editors']
            inputSchema: {}
            """, KEY );
        assertThat( descriptor.descriptor().getAllowedPrincipals() ).containsExactly( PrincipalKey.from( "role:cms.admin" ),
                                                                        PrincipalKey.from( "user:system:su" ),
                                                                        PrincipalKey.from( "group:system:editors" ) );
    }

    @Test
    void rejects_invalid_allow()
    {
        for ( var allow : Arrays.asList( "null", "role:cms.admin", "{}", "[null]", "[42]", "[invalid]" ) )
        {
            assertThatThrownBy( () -> YmlMcpDescriptorParser.parse( "allow: " + allow + "\ninputSchema: {}", KEY ) )
                .isInstanceOf( IllegalArgumentException.class ).hasMessageContaining( "allow" );
        }
    }

    @Test
    void infers_name_only_from_key()
    {
        assertThatThrownBy( () -> YmlMcpDescriptorParser.parse( "name: search\ninputSchema: {}", KEY ) ).hasMessageContaining( "name" );
        assertThatThrownBy( () -> YmlMcpDescriptorParser.parse( "tools: []\ninputSchema: {}", KEY ) ).hasMessageContaining( "tools" );
    }

    @Test
    void requires_input_schema_and_validates_tool_fields()
    {
        for ( var source : Arrays.asList( "{}", "inputSchema: null", "inputSchema: []", "inputSchema: {type: unknown}",
                                         "inputSchema: {}\noutputSchema: []", "inputSchema: {}\noutputSchema: {required: value}",
                                         "inputSchema: {}\ntitle: 42", "inputSchema: {}\nannotations: []",
                                         "inputSchema: {}\nannotations: {readOnlyHint: \"true\"}" ) )
        {
            assertThatThrownBy( () -> YmlMcpDescriptorParser.parse( source, KEY ) ).isInstanceOf( IllegalArgumentException.class );
        }
    }

    @Test
    void rejects_duplicate_keys_and_trailing_documents()
    {
        for ( var source : Arrays.asList( "inputSchema: {}\ninputSchema: {}", "inputSchema: {type: object, type: string}",
                                         "inputSchema: {}\n---\ninputSchema: {}", "inputSchema: {}\n---\nnull", "inputSchema: [" ) )
        {
            assertThatThrownBy( () -> YmlMcpDescriptorParser.parse( source, KEY ) ).isInstanceOf( IllegalArgumentException.class );
        }
    }

    @Test
    void preserves_schema_without_executing_it()
    {
        final var descriptor = YmlMcpDescriptorParser.parse( """
            inputSchema:
              $ref: https://example.invalid/schema
              customKeyword: [null, 7]
            """, KEY );
        assertThat( descriptor.tool().inputSchema() ).isEqualTo(
            Map.of( "$ref", "https://example.invalid/schema", "customKeyword", Arrays.asList( null, 7 ) ) );
    }

    private static Map<String, @Nullable Object> nullableSchema()
    {
        final var schema = new LinkedHashMap<String, @Nullable Object>();
        schema.put( "type", Arrays.asList( "string", "null" ) );
        schema.put( "default", null );
        return schema;
    }

    private static Map<String, @Nullable Object> nullValue( final String key )
    {
        final var value = new LinkedHashMap<String, @Nullable Object>();
        value.put( key, null );
        return value;
    }
}
