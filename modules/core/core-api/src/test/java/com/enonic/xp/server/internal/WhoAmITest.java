package com.enonic.xp.server.internal;

import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AccessTokenInfo;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.server.ServerInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@NullMarked
class WhoAmITest
{
    private static final ServerInfo SERVER = server();

    @Test
    void the_user_roles_actor_access_token_and_server()
    {
        final AuthenticationInfo authInfo = AuthenticationInfo.create()
            .user( User.create().key( PrincipalKey.from( "user:system:alice" ) ).login( "alice" ).displayName( "Alice" )
                       .email( "alice@example.com" ).build() )
            .principals( RoleKeys.EVERYONE, RoleKeys.ADMIN, PrincipalKey.from( "group:system:staff" ) )
            .actor( PrincipalKey.from( "user:system:ci" ) )
            .accessToken( AccessTokenInfo.create().issuer( "xp" ).clientId( "cli" ).scope( List.of( "write", "read" ) )
                              .audience( List.of( "https://b.example.com", "https://a.example.com" ) ).build() )
            .build();

        final Map<String, Object> whoAmI = WhoAmI.describe( authInfo, SERVER );

        assertThat( whoAmI ).containsExactly(
            Map.entry( "user", Map.of( "key", "user:system:alice", "login", "alice", "displayName", "Alice", "email", "alice@example.com",
                                       "idProvider", "system" ) ),
            Map.entry( "roles", List.of( "role:system.admin", "role:system.everyone" ) ),
            Map.entry( "actor", "user:system:ci" ),
            Map.entry( "accessToken", Map.of( "issuer", "xp", "clientId", "cli", "scope", List.of( "read", "write" ), "audience",
                                              List.of( "https://a.example.com", "https://b.example.com" ) ) ),
            Map.entry( "server", Map.of( "version", SERVER.getVersion(), "name", "staging" ) ) );
    }

    @Test
    void leaves_out_what_the_request_does_not_have()
    {
        final AuthenticationInfo authInfo =
            AuthenticationInfo.create().user( User.create().key( PrincipalKey.from( "user:myidp:bob" ) ).login( "bob" ).build() ).build();

        final Map<String, Object> whoAmI = WhoAmI.describe( authInfo, SERVER );

        assertThat( whoAmI ).containsOnlyKeys( "user", "roles", "server" );
        assertThat( whoAmI.get( "user" ) ).isEqualTo(
            Map.of( "key", "user:myidp:bob", "login", "bob", "displayName", "bob", "idProvider", "myidp" ) );
        assertThat( whoAmI.get( "roles" ) ).isEqualTo( List.of() );
    }

    @Test
    void nobody_is_not_described()
    {
        assertThatThrownBy( () -> WhoAmI.describe( AuthenticationInfo.unAuthenticated(), SERVER ) )
            .isInstanceOf( IllegalArgumentException.class );
    }

    private static ServerInfo server()
    {
        final Properties properties = new Properties();
        properties.setProperty( "xp.name", "staging" );
        return new ServerInfo( properties );
    }
}
