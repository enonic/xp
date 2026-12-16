package com.enonic.xp.mcp.impl;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.NullMarked;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.security.token.ScopeService;
import com.enonic.xp.security.token.XpScopes;

import io.modelcontextprotocol.modern.McpSchema.Tool;
import io.modelcontextprotocol.modern.server.feature.McpChangeFeed;
import io.modelcontextprotocol.modern.server.feature.McpChangePublisher;
import io.modelcontextprotocol.modern.server.feature.ServerChange;

@NullMarked
@Component(service = McpCatalog.class)
public final class McpCatalog
{
    private static final Logger LOG = LoggerFactory.getLogger( McpCatalog.class );

    private final McpDescriptorServiceImpl descriptors;

    private final ApplicationService applications;

    private final Logger log;

    private final ScopeService scopeService;

    private final McpChangeFeed changeFeed = new McpChangeFeed();

    private volatile Snapshot snapshot = new Snapshot( List.of() );

    private List<ToolDefinition> definitions = List.of();

    private Map<ApplicationKey, String> failures = Map.of();

    @Activate
    public McpCatalog( @Reference final McpDescriptorServiceImpl descriptors, @Reference final ApplicationService applications,
                       @Reference final ScopeService scopeService )
    {
        this( descriptors, applications, scopeService, LOG );
    }

    McpCatalog( final McpDescriptorServiceImpl descriptors, final ApplicationService applications )
    {
        this( descriptors, applications, LOG );
    }

    McpCatalog( final McpDescriptorServiceImpl descriptors, final ApplicationService applications, final Logger log )
    {
        this( descriptors, applications, XpScopes::all, log );
    }

    McpCatalog( final McpDescriptorServiceImpl descriptors, final ApplicationService applications, final ScopeService scopeService,
                final Logger log )
    {
        this.scopeService = scopeService;
        this.descriptors = descriptors;
        this.applications = applications;
        this.log = log;
    }

    @Activate
    public void activate()
    {
        try
        {
            refresh();
        }
        catch ( RuntimeException e )
        {
            log.warn( "Cannot load MCP catalog", e );
        }
    }

    public Snapshot snapshot()
    {
        return snapshot;
    }

    public synchronized void refresh()
    {
        final var tools = new ArrayList<LoadedMcpTool>();
        final var knownScopes = scopeService.getScopes().getIds();
        final var failed = new HashMap<ApplicationKey, String>();
        final var started = applications.getInstalledApplications().stream()
            .filter( Application::isStarted )
            .map( Application::getKey )
            .sorted( Comparator.comparing( ApplicationKey::toString ) )
            .toList();
        for ( var application : started )
        {
            try
            {
                final var loaded = descriptors.getLoadedByApplication( application ).stream()
                    .sorted( Comparator.comparing( entry -> entry.descriptor().getKey().getName() ) )
                    .toList();
                validateNames( loaded );
                loaded.forEach( entry -> validateScope( entry, knownScopes ) );
                tools.addAll( loaded );
            }
            catch ( RuntimeException e )
            {
                final var message = String.valueOf( e.getMessage() );
                failed.put( application, message );
                if ( !message.equals( failures.get( application ) ) )
                {
                    log.warn( "Cannot load MCP tools for application {}; its tools are excluded from the catalog", application, e );
                }
            }
        }
        for ( var application : failures.keySet() )
        {
            if ( failed.containsKey( application ) )
            {
                continue;
            }
            if ( started.contains( application ) )
            {
                log.info( "MCP tools for application {} loaded again; its tools are back in the catalog", application );
            }
            else
            {
                log.info( "Cleared MCP load failure for application {}; the application is no longer started", application );
            }
        }
        failures = Map.copyOf( failed );
        if ( !sameTools( snapshot.tools(), tools ) )
        {
            snapshot = new Snapshot( tools );
        }
        final var current = tools.stream()
            .map( entry -> new ToolDefinition( entry.descriptor().getKey(), entry.tool() ) )
            .toList();
        final var previous = definitions;
        definitions = current;
        if ( !previous.equals( current ) )
        {
            changeFeed.broadcast( new ServerChange.ToolsListChanged() );
        }
    }

    public Set<String> scopes()
    {
        return snapshot.tools().stream().flatMap( entry -> entry.scope().stream() )
            .collect( Collectors.toUnmodifiableSet() );
    }

    boolean hasScope( final String required )
    {
        return scopeService.hasScope( required );
    }

    private static void validateScope( final LoadedMcpTool entry, final Set<String> knownScopes )
    {
        entry.scope().ifPresent( scope -> {
            if ( !knownScopes.contains( scope ) )
            {
                throw new IllegalArgumentException( "Unknown OAuth scope for MCP tool " + entry.tool().name() + ": " + scope );
            }
        } );
    }

    public McpChangePublisher changes()
    {
        return changeFeed;
    }

    private static void validateNames( final List<LoadedMcpTool> tools )
    {
        final var names = new HashSet<String>();
        for ( var entry : tools )
        {
            final var name = McpNames.qualify( entry.descriptor().getKey() );
            if ( !names.add( name ) )
            {
                throw new IllegalArgumentException( "Duplicate public MCP tool " + name );
            }
        }
    }

    private static boolean sameTools( final List<LoadedMcpTool> previous, final List<LoadedMcpTool> current )
    {
        if ( previous.size() != current.size() )
        {
            return false;
        }
        for ( int i = 0; i < previous.size(); i++ )
        {
            final var before = previous.get( i );
            final var after = current.get( i );
            if ( !before.descriptor().getKey().equals( after.descriptor().getKey() ) ||
                !before.descriptor().getAllowedPrincipals().equals( after.descriptor().getAllowedPrincipals() ) ||
                !before.scope().equals( after.scope() ) ||
                !before.tool().equals( after.tool() ) )
            {
                return false;
            }
        }
        return true;
    }

    public record Snapshot(List<LoadedMcpTool> tools)
    {
        public Snapshot
        {
            tools = List.copyOf( tools );
        }
    }

    private record ToolDefinition(DescriptorKey key, Tool tool)
    {
    }
}
