package com.enonic.xp.mcp.impl;

import java.util.Map;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.mcp.McpDescriptor;
import com.enonic.xp.security.PrincipalKeys;

import io.modelcontextprotocol.modern.McpSchema.Tool;

@NullMarked
final class McpTestTools
{
    private McpTestTools()
    {
    }

    static LoadedMcpTool loaded( final String key )
    {
        final var descriptorKey = DescriptorKey.from( key );
        return loaded( descriptorKey, Tool.builder( descriptorKey.getName(), Map.of() ).build() );
    }

    static LoadedMcpTool loaded( final String application, final Tool tool )
    {
        return loaded( DescriptorKey.from( application + ":" + tool.name() ), tool );
    }

    static LoadedMcpTool loaded( final DescriptorKey key, final Tool tool )
    {
        return new LoadedMcpTool( new McpDescriptor( key, PrincipalKeys.empty() ), tool );
    }
}
