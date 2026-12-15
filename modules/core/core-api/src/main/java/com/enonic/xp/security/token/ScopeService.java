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
 * Provides access to the scopes that are defined in this XP instance: the {@link XpScopes built-in scopes} and the
 * scopes that installed applications define in their scopes descriptor ({@code apis/scopes.yml}).
 * <p>
 * Scope identifiers of applications are not prefixed with the application key. Two applications can therefore define
 * scopes with the same identifier. The identifiers of the built-in scopes are {@link XpScopes#isReserved reserved}.
 */
@PublicApi
@NullMarked
public interface ScopeService
{
    /**
     * Returns all defined scopes. The built-in scopes are listed first, followed by the scopes of each application.
     * The result can contain several scopes with the same identifier if they are defined by different applications.
     *
     * @return all defined scopes
     */
    Scopes getScopes();

    /**
     * Checks whether the current request is allowed to use a scope. This is the case if the access token of the
     * request was granted the scope or a scope that includes it. {@link XpScopes#GLOBAL} includes every scope.
     * <p>
     * A request without an access token, for example a request of a session login, is not restricted by scopes.
     * <p>
     * The scope is resolved as a built-in scope, or as the scope of the only application that defines the identifier.
     * If several applications define the identifier, the scope cannot be resolved and the method returns
     * {@code false}. Use {@link #hasScope(ApplicationKey, String)} to specify the application.
     *
     * @param scope the scope identifier
     * @return {@code true} if the request has no access token or its access token includes the scope, {@code false}
     * otherwise
     */
    default boolean hasScope( final String scope )
    {
        return tokenHas( null, scope );
    }

    /**
     * Checks whether the current request is allowed to use a scope, resolved on behalf of an application. Behaves as
     * {@link #hasScope(String)}, with one difference: if the specified application defines a scope with the given
     * identifier, that scope is used.
     * <p>
     * A scope includes only scopes that are defined by the same application. A scope identifier that the access token
     * was granted as the scope of one application ({@link AccessTokenInfo#getScopeApplications()}) is not counted as
     * the scope of another application. An access token that was issued under a grant counts a scope identifier
     * without such an application only if XP defines the identifier.
     *
     * @param application the application that performs the check, normally the application of the requested API
     * @param scope       the scope identifier
     * @return {@code true} if the request has no access token or its access token includes the scope, {@code false}
     * otherwise
     */
    default boolean hasScope( final ApplicationKey application, final String scope )
    {
        return tokenHas( application, scope );
    }

    private boolean tokenHas( final @Nullable ApplicationKey asker, final String scope )
    {
        final AccessTokenInfo accessToken = ContextAccessor.current().getAuthInfo().getAccessToken();
        if ( accessToken == null || accessToken.getScope().contains( XpScopes.GLOBAL ) )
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
        final Scopes ofOwner = all.stream()
            .filter( defined -> ApplicationKey.SYSTEM.equals( owner( defined ) ) || owner.equals( owner( defined ) ) )
            .collect( Scopes.collector() );
        final Set<String> granted = accessToken.getScope().stream().filter( id -> {
            final ApplicationKey grantedFor = accessToken.getScopeApplications().get( id );
            if ( grantedFor != null )
            {
                return grantedFor.equals( owner );
            }
            return accessToken.getGrantId() == null || XpScopes.isReserved( id ) || XpScopes.all().get( id ).isPresent();
        } ).collect( Collectors.toSet() );
        return ofOwner.expand( granted ).contains( scope );
    }

    private static ApplicationKey owner( final Scope scope )
    {
        return Objects.requireNonNullElse( scope.getApplication(), ApplicationKey.SYSTEM );
    }

    /**
     * Returns the {@code WWW-Authenticate} header value for a request whose access token does not include a required
     * scope: a Bearer challenge with the error {@code insufficient_scope} and the required scope (RFC 6750, section
     * 3.1). An API that determines the required scope while handling a request sends this value with status 403.
     *
     * @param scope the identifier of the required scope
     * @return the header value
     * @throws IllegalArgumentException if the identifier is not a valid scope name
     */
    default String insufficientScopeChallenge( final String scope )
    {
        ScopeNames.checkScope( scope );
        return "Bearer error=\"insufficient_scope\", scope=\"" + scope + "\"";
    }
}
