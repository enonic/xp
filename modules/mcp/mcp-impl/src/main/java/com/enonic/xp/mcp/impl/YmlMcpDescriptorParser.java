package com.enonic.xp.mcp.impl;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.databind.JsonNode;

import com.enonic.xp.core.impl.schema.YmlParserBase;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.mcp.McpDescriptor;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.security.token.ScopeNames;

import io.modelcontextprotocol.modern.McpSchema.Icon;
import io.modelcontextprotocol.modern.McpSchema.Tool;
import io.modelcontextprotocol.modern.McpSchema.ToolAnnotations;

@NullMarked
public final class YmlMcpDescriptorParser
{
    private static final YmlParserBase PARSER = new YmlParserBase();

    static
    {
        PARSER.enableStrictParsing();
    }

    private YmlMcpDescriptorParser()
    {
    }

    public static LoadedMcpTool parse( final String source, final DescriptorKey key )
    {
        final Mapping mapping;
        try
        {
            mapping = PARSER.parse( source, Mapping.class, key.getApplicationKey() );
        }
        catch ( UncheckedIOException e )
        {
            throw new IllegalArgumentException( "Invalid MCP YAML: " + e.getMessage(), e );
        }
        if ( mapping == null )
        {
            throw new IllegalArgumentException( "MCP descriptor must be an object" );
        }
        if ( mapping.inputSchema == null )
        {
            throw new IllegalArgumentException( "MCP descriptor inputSchema must be an object" );
        }
        final var tool = new Tool( key.getName(), mapping.title, mapping.description, mapping.inputSchema, mapping.outputSchema,
                                   mapping.annotations, mapping.meta, mapping.icons );
        return new LoadedMcpTool( new McpDescriptor( key, mapping.allow ), tool, mapping.scope );
    }

    private static final class Mapping
    {
        private PrincipalKeys allow = PrincipalKeys.empty();

        private Optional<String> scope = Optional.empty();

        public @Nullable String title;

        public @Nullable String description;

        public @Nullable Map<String, @Nullable Object> inputSchema;

        public @Nullable Map<String, @Nullable Object> outputSchema;

        public @Nullable ToolAnnotations annotations;

        @JsonProperty("_meta")
        public @Nullable Map<String, @Nullable Object> meta;

        public @Nullable List<Icon> icons;

        @JsonSetter
        public void setScope( final JsonNode value )
        {
            if ( !value.isTextual() || !ScopeNames.isScope( value.textValue() ) )
            {
                throw new IllegalArgumentException( "MCP tool scope must be a valid scope ID" );
            }
            this.scope = Optional.of( value.textValue() );
        }

        @JsonSetter
        public void setScopes( final JsonNode value )
        {
            throw new IllegalArgumentException( "MCP tool scopes must be declared with a single scope field" );
        }

        @JsonSetter(nulls = Nulls.FAIL)
        public void setKind( final String kind )
        {
            if ( !"MCPTool".equals( kind ) )
            {
                throw new IllegalArgumentException( "MCP descriptor kind must be MCPTool" );
            }
        }

        @JsonSetter(nulls = Nulls.FAIL)
        public void setAllow( final PrincipalKeys allow )
        {
            this.allow = allow;
        }
    }
}
