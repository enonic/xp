package com.enonic.xp.impl.server.rest.api;

import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.repository.RepositoryService;
import com.enonic.xp.snapshot.SnapshotService;
import com.enonic.xp.task.TaskService;
import com.enonic.xp.web.HttpMethod;
import com.enonic.xp.web.HttpStatus;

import static com.enonic.xp.impl.server.rest.api.ManagementApiTestSupport.request;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

/**
 * Which scopes the management APIs say their requests take. XP checks them before a handler is called; see
 * {@code SlashApiHandlerTest}.
 */
class ManagementApiScopeTest
{
    private RepositoryApiHandler repositories;

    private SnapshotApiHandler snapshots;

    @BeforeEach
    void setUp()
    {
        repositories = new RepositoryApiHandler( mock( RepositoryService.class ) );
        snapshots = new SnapshotApiHandler( mock( SnapshotService.class ), mock( TaskService.class ) );
    }

    @Test
    void reading_takes_the_read_scope_of_the_area()
    {
        assertEquals( Optional.of( "read:repo" ), repositories.getRequiredScope( request( HttpMethod.GET, "/server:repo" ) ) );
        assertEquals( Optional.of( "read:repo" ), repositories.getRequiredScope( request( HttpMethod.GET, "/server:repo/a" ) ) );
        assertEquals( Optional.of( "read:repo" ), snapshots.getRequiredScope( request( HttpMethod.GET, "/server:snapshot" ) ) );
    }

    @Test
    void changing_takes_the_scope_of_the_area()
    {
        assertEquals( Optional.of( "repo" ), snapshots.getRequiredScope( request( HttpMethod.POST, "/server:snapshot" ) ) );
        assertEquals( Optional.of( "repo" ), snapshots.getRequiredScope( request( HttpMethod.POST, "/server:snapshot/a/restore" ) ) );
        assertEquals( Optional.of( "repo" ), snapshots.getRequiredScope( request( HttpMethod.DELETE, "/server:snapshot/a" ) ) );
    }

    @Test
    void a_request_no_route_is_for_takes_no_scope_and_is_answered_as_before()
    {
        assertEquals( Optional.empty(), repositories.getRequiredScope( request( HttpMethod.POST, "/server:repo" ) ), "the API only reads" );
        assertEquals( HttpStatus.METHOD_NOT_ALLOWED, repositories.handle( request( HttpMethod.POST, "/server:repo" ) ).getStatus() );

        assertEquals( Optional.empty(), repositories.getRequiredScope( request( HttpMethod.GET, "/server:repo/a/b/c" ) ), "an unknown path" );
        assertEquals( HttpStatus.NOT_FOUND, repositories.handle( request( HttpMethod.GET, "/server:repo/a/b/c" ) ).getStatus() );

        assertEquals( Optional.empty(), snapshots.getRequiredScope( request( HttpMethod.PUT, "/server:snapshot/a" ) ) );
    }

    @Test
    void an_api_tells_the_scopes_of_the_routes_it_has()
    {
        assertEquals( Set.of( "read:repo", "repo" ), snapshots.getOperationScopes() );
        assertEquals( Set.of( "read:repo" ), repositories.getOperationScopes(), "an API that only reads" );
        assertEquals( Set.of( "system" ), new AuditLogApiHandler( mock( TaskService.class ) ).getOperationScopes(),
                      "an API that only changes" );
    }

    @Test
    void an_api_in_no_area_takes_no_scope()
    {
        final WhoAmIApiHandler whoAmI = new WhoAmIApiHandler();

        assertEquals( Set.of(), whoAmI.getOperationScopes() );
        assertEquals( Optional.empty(), whoAmI.getRequiredScope( request( HttpMethod.GET, "/server:whoami" ) ) );
    }
}
