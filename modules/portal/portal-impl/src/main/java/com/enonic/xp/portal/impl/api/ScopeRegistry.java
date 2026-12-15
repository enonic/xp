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
import java.util.stream.Collectors;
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
import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.security.auth.AccessTokenInfo;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.security.token.AccessTokenService;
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
 * Resolves the scopes that are defined in this XP instance: the built-in scopes and the scopes that installed
 * applications define in their scopes descriptor. The scopes are available as a complete list, or limited to the
 * scopes that apply to a set of vhost mappings. A scope applies to a mapping if the mapping serves an API that requires
 * the scope, or if the scope includes such a scope.
 * <p>
 * Scope identifiers of applications are not prefixed with the application key, therefore two applications can define
 * scopes with the same identifier. A scope identifier that an API requires is resolved as follows:
 * <ol>
 * <li>the scope of the application that owns the API, if that application defines the identifier;</li>
 * <li>otherwise, the scope of the only application that defines the identifier.</li>
 * </ol>
 * A scope includes only scopes of the same application. If the mappings serve two applications that define the same
 * identifier, the identifier is ambiguous for those mappings and is not offered.
 * <p>
 * A mapping serves the APIs that its target reaches, except those that its API filter rejects:
 * <ul>
 * <li>management endpoint: the APIs mounted on {@code management}, or the single API that the target specifies
 * ({@code /<application>:<api>});</li>
 * <li>web endpoint, target under {@code /api}: the APIs mounted on {@code web}, or the single API that the target
 * specifies;</li>
 * <li>web endpoint, target under {@code /webapp/<app>}: the APIs mounted by that web application; target
 * {@code /webapp}: the APIs mounted by any web application;</li>
 * <li>web endpoint, target under {@code /site}: the APIs that any installed application mounts on sites, because the
 * sites below a target are determined by content;</li>
 * <li>web endpoint, target under {@code /admin}: the APIs mounted on admin tools and on sites;</li>
 * <li>web endpoint, root target: all of the above.</li>
 * </ul>
 * A mapping with any other target serves no APIs.
 * <p>
 * A configured mapping whose target contains a reference to a group of its host pattern ({@code $}) serves a different
 * target for each host. Such a mapping offers no scopes. For the detection of ambiguous identifiers it counts as
 * serving every API that the part of its target before the reference reaches.
 * <p>
 * An access token that this XP instance did not issue was not granted against the scopes defined here. An identifier
 * that two applications define is therefore not counted as a scope of such a token.
 */
@Component(service = {ScopeRegistry.class, ScopeService.class})
@NullMarked
public class ScopeRegistry
    implements ScopeService
{
    private static final Logger LOG = LoggerFactory.getLogger( ScopeRegistry.class );

    private static final String API_BASE = "/api";

    private static final String WEBAPP_BASE = "/webapp";

    private static final String WEBAPP_PREFIX = WEBAPP_BASE + "/";

    private static final String SITE_BASE = "/site";

    private static final String ADMIN_BASE = "/admin";

    private final ApplicationService applicationService;

    private final ScopeDescriptorService scopeDescriptorService;

    private final ApiDescriptorService apiDescriptorService;

    private final DynamicUniversalApiHandlerRegistry universalApiHandlerRegistry;

    private final SiteService siteService;

    private final WebappService webappService;

    private final AdminToolDescriptorService adminToolDescriptorService;

    private final AccessTokenService accessTokenService;

    private final Set<String> reported = ConcurrentHashMap.newKeySet();

    @Activate
    public ScopeRegistry( @Reference final ApplicationService applicationService,
                          @Reference final ScopeDescriptorService scopeDescriptorService,
                          @Reference final ApiDescriptorService apiDescriptorService,
                          @Reference final DynamicUniversalApiHandlerRegistry universalApiHandlerRegistry,
                          @Reference final SiteService siteService, @Reference final WebappService webappService,
                          @Reference final AdminToolDescriptorService adminToolDescriptorService,
                          @Reference final AccessTokenService accessTokenService )
    {
        this.accessTokenService = accessTokenService;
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

    @Override
    public boolean hasScope( final String scope )
    {
        return withUnambiguousToken().callWith( () -> ScopeService.super.hasScope( scope ) );
    }

    @Override
    public boolean hasScope( final ApplicationKey application, final String scope )
    {
        return withUnambiguousToken().callWith( () -> ScopeService.super.hasScope( application, scope ) );
    }

    /**
     * Returns the scope identifiers that two or more installed applications define. Such an identifier is not counted
     * as a scope of an access token that another issuer than this XP instance issued.
     *
     * @return the identifiers
     */
    public Set<String> getAmbiguousIds()
    {
        final Map<String, Long> definers =
            defined().values().stream().flatMap( Scopes::stream ).collect( Collectors.groupingBy( Scope::getId, Collectors.counting() ) );
        return definers.entrySet().stream().filter( entry -> entry.getValue() > 1 ).map( Map.Entry::getKey ).collect( Collectors.toSet() );
    }

    /**
     * Returns the current context, with the identifiers that several applications define removed from an access token
     * that another issuer than this XP instance issued.
     */
    private Context withUnambiguousToken()
    {
        final Context context = ContextAccessor.current();
        final AuthenticationInfo authInfo = context.getAuthInfo();
        final AccessTokenInfo accessToken = authInfo.getAccessToken();
        if ( accessToken == null || accessTokenService.getIssuer().equals( accessToken.getIssuer() ) )
        {
            return context;
        }
        final Set<String> ambiguous = getAmbiguousIds();
        final Set<String> kept =
            accessToken.getScope().stream().filter( id -> !ambiguous.contains( id ) ).collect( Collectors.toCollection( LinkedHashSet::new ) );
        if ( kept.size() == accessToken.getScope().size() )
        {
            return context;
        }
        return ContextBuilder.copyOf( context )
            .authInfo( AuthenticationInfo.copyOf( authInfo )
                           .accessToken( AccessTokenInfo.create()
                                             .issuer( accessToken.getIssuer() )
                                             .clientId( accessToken.getClientId() )
                                             .grantId( accessToken.getGrantId() )
                                             .scope( kept )
                                             .audience( accessToken.getAudience() )
                                             .build() )
                           .build() )
            .build();
    }

    /**
     * Returns the scopes that can be granted for the specified mappings: the scopes required by the APIs that the
     * mappings serve and the scopes that include them. {@link #getConflicts Ambiguous identifiers} are excluded.
     * <p>
     * Each returned application scope lists every scope that it includes, directly or indirectly.
     * {@link XpScopes#GLOBAL} is returned whenever at least one scope is returned, and includes all returned scopes.
     *
     * @param mappings            the vhost mappings
     * @param managementByDefault {@code true} to include the management endpoint, which is served without a mapping
     *                            when no mapping is configured for it
     * @return the scopes that can be granted
     */
    public Scopes getScopes( final Iterable<VirtualHost> mappings, final boolean managementByDefault )
    {
        return offer( mappings, managementByDefault ).scopes();
    }

    /**
     * Returns the scope identifiers that are ambiguous for the specified mappings. An identifier is ambiguous if two
     * applications define it and both definitions are present. A scope is present if the mappings serve an API of the
     * application that defines it, or if a scope that can be granted for the mappings includes it.
     *
     * @param mappings            the vhost mappings
     * @param managementByDefault {@code true} to include the management endpoint, which is served without a mapping
     *                            when no mapping is configured for it
     * @return the ambiguous scope identifiers
     */
    public Set<String> getConflicts( final Iterable<VirtualHost> mappings, final boolean managementByDefault )
    {
        return offer( mappings, managementByDefault ).conflicts();
    }

    /**
     * Returns the scopes that a request to the API at the specified path may require, for use in an authentication
     * challenge: the scope of the API, or the scopes that its handler supports. The API is identified by the first
     * path segment of the form {@code <application>:<api>} that is the first segment or follows an {@code api} or
     * {@code _} segment. The {@code global} scope is omitted.
     *
     * @param mapping the vhost mapping of the request
     * @param path    the request path within the target of the mapping
     * @return the scope identifiers in alphabetical order, empty if the path identifies no API, the API supports no
     * scope, the API filter of the mapping rejects the API, or none of its scopes can be granted for the mapping
     */
    public List<String> getChallengeScopes( final VirtualHost mapping, final String path )
    {
        final String[] segments = path.split( "/" );
        for ( int i = 1; i < segments.length; i++ )
        {
            if ( segments[i].contains( ":" ) && ( i == 1 || "api".equals( segments[i - 1] ) || "_".equals( segments[i - 1] ) ) )
            {
                final Set<String> supported = supportedScopes( mapping, segments[i] );
                if ( supported.isEmpty() )
                {
                    return List.of();
                }
                final Scopes grantable = getScopes( List.of( mapping ), false );
                return supported.stream()
                    .filter( scope -> !XpScopes.GLOBAL.equals( scope ) )
                    .filter( scope -> grantable.get( scope ).isPresent() )
                    .sorted()
                    .toList();
            }
        }
        return List.of();
    }

    private Set<String> supportedScopes( final VirtualHost mapping, final String name )
    {
        final DescriptorKey key;
        try
        {
            key = DescriptorKey.from( name );
        }
        catch ( IllegalArgumentException e )
        {
            return Set.of();
        }
        if ( mapping.getApiFilter().filter( filter -> !filter.accept( key ) ).isPresent() )
        {
            return Set.of();
        }
        final DynamicUniversalApiHandler handler = universalApiHandlerRegistry.getApiHandler( key );
        if ( handler != null )
        {
            return handler.getSupportedScopes();
        }
        return applications().filter( key.getApplicationKey()::equals )
            .flatMap( application -> apiDescriptorService.getByApplication( application ).stream() )
            .filter( api -> api.getKey().equals( key ) )
            .findFirst()
            .map( ApiDescriptor::getSupportedScopes )
            .orElse( Set.of() );
    }

    private record Offer(Scopes scopes, Set<String> conflicts)
    {
    }

    private Offer offer( final Iterable<VirtualHost> mappings, final boolean managementByDefault )
    {
        Predicate<ApiDescriptor> served = managementByDefault ? api -> api.getMount().contains( "management" ) : api -> false;
        Predicate<ApiDescriptor> possible = api -> false;
        for ( final VirtualHost mapping : mappings )
        {
            final Predicate<ApiDescriptor> exposed =
                mapping.getApiFilter().<Predicate<ApiDescriptor>>map( filter -> api -> filter.accept( api.getKey() ) ).orElse( api -> true );
            final String target = mapping.getTarget();
            final int reference = target.indexOf( '$' );
            if ( reference < 0 )
            {
                served = served.or( servedBy( mapping.getConnector(), target ).and( exposed ) );
            }
            else
            {
                final String fixed = target.substring( 0, Math.max( target.lastIndexOf( '/', reference ), 1 ) );
                possible = possible.or( servedBy( mapping.getConnector(), fixed ).and( exposed ) );
            }
        }
        final Predicate<ApiDescriptor> anyServed = served;
        final Predicate<ApiDescriptor> anyPossible = possible;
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
        Stream.concat( universalApiHandlerRegistry.getAllApiHandlers().stream().map( DynamicUniversalApiHandler::getApiDescriptor ),
                       applications().flatMap( application -> apiDescriptorService.getByApplication( application ).stream() ) )
            .filter( anyPossible )
            .forEach( api -> defined.getOrDefault( api.getKey().getApplicationKey(), Scopes.empty() ).forEach( there::add ) );

        final Scope global = XpScopes.all().get( XpScopes.GLOBAL ).orElseThrow();
        if ( !offered.isEmpty() )
        {
            offered.add( global );
        }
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
        final List<Scope> unambiguous =
            all( defined ).stream().filter( scope -> offered.contains( scope ) && !definers.containsKey( scope.getId() ) ).toList();
        final Set<String> others =
            unambiguous.stream().filter( scope -> scope != global ).map( Scope::getId ).collect( Collectors.toCollection( LinkedHashSet::new ) );
        final Scopes scopes = unambiguous.stream()
            .map( scope -> scope == global
                ? withIncludes( scope, others )
                : ApplicationKey.SYSTEM.equals( scope.getApplication() ) ? scope : withIncludes( scope, included.get( scope ) ) )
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
     * Returns the scopes of each installed application that defines at least one scope.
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
     * Returns the scopes among which a scope identifier is resolved: the built-in scopes and the scopes of the
     * application that owns the identifier. The owner is the specified application if it defines the identifier,
     * otherwise the only application that defines it.
     *
     * @param asker   the application of the API that requires the scope, or {@code null} if unknown
     * @param id      the scope identifier
     * @param defined the scopes of each application
     * @return the scopes, or {@code null} if several other applications define the identifier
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

    private Predicate<ApiDescriptor> servedBy( final String connector, final String target )
    {
        if ( DispatchConstants.MANAGEMENT_CONNECTOR.equals( connector ) )
        {
            return management( target );
        }
        if ( !DispatchConstants.WEB_CONNECTOR.equals( connector ) )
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
        if ( WEBAPP_BASE.equals( target ) )
        {
            final Set<DescriptorKey> mounted = new HashSet<>();
            applications().forEach( application -> mounted.addAll( webappMounts( application ) ) );
            return api -> mounted.contains( api.getKey() );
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
     * Returns a predicate for the APIs that a management target reaches: all APIs mounted on the endpoint for the root
     * target, or the single API that the target specifies ({@code /<application>:<api>}).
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
     * Returns a predicate for the APIs that an {@code /api} target reaches: the single API that the target specifies,
     * or all APIs mounted on the endpoint.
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
