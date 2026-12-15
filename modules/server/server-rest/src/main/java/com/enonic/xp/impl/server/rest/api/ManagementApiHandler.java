package com.enonic.xp.impl.server.rest.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.net.MediaType;

import com.enonic.xp.core.internal.json.ObjectMapperHelper;
import com.enonic.xp.impl.server.rest.model.TaskResultJson;
import com.enonic.xp.portal.handler.WebHandlerHelper;
import com.enonic.xp.portal.universalapi.UniversalApiHandler;
import com.enonic.xp.security.token.ScopeService;
import com.enonic.xp.security.token.XpScopes;
import com.enonic.xp.task.TaskId;
import com.enonic.xp.web.HttpMethod;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;

/**
 * Base for the management APIs: a resource exposed on the management endpoint as {@code /<application>:<api>} with a
 * fixed set of routes, each bound to a verb ({@code list}, {@code create}, {@code prune}, ...). Several routes may map to
 * the same verb - that is how a deprecated path stays an alias of its replacement. Aliases resolve to the canonical
 * verb before the {@link ManagementApiPolicy} check, so an alias can never reach an operation its verb would not.
 */
public abstract class ManagementApiHandler
    implements UniversalApiHandler
{
    protected static final ObjectMapper MAPPER = ObjectMapperHelper.create();

    private static final Pattern PLACEHOLDER = Pattern.compile( "\\{([a-zA-Z]+)}" );

    private static final Area CONTENT = new Area( XpScopes.CMS_READ, XpScopes.CMS );

    private static final Area APP = new Area( XpScopes.APP_READ, XpScopes.GLOBAL );

    private static final Area IAM = new Area( XpScopes.IAM_READ, XpScopes.GLOBAL );

    private static final Area NONE = new Area( XpScopes.XP_READ, XpScopes.GLOBAL );

    /**
     * Maps each management API to its area, which determines the scope that a request requires: one scope for read
     * requests and one for all other requests. An API without an area of its own requires {@code xp.read} for read requests and {@code global} for all other requests. Because
     * the required scope depends on the request, the APIs are registered without a scope and perform the check after
     * the route is resolved. An API that is not listed requires no scope.
     */
    private static final Map<String, Area> AREAS =
        Map.ofEntries( Map.entry( "server:content", CONTENT ), Map.entry( "server:project", CONTENT ), Map.entry( "server:app", APP ),
                       Map.entry( "server:idprovider", IAM ), Map.entry( "server:repo", NONE ), Map.entry( "server:index", NONE ),
                       Map.entry( "server:snapshot", NONE ), Map.entry( "server:dump", NONE ), Map.entry( "server:export", NONE ),
                       Map.entry( "server:system", NONE ), Map.entry( "server:task", NONE ), Map.entry( "server:scheduler", NONE ),
                       Map.entry( "server:auditlog", NONE ) );

    private final String descriptorKey;

    private final ScopeService scopeService;

    private final List<Route> routes = new ArrayList<>();

    protected ManagementApiHandler( final String descriptorKey, final ScopeService scopeService )
    {
        this.descriptorKey = descriptorKey;
        this.scopeService = scopeService;
    }

    public final String getDescriptorKey()
    {
        return descriptorKey;
    }

    /**
     * Registers a route. {@code pattern} is a path relative to the API root, {@code "/"} being the root itself; a
     * {@code {name}} segment captures a path parameter.
     */
    protected final void route( final HttpMethod method, final String pattern, final String verb, final RouteHandler handler )
    {
        routes.add( new Route( method, pattern, verb, handler ) );
    }

    /**
     * Registers a route no vhost can switch off: it has no verb, so the {@link ManagementApiPolicy} of a mapping does
     * not apply to it.
     */
    protected final void route( final HttpMethod method, final String pattern, final RouteHandler handler )
    {
        routes.add( new Route( method, pattern, null, handler ) );
    }

    @Override
    public WebResponse handle( final WebRequest request )
    {
        final Match match = match( request );
        if ( match.route.isEmpty() )
        {
            return match.pathMatched
                ? error( HttpStatus.METHOD_NOT_ALLOWED, String.format( "Method %s not allowed", request.getMethod() ) )
                : error( HttpStatus.NOT_FOUND, String.format( "Path [%s] not found in API [%s]", match.apiPath, descriptorKey ) );
        }
        final Route route = match.route.get();

        final Optional<String> missingScope = scopeOf( route ).filter( scope -> !scopeService.hasScope( scope ) );
        if ( missingScope.isPresent() )
        {
            return WebResponse.create()
                .status( HttpStatus.FORBIDDEN )
                .header( "WWW-Authenticate", scopeService.insufficientScopeChallenge( missingScope.get() ) )
                .build();
        }

        if ( route.verb != null && !ManagementApiPolicy.of( descriptorKey ).allows( route.verb ) )
        {
            return error( HttpStatus.FORBIDDEN,
                          String.format( "Verb [%s] of API [%s] is not exposed on this virtual host", route.verb, descriptorKey ) );
        }

        try
        {
            return route.handler.handle( request, match.pathParams );
        }
        catch ( JsonProcessingException | IllegalArgumentException e )
        {
            return error( HttpStatus.BAD_REQUEST, e.getMessage() );
        }
    }

    /**
     * The route a request is for: the first whose path and method fit. Without one, whether a path fitted says if the
     * method or the path is what the API does not have.
     */
    private Match match( final WebRequest request )
    {
        final String apiPath = normalize( WebHandlerHelper.findApiPath( request, descriptorKey ) );

        boolean pathMatched = false;
        for ( final Route route : routes )
        {
            final Map<String, String> pathParams = route.match( apiPath );
            if ( pathParams == null )
            {
                continue;
            }
            pathMatched = true;
            if ( route.method == request.getMethod() )
            {
                return new Match( apiPath, Optional.of( route ), pathParams, true );
            }
        }
        return new Match( apiPath, Optional.empty(), Map.of(), pathMatched );
    }

    private record Area(String read, String change)
    {
    }

    private record Match(String apiPath, Optional<Route> route, Map<String, String> pathParams, boolean pathMatched)
    {
    }

    /**
     * The scopes of the routes the API has, so an API that only reads supports no scope for changing, and one that
     * only changes none for reading.
     */
    @Override
    public final Set<String> getSupportedScopes()
    {
        return routes.stream().map( this::scopeOf ).flatMap( Optional::stream ).collect( Collectors.toUnmodifiableSet() );
    }

    /**
     * Returns the scope that a route requires: the read scope of the area of the API for a read route, the scope of
     * the area for any other route. A route of an API that is not listed requires no scope.
     */
    private Optional<String> scopeOf( final Route route )
    {
        return Optional.ofNullable( AREAS.get( descriptorKey ) )
            .map( area -> route.method == HttpMethod.GET || route.method == HttpMethod.HEAD ? area.read : area.change );
    }

    protected final WebResponse json( final Object body )
        throws JsonProcessingException
    {
        return json( HttpStatus.OK, body );
    }

    protected final WebResponse json( final HttpStatus status, final Object body )
        throws JsonProcessingException
    {
        return WebResponse.create().status( status ).contentType( MediaType.JSON_UTF_8 ).body( MAPPER.writeValueAsString( body ) ).build();
    }

    /**
     * The response of every long-running command: {@code 202 Accepted} with the id of the task to poll.
     */
    protected final WebResponse accepted( final TaskId taskId )
        throws JsonProcessingException
    {
        return json( HttpStatus.ACCEPTED, new TaskResultJson( taskId ) );
    }

    protected final WebResponse error( final HttpStatus status, final String message )
    {
        try
        {
            return json( status, Map.of( "status", status.value(), "message", message == null ? status.getReasonPhrase() : message ) );
        }
        catch ( JsonProcessingException e )
        {
            throw new IllegalStateException( e );
        }
    }

    protected final <T> T body( final WebRequest request, final Class<T> type )
        throws JsonProcessingException
    {
        final String body = request.getBodyAsString();
        if ( body == null || body.isBlank() )
        {
            throw new IllegalArgumentException( "Request body is required" );
        }
        return MAPPER.readValue( body, type );
    }

    protected static String param( final WebRequest request, final String name )
    {
        return request.getParams().get( name ).stream().findFirst().orElse( null );
    }

    private static String normalize( final String apiPath )
    {
        if ( apiPath == null || apiPath.isEmpty() )
        {
            return "/";
        }
        return apiPath.length() > 1 && apiPath.endsWith( "/" ) ? apiPath.substring( 0, apiPath.length() - 1 ) : apiPath;
    }

    @FunctionalInterface
    protected interface RouteHandler
    {
        WebResponse handle( WebRequest request, Map<String, String> pathParams )
            throws JsonProcessingException;
    }

    private static final class Route
    {
        private final HttpMethod method;

        private final String verb;

        private final RouteHandler handler;

        private final Pattern pattern;

        private final List<String> names = new ArrayList<>();

        private Route( final HttpMethod method, final String pattern, final String verb, final RouteHandler handler )
        {
            this.method = method;
            this.verb = verb;
            this.handler = handler;
            this.pattern = compile( pattern );
        }

        private Pattern compile( final String pattern )
        {
            final Matcher matcher = PLACEHOLDER.matcher( pattern );
            final StringBuilder regex = new StringBuilder( "^" );
            int last = 0;
            while ( matcher.find() )
            {
                regex.append( Pattern.quote( pattern.substring( last, matcher.start() ) ) ).append( "([^/]+)" );
                names.add( matcher.group( 1 ) );
                last = matcher.end();
            }
            regex.append( Pattern.quote( pattern.substring( last ) ) ).append( "$" );
            return Pattern.compile( regex.toString() );
        }

        private Map<String, String> match( final String path )
        {
            final Matcher matcher = pattern.matcher( path );
            if ( !matcher.matches() )
            {
                return null;
            }
            final Map<String, String> params = new LinkedHashMap<>();
            for ( int i = 0; i < names.size(); i++ )
            {
                params.put( names.get( i ), matcher.group( i + 1 ) );
            }
            return params;
        }
    }
}
