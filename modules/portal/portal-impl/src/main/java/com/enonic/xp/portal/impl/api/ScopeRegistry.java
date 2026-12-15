package com.enonic.xp.portal.impl.api;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.enonic.xp.admin.tool.AdminToolDescriptorService;
import com.enonic.xp.api.ApiDescriptor;
import com.enonic.xp.api.ApiDescriptorService;
import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.security.token.Scope;
import com.enonic.xp.security.token.ScopeService;
import com.enonic.xp.security.token.Scopes;
import com.enonic.xp.security.token.XpScopes;
import com.enonic.xp.site.SiteDescriptor;
import com.enonic.xp.site.SiteService;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.webapp.WebappDescriptor;
import com.enonic.xp.webapp.WebappService;

/**
 * The scopes defined here, XP's own and those the installed applications define in their scopes descriptors, as a
 * whole or for what a vhost mapping serves: the scopes that let a token into an API the mapping serves, which are those
 * the API accepts, or its operations take, and those that include them.
 * <p>
 * An application names its scopes as it likes, so two may define a scope of the same id. The scope an API names is its
 * own application's where that defines one of the id, and otherwise the one application's that does. What a scope
 * includes is what its own application says. Where mappings serve APIs of two applications that define one id, the id
 * is not offered there: a token that carried it would say nothing about which was approved.
 * <p>
 * A mapping serves the APIs its target reaches, less those its API filter rejects. On the management endpoint those are the APIs
 * mounted on {@code management}, or the one the target names, {@code /<application>:<api>}. On the web endpoint: under {@code /api}, the APIs mounted on
 * {@code web}, or the one the target names; under {@code /webapp/<app>}, the APIs that web
 * application mounts; under {@code /site}, the APIs any installed application mounts on sites, as
 * which sites lie under a target is content, not configuration; under {@code /admin}, the APIs
 * mounted on admin tools and on sites; at the root, all of these. Any other target serves none.
 */
@Component(service = {ScopeRegistry.class, ScopeService.class})
@NullMarked
public class ScopeRegistry
    implements ScopeService
{
    private static final Logger LOG = LoggerFactory.getLogger( ScopeRegistry.class );

    private static final String API_BASE = "/api";

    private static final String WEBAPP_PREFIX = "/webapp/";

    private static final String SITE_BASE = "/site";

    private static final String ADMIN_BASE = "/admin";

    private final ApplicationService applicationService;

    private final ScopeDescriptorService scopeDescriptorService;

    private final ApiDescriptorService apiDescriptorService;

    private final DynamicUniversalApiHandlerRegistry universalApiHandlerRegistry;

    private final SiteService siteService;

    private final WebappService webappService;

    private final AdminToolDescriptorService adminToolDescriptorService;

    private final Set<String> reported = ConcurrentHashMap.newKeySet();

    @Activate
    public ScopeRegistry( @Reference final ApplicationService applicationService,
                          @Reference final ScopeDescriptorService scopeDescriptorService,
                          @Reference final ApiDescriptorService apiDescriptorService,
                          @Reference final DynamicUniversalApiHandlerRegistry universalApiHandlerRegistry,
                          @Reference final SiteService siteService, @Reference final WebappService webappService,
                          @Reference final AdminToolDescriptorService adminToolDescriptorService )
    {
        this.applicationService = applicationService;
        this.scopeDescriptorService = scopeDescriptorService;
        this.apiDescriptorService = apiDescriptorService;
        this.universalApiHandlerRegistry = universalApiHandlerRegistry;
        this.siteService = siteService;
        this.webappService = webappService;
        this.adminToolDescriptorService = adminToolDescriptorService;
    }

    @Override
    public Scopes getScopes()
    {
        return all( defined() );
    }

    /**
     * The scopes that let a token into an API any of the mappings serves, less those of {@link #getConflicts ids}
     * that say nothing there. A scope of an application lists all it includes, directly or through others.
     *
     * @param managementByDefault whether the management endpoint is served too, as it is, without a
     *                            mapping of its own, when no mapping is configured for it
     */
    public Scopes getScopes( final Iterable<VirtualHost> mappings, final boolean managementByDefault )
    {
        return offer( mappings, managementByDefault ).scopes();
    }

    /**
     * The ids that say nothing where the mappings are served: those that are scopes of two applications there. An
     * application's scopes are there when the mappings serve an API of it, and so is a scope offered there with all it
     * includes.
     */
    public Set<String> getConflicts( final Iterable<VirtualHost> mappings, final boolean managementByDefault )
    {
        return offer( mappings, managementByDefault ).conflicts();
    }

    private record Offer(Scopes scopes, Set<String> conflicts)
    {
    }

    private Offer offer( final Iterable<VirtualHost> mappings, final boolean managementByDefault )
    {
        Predicate<ApiDescriptor> served = managementByDefault ? api -> api.getMount().contains( "management" ) : api -> false;
        for ( final VirtualHost mapping : mappings )
        {
            final Predicate<ApiDescriptor> exposed =
                mapping.getApiFilter().<Predicate<ApiDescriptor>>map( filter -> api -> filter.accept( api.getKey() ) ).orElse( api -> true );
            served = served.or( servedBy( mapping ).and( exposed ) );
        }
        final Predicate<ApiDescriptor> anyServed = served;
        final Map<ApplicationKey, Scopes> defined = defined();
        final Set<Scope> offered = Collections.newSetFromMap( new IdentityHashMap<>() );
        final Set<Scope> there = Collections.newSetFromMap( new IdentityHashMap<>() );
        final BiConsumer<ApplicationKey, Set<String>> offer = ( application, supported ) -> {
            defined.getOrDefault( application, Scopes.empty() ).forEach( there::add );
            supported.forEach( id -> {
                final Scopes meant = meant( application, id, defined );
                if ( meant != null )
                {
                    meant.stream().filter( scope -> meant.expand( Set.of( scope.getId() ) ).contains( id ) ).forEach( offered::add );
                }
            } );
        };
        universalApiHandlerRegistry.getAllApiHandlers()
            .stream()
            .filter( handler -> anyServed.test( handler.getApiDescriptor() ) )
            .forEach( handler -> offer.accept( handler.getApiDescriptor().getKey().getApplicationKey(), handler.getSupportedScopes() ) );
        applications().flatMap( application -> apiDescriptorService.getByApplication( application ).stream() )
            .filter( anyServed )
            .forEach( api -> offer.accept( api.getKey().getApplicationKey(), api.getSupportedScopes() ) );

        final Map<Scope, Set<String>> included = new IdentityHashMap<>();
        offered.forEach( scope -> {
            final Scopes own = defined.getOrDefault( scope.getApplication(), XpScopes.all() );
            final Set<String> ids = new LinkedHashSet<>( own.expand( Set.of( scope.getId() ) ) );
            ids.forEach( id -> own.get( id ).ifPresent( there::add ) );
            ids.remove( scope.getId() );
            included.put( scope, ids );
        } );

        final Map<String, Set<String>> definers = new HashMap<>();
        there.forEach(
            scope -> definers.computeIfAbsent( scope.getId(), id -> new TreeSet<>() ).add( String.valueOf( scope.getApplication() ) ) );
        definers.values().removeIf( applications -> applications.size() < 2 );
        definers.forEach( ( id, applications ) -> {
            if ( reported.add( id + " " + applications ) )
            {
                LOG.warn( "Scope [{}] is not offered where APIs of applications {} are served together: each defines it", id,
                          applications );
            }
        } );
        final Scopes scopes = all( defined ).stream()
            .filter( scope -> offered.contains( scope ) && !definers.containsKey( scope.getId() ) )
            .map( scope -> ApplicationKey.SYSTEM.equals( scope.getApplication() ) ? scope : withIncludes( scope, included.get( scope ) ) )
            .collect( Scopes.collector() );
        return new Offer( scopes, Set.copyOf( definers.keySet() ) );
    }

    private static Scope withIncludes( final Scope scope, final Set<String> includes )
    {
        return Scope.create()
            .id( scope.getId() )
            .title( scope.getTitle() )
            .description( scope.getDescription() )
            .application( scope.getApplication() )
            .titleI18nKey( scope.getTitleI18nKey() )
            .descriptionI18nKey( scope.getDescriptionI18nKey() )
            .includes( includes )
            .required( scope.isRequired() )
            .build();
    }

    /**
     * The scopes each installed application defines, for those that define any.
     */
    private Map<ApplicationKey, Scopes> defined()
    {
        final Map<ApplicationKey, Scopes> defined = new LinkedHashMap<>();
        applications().forEach( application -> {
            final Scopes scopes = scopeDescriptorService.getByApplication( application );
            if ( scopes.isNotEmpty() )
            {
                defined.put( application, scopes );
            }
        } );
        return defined;
    }

    private static Scopes all( final Map<ApplicationKey, Scopes> defined )
    {
        return Stream.concat( XpScopes.all().stream(), defined.values().stream().flatMap( Scopes::stream ) ).collect( Scopes.collector() );
    }

    /**
     * The scopes an id is read among: XP's, with those of the application whose scope the id is. That is the
     * application that asks, where it defines one of the id, and otherwise the one application that does. Null when
     * several others do, as the id then says nothing about which is meant.
     *
     * @param asker the application of the API that names the scope, or null when it is not known
     */
    private static @Nullable Scopes meant( final @Nullable ApplicationKey asker, final String id,
                                           final Map<ApplicationKey, Scopes> defined )
    {
        if ( XpScopes.isReserved( id ) )
        {
            return XpScopes.all();
        }
        final Scopes own = asker == null ? null : defined.get( asker );
        if ( own != null && own.get( id ).isPresent() )
        {
            return Stream.concat( XpScopes.all().stream(), own.stream() ).collect( Scopes.collector() );
        }
        final List<Scopes> definers = defined.values().stream().filter( scopes -> scopes.get( id ).isPresent() ).toList();
        return definers.isEmpty() ? XpScopes.all() : definers.size() > 1
            ? null
            : Stream.concat( XpScopes.all().stream(), definers.getFirst().stream() ).collect( Scopes.collector() );
    }

    private Stream<ApplicationKey> applications()
    {
        return applicationService.getInstalledApplications().stream().map( Application::getKey );
    }

    private Predicate<ApiDescriptor> servedBy( final VirtualHost mapping )
    {
        final String target = mapping.getTarget();
        if ( DispatchConstants.MANAGEMENT_CONNECTOR.equals( mapping.getConnector() ) )
        {
            return management( target );
        }
        if ( !DispatchConstants.WEB_CONNECTOR.equals( mapping.getConnector() ) )
        {
            return api -> false;
        }
        if ( "/".equals( target ) )
        {
            final Set<DescriptorKey> mounted = new HashSet<>( siteMounts() );
            mounted.addAll( adminToolMounts() );
            applications().forEach( application -> mounted.addAll( webappMounts( application ) ) );
            return api -> api.getMount().contains( "web" ) || mounted.contains( api.getKey() );
        }
        if ( under( target, API_BASE ) )
        {
            return underApi( target, "web" );
        }
        if ( target.startsWith( WEBAPP_PREFIX ) )
        {
            final String application = target.substring( WEBAPP_PREFIX.length() ).split( "/", 2 )[0];
            final Set<DescriptorKey> mounted = application.isEmpty() ? Set.of() : webappMounts( applicationKey( application ) );
            return api -> mounted.contains( api.getKey() );
        }
        if ( under( target, SITE_BASE ) )
        {
            final Set<DescriptorKey> mounted = siteMounts();
            return api -> mounted.contains( api.getKey() );
        }
        if ( under( target, ADMIN_BASE ) )
        {
            final Set<DescriptorKey> mounted = new HashSet<>( siteMounts() );
            mounted.addAll( adminToolMounts() );
            return api -> mounted.contains( api.getKey() );
        }
        return api -> false;
    }

    /**
     * The APIs a management target reaches: all mounted on the endpoint at the root, or the one the target names, which
     * the endpoint serves at {@code /<application>:<api>}.
     */
    private static Predicate<ApiDescriptor> management( final String target )
    {
        if ( "/".equals( target ) )
        {
            return api -> api.getMount().contains( "management" );
        }
        if ( under( target, API_BASE ) )
        {
            return underApi( target, "management" );
        }
        final String named = target.substring( 1 ).split( "/", 2 )[0];
        return api -> api.getMount().contains( "management" ) && named.equals( api.getKey().toString() );
    }

    /**
     * The APIs under an {@code /api} target: the one it names, or all mounted on the endpoint.
     */
    private static Predicate<ApiDescriptor> underApi( final String target, final String mount )
    {
        if ( !under( target, API_BASE ) )
        {
            return api -> false;
        }
        final String named = target.length() > API_BASE.length() ? target.substring( API_BASE.length() + 1 ).split( "/", 2 )[0] : "";
        return api -> api.getMount().contains( mount ) && ( named.isEmpty() || named.equals( api.getKey().toString() ) );
    }

    private static boolean under( final String target, final String base )
    {
        return target.equals( base ) || target.startsWith( base + "/" );
    }

    private static @Nullable ApplicationKey applicationKey( final String name )
    {
        try
        {
            return ApplicationKey.from( name );
        }
        catch ( IllegalArgumentException e )
        {
            return null;
        }
    }

    private Set<DescriptorKey> siteMounts()
    {
        final Set<DescriptorKey> mounted = new HashSet<>();
        applications().map( siteService::getDescriptor )
            .filter( descriptor -> descriptor != null && descriptor.getApiMounts() != null )
            .map( SiteDescriptor::getApiMounts )
            .forEach( mounts -> mounts.forEach( mounted::add ) );
        return mounted;
    }

    private Set<DescriptorKey> webappMounts( final @Nullable ApplicationKey application )
    {
        final WebappDescriptor descriptor = application == null ? null : webappService.getDescriptor( application );
        final Set<DescriptorKey> mounted = new HashSet<>();
        if ( descriptor != null && descriptor.getApiMounts() != null )
        {
            descriptor.getApiMounts().forEach( mounted::add );
        }
        return mounted;
    }

    private Set<DescriptorKey> adminToolMounts()
    {
        final Set<DescriptorKey> mounted = new HashSet<>();
        adminToolDescriptorService.getAll().forEach( tool -> {
            if ( tool.getApiMounts() != null )
            {
                tool.getApiMounts().forEach( mounted::add );
            }
        } );
        return mounted;
    }
}
