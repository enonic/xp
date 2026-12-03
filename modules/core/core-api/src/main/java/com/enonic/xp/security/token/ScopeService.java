package com.enonic.xp.security.token;


import org.jspecify.annotations.NullMarked;

import com.enonic.xp.annotation.PublicApi;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.security.auth.AccessTokenInfo;

/**
 * The scopes defined here: {@link XpScopes XP's own} and those the installed applications define
 * in their application descriptors.
 */
@PublicApi
@NullMarked
public interface ScopeService
{
    /**
     * Every defined scope, XP's first.
     */
    Scopes getScopes();

    /**
     * Whether the current request may use a scope: its access token was granted the scope, or a scope that includes
     * it. A request that carries no access token, such as one of a signed-in session, is not limited by scopes, so the
     * answer is true.
     *
     * @param scope the scope's id: a name of XP's, such as {@code read:content}, or {@code <application>:<name>}
     */
    default boolean hasScope( final String scope )
    {
        final AccessTokenInfo accessToken = ContextAccessor.current().getAuthInfo().getAccessToken();
        return accessToken == null || getScopes().expand( accessToken.getScope() ).contains( scope );
    }

    /**
     * The {@code WWW-Authenticate} value that answers a request whose access token lacks a scope: a Bearer challenge
     * with the error {@code insufficient_scope} that names the scope (RFC 6750, section 3.1). Send it with status 403
     * from an API that finds out which scope an operation takes while it handles the request.
     *
     * @param scope the id of the scope the operation takes
     */
    default String insufficientScopeChallenge( final String scope )
    {
        ScopeNames.checkScope( scope );
        return "Bearer error=\"insufficient_scope\", scope=\"" + scope + "\"";
    }
}
