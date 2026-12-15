package com.enonic.xp.server.internal;

import java.util.LinkedHashMap;
import java.util.Map;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AccessTokenInfo;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.server.ServerInfo;

/**
 * Who a request is authenticated as and which XP answers, as XP's {@code server:whoami} management API and the
 * {@code server_whoami} MCP tool return it. For XP's own use; not for applications.
 */
@NullMarked
public final class WhoAmI
{
    private WhoAmI()
    {
    }

    /**
     * Describes the signed-in user of a request as a JSON-ready map: {@code user} (key, login, display name, email when
     * set, ID provider), the {@code roles} the request holds, sorted, the {@code actor} acting on the user's behalf and the
     * {@code accessToken} the request came with, when there are any, and {@code server} with its version and name.
     *
     * @param authInfo the request's authentication
     * @param server   the server to describe
     * @return the description, with its keys in a stable order
     * @throws IllegalArgumentException when no user is signed in
     */
    public static Map<String, Object> describe( final AuthenticationInfo authInfo, final ServerInfo server )
    {
        final User user = authInfo.getUser();
        if ( !authInfo.isAuthenticated() || user == null )
        {
            throw new IllegalArgumentException( "Not authenticated" );
        }

        final Map<String, Object> json = new LinkedHashMap<>();
        json.put( "user", map( user ) );
        json.put( "roles",
                  authInfo.getPrincipals().stream().filter( PrincipalKey::isRole ).map( PrincipalKey::toString ).sorted().toList() );
        final PrincipalKey actor = authInfo.getActor();
        if ( actor != null )
        {
            json.put( "actor", actor.toString() );
        }
        final AccessTokenInfo accessToken = authInfo.getAccessToken();
        if ( accessToken != null )
        {
            json.put( "accessToken", map( accessToken ) );
        }
        final Map<String, Object> serverJson = new LinkedHashMap<>();
        serverJson.put( "version", server.getVersion() );
        serverJson.put( "name", server.getName() );
        json.put( "server", serverJson );
        return json;
    }

    private static Map<String, Object> map( final User user )
    {
        final Map<String, Object> json = new LinkedHashMap<>();
        json.put( "key", user.getKey().toString() );
        json.put( "login", user.getLogin() );
        json.put( "displayName", user.getDisplayName() );
        if ( user.getEmail() != null )
        {
            json.put( "email", user.getEmail() );
        }
        json.put( "idProvider", user.getKey().getIdProviderKey().toString() );
        return json;
    }

    private static Map<String, Object> map( final AccessTokenInfo accessToken )
    {
        final Map<String, Object> json = new LinkedHashMap<>();
        json.put( "issuer", accessToken.getIssuer() );
        if ( accessToken.getClientId() != null )
        {
            json.put( "clientId", accessToken.getClientId() );
        }
        json.put( "scope", accessToken.getScope().stream().sorted().toList() );
        json.put( "audience", accessToken.getAudience().stream().sorted().toList() );
        return json;
    }
}
