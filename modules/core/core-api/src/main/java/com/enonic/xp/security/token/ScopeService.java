package com.enonic.xp.security.token;

import java.util.Collection;
import java.util.Set;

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
        return hasAnyScope( Set.of( scope ) );
    }

    /**
     * Whether the current request may use one of several scopes: its access token was granted one of them, or a scope
     * that includes one. A request that carries no access token passes. Use this to check an operation that takes any
     * of a list of scopes: the defined scopes are looked up once for the whole list.
     *
     * @param scopes the ids of the scopes, one of which is enough
     */
    default boolean hasAnyScope( final Collection<String> scopes )
    {
        final AccessTokenInfo accessToken = ContextAccessor.current().getAuthInfo().getAccessToken();
        if ( accessToken == null )
        {
            return true;
        }
        final Set<String> granted = getScopes().expand( accessToken.getScope() );
        return scopes.stream().anyMatch( granted::contains );
    }
}
