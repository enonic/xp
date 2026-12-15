package com.enonic.xp.mcp.impl;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.descriptor.DescriptorKey;

import io.modelcontextprotocol.modern.McpException;
import io.modelcontextprotocol.modern.McpSchema.Tool;
import io.modelcontextprotocol.modern.server.McpRequestContext;
import io.modelcontextprotocol.modern.server.feature.McpSyncTool;
import io.modelcontextprotocol.modern.server.feature.McpSyncToolRepository;
import io.modelcontextprotocol.modern.server.feature.ToolsPage;

@NullMarked
@Component(service = McpSyncToolRepository.class)
public final class McpToolCatalog
    implements McpSyncToolRepository
{
    private final McpCatalog catalog;

    private final McpToolExecutor executor;

    private volatile Bindings bindings = new Bindings( new McpCatalog.Snapshot( List.of() ), Map.of() );

    @Activate
    public McpToolCatalog( @Reference final McpCatalog catalog, @Reference final McpToolExecutor executor )
    {
        this.catalog = catalog;
        this.executor = executor;
    }

    @Override
    public ToolsPage list( final McpRequestContext context, final @Nullable String cursor )
    {
        if ( cursor != null )
        {
            throw McpException.invalidParams( "Unknown tools cursor: " + cursor );
        }
        return ToolsPage.of( loadTools().values().stream().map( entry -> entry.binding().definition() ).toList() );
    }

    @Override
    public @Nullable McpSyncTool find( final McpRequestContext context, final String name )
    {
        final var entry = loadTools().get( name );
        if ( entry == null )
        {
            return null;
        }
        entry.scope().ifPresent( this::requireScope );
        return entry.binding();
    }

    private void requireScope( final String scope )
    {
        if ( ContextAccessor.current().getAuthInfo().getAccessToken() == null || !catalog.hasScope( scope ) )
        {
            throw new InsufficientScope( scope );
        }
    }

    private Map<String, Entry> loadTools()
    {
        final var snapshot = catalog.snapshot();
        final var current = bindings;
        if ( current.snapshot() == snapshot )
        {
            return current.tools();
        }
        final var rebuilt = new Bindings( snapshot, bind( snapshot ) );
        bindings = rebuilt;
        return rebuilt.tools();
    }

    private Map<String, Entry> bind( final McpCatalog.Snapshot snapshot )
    {
        final var tools = new LinkedHashMap<String, Entry>();
        tools.put( McpWhoAmITool.NAME, new Entry( McpWhoAmITool.BINDING, Optional.empty() ) );
        for ( var group : snapshot.groups() )
        {
            final var key = group.descriptor().getKey();
            for ( var tool : group.tools() )
            {
                final var publicTool = namespace( key, tool );
                final var required = Optional.ofNullable( group.toolScopes().get( tool.name() ) );
                final var binding = McpToolAdapter.bind( publicTool, ( name, arguments ) -> {
                    final var current = loadTools().get( name );
                    if ( current == null || !current.binding().definition().equals( publicTool ) || !current.scope().equals( required ) )
                    {
                        throw McpException.invalidParams( "MCP tool is no longer available: " + name );
                    }
                    return executor.execute( key, tool.name(), arguments );
                } );
                if ( tools.putIfAbsent( publicTool.name(), new Entry( binding, required ) ) != null )
                {
                    throw new IllegalArgumentException( "Duplicate public MCP tool " + publicTool.name() + " in " + key );
                }
            }
        }
        return Collections.unmodifiableMap( tools );
    }

    private static Tool namespace( final DescriptorKey key, final Tool tool )
    {
        final var name = McpNames.qualify( key, tool.name() );
        return new Tool( name, tool.title(), tool.description(), tool.inputSchema(), tool.outputSchema(), tool.annotations(),
                         tool.meta(), tool.icons() );
    }

    static final class InsufficientScope
        extends McpException
    {
        static final int CODE = -32090;

        private final String scope;

        InsufficientScope( final String scope )
        {
            super( CODE, "This tool requires OAuth scope: " + scope );
            this.scope = scope;
        }

        String scope()
        {
            return scope;
        }
    }

    private record Entry(McpSyncTool binding, Optional<String> scope)
    {
    }

    private record Bindings(McpCatalog.Snapshot snapshot, Map<String, Entry> tools)
    {
    }
}
