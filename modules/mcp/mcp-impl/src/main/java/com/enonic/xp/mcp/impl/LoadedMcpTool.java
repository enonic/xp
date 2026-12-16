package com.enonic.xp.mcp.impl;

import java.util.Optional;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.mcp.McpDescriptor;

import io.modelcontextprotocol.modern.McpSchema.Tool;

import static java.util.Objects.requireNonNull;

@NullMarked
public record LoadedMcpTool(McpDescriptor descriptor, Tool tool, Optional<String> scope)
{
    public LoadedMcpTool( final McpDescriptor descriptor, final Tool tool )
    {
        this( descriptor, tool, Optional.empty() );
    }

    public LoadedMcpTool
    {
        requireNonNull( descriptor, "descriptor" );
        requireNonNull( scope, "scope" );
        McpToolAdapter.validateTool( requireNonNull( tool, "tool" ) );
    }
}
