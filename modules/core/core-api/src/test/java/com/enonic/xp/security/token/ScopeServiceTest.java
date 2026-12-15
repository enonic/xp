package com.enonic.xp.security.token;

import java.util.List;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AccessTokenInfo;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static org.assertj.core.api.Assertions.assertThat;

class ScopeServiceTest
{
    private static final ApplicationKey ORDERS = ApplicationKey.from( "com.example.orders" );

    private static final ApplicationKey BOOKINGS = ApplicationKey.from( "com.example.bookings" );

    private final ScopeService service = () -> Scopes.from(
        List.of( XpScopes.all().get( "cms" ).orElseThrow(), XpScopes.all().get( "cms.read" ).orElseThrow(),
                 scope( ORDERS, "orders", "read" ), scope( ORDERS, "read" ), scope( BOOKINGS, "read", "bookings.write" ),
                 scope( BOOKINGS, "bookings.write" ) ) );

    private static Scope scope( final ApplicationKey application, final String id, final String... includes )
    {
        return Scope.create().id( id ).application( application ).includes( List.of( includes ) ).build();
    }

    private static <T> T withToken( final Callable<T> call, final String... scope )
    {
        final AuthenticationInfo authInfo = AuthenticationInfo.create()
            .user( User.create().key( PrincipalKey.from( "user:system:alice" ) ).login( "alice" ).build() )
            .accessToken( AccessTokenInfo.create().issuer( "xp" ).scope( List.of( scope ) ).build() )
            .build();
        return ContextBuilder.copyOf( ContextAccessor.current() ).authInfo( authInfo ).build().callWith( call );
    }

    @Test
    void a_scope_includes_only_scopes_of_its_own_application()
    {
        assertThat( withToken( () -> service.hasScope( ORDERS, "read" ), "orders" ) ).isTrue();
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "read" ), "orders" ) ).isFalse();
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "bookings.write" ), "orders" ) ).isFalse();
        assertThat( withToken( () -> service.hasScope( "bookings.write" ), "orders" ) ).isFalse();
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "bookings.write" ), "read" ) ).isTrue();
    }

    @Test
    void an_id_is_the_asking_applications_or_the_one_applications_that_defines_it()
    {
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "orders" ), "orders" ) ).isTrue();
        assertThat( withToken( () -> service.hasScope( "orders" ), "orders" ) ).isTrue();
        assertThat( withToken( () -> service.hasScope( "read" ), "read" ) ).as( "two define it" ).isFalse();
        assertThat( withToken( () -> service.hasScope( ApplicationKey.from( "com.example.other" ), "read" ), "read" ) ).isFalse();
        assertThat( withToken( () -> service.hasScope( ORDERS, "nobodys" ), "nobodys" ) ).isTrue();
    }

    @Test
    void xps_scopes_are_read_the_same_whoever_asks()
    {
        assertThat( withToken( () -> service.hasScope( ORDERS, "cms.read" ), "cms" ) ).isTrue();
        assertThat( withToken( () -> service.hasScope( "cms.read" ), "orders", "read" ) ).isFalse();
    }

    @Test
    void the_global_scope_includes_every_scope()
    {
        assertThat( withToken( () -> service.hasScope( BOOKINGS, "read" ), "global" ) ).isTrue();
        assertThat( withToken( () -> service.hasScope( ORDERS, "read" ), "global" ) ).isTrue();
        assertThat( withToken( () -> service.hasScope( "read" ), "global" ) ).as( "though two define it" ).isTrue();
        assertThat( withToken( () -> service.hasScope( "cms" ), "global" ) ).isTrue();
        assertThat( withToken( () -> service.hasScope( ORDERS, "nobodys" ), "global" ) ).isTrue();
    }

    @Test
    void a_request_without_a_token_is_not_limited_by_scopes()
    {
        assertThat( service.hasScope( "read" ) ).isTrue();
        assertThat( service.hasScope( BOOKINGS, "read" ) ).isTrue();
    }
}
