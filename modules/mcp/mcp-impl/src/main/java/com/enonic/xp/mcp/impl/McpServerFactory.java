package com.enonic.xp.mcp.impl;

import java.util.function.Consumer;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import com.fasterxml.jackson.databind.ObjectMapper;

import com.enonic.xp.mcp.impl.McpToolCatalog.InsufficientScope;
import com.enonic.xp.security.token.ScopeService;
import com.enonic.xp.security.token.XpScopes;
import com.enonic.xp.server.VersionInfo;
import com.enonic.xp.web.HttpStatus;

import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.json.schema.jackson2.DefaultJsonSchemaValidator;
import io.modelcontextprotocol.modern.McpSchema.CacheScope;
import io.modelcontextprotocol.modern.McpSchema.Implementation;
import io.modelcontextprotocol.modern.server.McpRequestContext;
import io.modelcontextprotocol.modern.server.McpServer;
import io.modelcontextprotocol.modern.server.feature.McpChangePublisher;
import io.modelcontextprotocol.modern.server.feature.McpSyncTool;
import io.modelcontextprotocol.modern.server.feature.McpSyncToolRepository;
import io.modelcontextprotocol.modern.server.feature.ToolsFeature;
import io.modelcontextprotocol.modern.server.feature.ToolsPage;
import io.modelcontextprotocol.modern.server.transport.HttpServletMcpTransport;

@NullMarked
@Component(service = McpServerFactory.class)
public final class McpServerFactory
{
    private final McpSyncToolRepository tools;

    private final McpChangePublisher changes;

    private final ScopeService scopeService;

    @Activate
    public McpServerFactory( @Reference final McpSyncToolRepository tools, @Reference final McpCatalog catalog,
                             @Reference final ScopeService scopeService )
    {
        this( tools, catalog.changes(), scopeService );
    }

    McpServerFactory( final McpSyncToolRepository tools, final McpChangePublisher changes )
    {
        this( tools, changes, XpScopes::all );
    }

    private McpServerFactory( final McpSyncToolRepository tools, final McpChangePublisher changes, final ScopeService scopeService )
    {
        this.tools = tools;
        this.changes = changes;
        this.scopeService = scopeService;
    }

    public HttpServletMcpTransport createTransport( final String endpoint, final Consumer<String> challengeWriter )
    {
        final var objectMapper = new ObjectMapper();
        final var jsonMapper = new JacksonMcpJsonMapper( objectMapper );
        final var httpTools = new HttpToolRepository( tools, scopeService, challengeWriter );
        final var server = McpServer.builder()
            .serverInfo( Implementation.builder( "Enonic XP", VersionInfo.get().getVersion() ).build() )
            .jsonMapper( jsonMapper )
            .feature( ToolsFeature.ofSync( httpTools, jsonMapper, new DefaultJsonSchemaValidator( objectMapper ), 0L, CacheScope.PRIVATE ) )
            .subscriptions( changes )
            .build();
        return HttpServletMcpTransport.builder( server ).jsonMapper( jsonMapper ).endpoint( endpoint )
            .errorStatus( InsufficientScope.CODE, HttpStatus.FORBIDDEN.value() ).build();
    }

    private record HttpToolRepository(McpSyncToolRepository delegate, ScopeService scopeService, Consumer<String> challengeWriter)
        implements McpSyncToolRepository
    {
        @Override
        public ToolsPage list( final McpRequestContext context, final @Nullable String cursor )
        {
            return delegate.list( context, cursor );
        }

        @Override
        public @Nullable McpSyncTool find( final McpRequestContext context, final String name )
        {
            try
            {
                return delegate.find( context, name );
            }
            catch ( InsufficientScope e )
            {
                challengeWriter.accept( scopeService.insufficientScopeChallenge( e.scope() ) );
                throw e;
            }
        }
    }
}
