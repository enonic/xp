package com.enonic.xp.portal.universalapi;

import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.web.WebRequest;

/**
 * A {@link UniversalApiHandler} whose operations take scopes of their own, such as an API where reading takes a narrower
 * scope than changing, or an endpoint that dispatches to parts that each declare theirs.
 * <p>
 * Register the handler without {@code scope} and implement both methods. XP asks {@link #getRequiredScope} before
 * every call to {@link UniversalApiHandler#handle}, checks the access token against the answer, and answers a token
 * that lacks the scope with 403, naming it. {@link UniversalApiHandler#handle} is called for a request that passed.
 * <p>
 * An operation takes one scope. Where several scopes should open it, define them so that they include its scope.
 * <p>
 * A handler that learns the operation only while it handles the request, as one that reads it from the body does,
 * answers empty here and checks there, with {@link com.enonic.xp.security.token.ScopeService#hasScope} and
 * {@link com.enonic.xp.security.token.ScopeService#insufficientScopeChallenge}.
 * <p>
 * A handler that takes the same scope for every request is registered with {@code scope}, and XP checks it.
 */
@NullMarked
public interface OperationScoped
{
    /**
     * The ids of the scopes the handler's operations take, all of them, so that clients are offered them and find
     * them in the metadata. They may change over time, as when the handler dispatches to what applications bring.
     */
    Set<String> getOperationScopes();

    /**
     * The id of the scope the operation this request asks for takes: a token needs it, itself or through a scope
     * that includes it. Empty when the operation takes no scope, or when the handler checks it while handling the
     * request. It is among {@link #getOperationScopes()}.
     *
     * @param request the request, before it is handled
     */
    Optional<String> getRequiredScope( WebRequest request );
}
