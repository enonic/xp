package com.enonic.xp.impl.server.rest.api;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.repository.Repositories;
import com.enonic.xp.repository.RepositoryService;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AccessTokenInfo;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.security.token.XpScopes;
import com.enonic.xp.snapshot.SnapshotService;
import com.enonic.xp.task.TaskService;
import com.enonic.xp.web.HttpMethod;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;

import static com.enonic.xp.impl.server.rest.api.ManagementApiTestSupport.request;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Which scope a request to a management API requires. The APIs check it themselves, once the route is known.
 */
class ManagementApiScopeTest
{
    private RepositoryApiHandler repositories;

    private SnapshotApiHandler snapshots;

    @BeforeEach
    void setUp()
    {
        final RepositoryService repositoryService = mock( RepositoryService.class );
        when( repositoryService.list() ).thenReturn( Repositories.empty() );
        repositories = new RepositoryApiHandler( repositoryService, XpScopes::all );
        snapshots = new SnapshotApiHandler( mock( SnapshotService.class ), mock( TaskService.class ), XpScopes::all );
    }

    private static WebResponse withToken( final ManagementApiHandler handler, final WebRequest request, final String... tokenScope )
    {
        final AuthenticationInfo authInfo = AuthenticationInfo.create()
            .user( User.create().key( PrincipalKey.from( "user:system:alice" ) ).login( "alice" ).build() )
            .accessToken( AccessTokenInfo.create().issuer( "xp" ).scope( List.of( tokenScope ) ).build() )
            .build();
        return ContextBuilder.copyOf( ContextAccessor.current() ).authInfo( authInfo ).build().callWith( () -> handler.handle( request ) );
    }

    private static void assertRequires( final String scope, final WebResponse response )
    {
        assertEquals( HttpStatus.FORBIDDEN, response.getStatus() );
        assertEquals( "Bearer error=\"insufficient_scope\", scope=\"" + scope + "\"", response.getHeaders().get( "WWW-Authenticate" ) );
    }

    @Test
    void reading_requires_the_read_scope_of_the_area()
    {
        assertRequires( "read:repo", withToken( repositories, request( HttpMethod.GET, "/server:repo" ), "read:content" ) );
        assertRequires( "read:repo", withToken( snapshots, request( HttpMethod.GET, "/server:snapshot" ) ) );
    }

    @Test
    void changing_requires_the_scope_of_the_area()
    {
        assertRequires( "repo", withToken( snapshots, request( HttpMethod.POST, "/server:snapshot" ), "read:repo" ) );
        assertRequires( "repo", withToken( snapshots, request( HttpMethod.POST, "/server:snapshot/a/restore" ), "read:full" ) );
        assertRequires( "repo", withToken( snapshots, request( HttpMethod.DELETE, "/server:snapshot/a" ), "content" ) );
    }

    @Test
    void a_token_with_the_scope_or_one_that_includes_it_passes()
    {
        assertEquals( HttpStatus.OK, withToken( repositories, request( HttpMethod.GET, "/server:repo" ), "read:repo" ).getStatus() );
        assertEquals( HttpStatus.OK, withToken( repositories, request( HttpMethod.GET, "/server:repo" ), "repo" ).getStatus() );
        assertEquals( HttpStatus.OK, withToken( repositories, request( HttpMethod.GET, "/server:repo" ), "read:full" ).getStatus() );
    }

    @Test
    void a_request_without_a_token_is_not_limited_by_scopes()
    {
        assertEquals( HttpStatus.OK, repositories.handle( request( HttpMethod.GET, "/server:repo" ) ).getStatus() );
    }

    @Test
    void a_request_no_route_is_for_requires_no_scope()
    {
        final WebResponse notAllowed = withToken( repositories, request( HttpMethod.POST, "/server:repo" ) );
        assertEquals( HttpStatus.METHOD_NOT_ALLOWED, notAllowed.getStatus() );
        assertNull( notAllowed.getHeaders().get( "WWW-Authenticate" ) );

        assertEquals( HttpStatus.NOT_FOUND, withToken( repositories, request( HttpMethod.GET, "/server:repo/a/b/c" ) ).getStatus() );
    }

    @Test
    void an_api_supports_the_scopes_of_the_routes_it_has()
    {
        assertEquals( Set.of( "read:repo", "repo" ), snapshots.getSupportedScopes() );
        assertEquals( Set.of( "read:repo" ), repositories.getSupportedScopes(), "an API that only reads" );
        assertEquals( Set.of( "system" ), new AuditLogApiHandler( mock( TaskService.class ), XpScopes::all ).getSupportedScopes(),
                      "an API that only changes" );
    }

    @Test
    void an_api_in_no_area_requires_no_scope()
    {
        final WhoAmIApiHandler whoAmI = new WhoAmIApiHandler( XpScopes::all );

        assertEquals( Set.of(), whoAmI.getSupportedScopes() );
        assertEquals( HttpStatus.OK, withToken( whoAmI, request( HttpMethod.GET, "/server:whoami" ) ).getStatus() );
    }
}
