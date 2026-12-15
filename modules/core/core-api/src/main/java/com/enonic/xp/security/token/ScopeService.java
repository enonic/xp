package com.enonic.xp.security.token;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.annotation.PublicApi;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.security.auth.AccessTokenInfo;

/**
 * The scopes defined here: {@link XpScopes XP's own} and those the installed applications define in their scopes
 * descriptors, {@code apis/scopes.yml}. An application names its scopes as it likes, so two applications may define
 * a scope of the same id; XP's ids are {@link XpScopes#isReserved reserved}.
 */
@PublicApi
@NullMarked
public interface ScopeService
{
    /**
     * Every defined scope, XP's first, then each application's. An id may come more than once, from different
     * applications.
     */
    Scopes getScopes();

    /**
     * Whether the current request may use a scope: its access token was granted the scope, or a scope that includes
     * it. A request that carries no access token, such as one of a signed-in session, is not limited by scopes, so the
     * answer is true.
     * <p>
     * The scope is XP's, or else the one application's that defines it. An id several applications define is held by
     * no token here: ask with {@link #hasScope(ApplicationKey, String)} to say whose is meant.
     *
     * @param scope the scope's id
     */
    default boolean hasScope( final String scope )
    {
        return tokenHas( null, scope );
    }

    /**
     * Whether the current request may use a scope as an application means it: {@link #hasScope(String)}, with the
     * scope read as the application's own where it defines one of that id. What a scope includes is what its own
     * application says, so a scope of one application never includes a scope of another.
     *
     * @param application the application that asks: the one of the API the request is for
     * @param scope       the scope's id
     */
    default boolean hasScope( final ApplicationKey application, final String scope )
    {
        return tokenHas( application, scope );
    }

    private boolean tokenHas( final @Nullable ApplicationKey asker, final String scope )
    {
        final AccessTokenInfo accessToken = ContextAccessor.current().getAuthInfo().getAccessToken();
        if ( accessToken == null )
        {
            return true;
        }
        final Scopes all = getScopes();
        final Set<ApplicationKey> definers =
            all.stream().filter( defined -> defined.getId().equals( scope ) ).map( ScopeService::owner ).collect( Collectors.toSet() );
        final ApplicationKey owner;
        if ( XpScopes.isReserved( scope ) || definers.isEmpty() || definers.contains( ApplicationKey.SYSTEM ) )
        {
            owner = ApplicationKey.SYSTEM;
        }
        else if ( asker != null && definers.contains( asker ) )
        {
            owner = asker;
        }
        else if ( definers.size() == 1 )
        {
            owner = definers.iterator().next();
        }
        else
        {
            return false;
        }
        return all.stream()
            .filter( defined -> ApplicationKey.SYSTEM.equals( owner( defined ) ) || owner.equals( owner( defined ) ) )
            .collect( Scopes.collector() )
            .expand( accessToken.getScope() )
            .contains( scope );
    }

    private static ApplicationKey owner( final Scope scope )
    {
        return Objects.requireNonNullElse( scope.getApplication(), ApplicationKey.SYSTEM );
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
