package com.enonic.xp.portal.universalapi;

import java.util.Set;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.web.WebRequest;

/**
 * A {@link UniversalApiHandler} whose operations take scopes of their own, such as an API where reading takes a narrower
 * scope than changing, or an endpoint that dispatches to parts that each declare theirs.
 * <p>
 * Register the handler without {@code scopes} and implement both methods. XP asks {@link #getRequiredScopes} before
 * every call to {@link UniversalApiHandler#handle}, checks the access token against the answer, and answers a token
 * that lacks those scopes with 403, naming them. {@link UniversalApiHandler#handle} is called for a request that
 * passed.
 * <p>
 * A handler that takes the same scopes for every request is registered with {@code scopes}, and XP checks those.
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
     * The ids of the scopes the operation this request asks for takes: a token needs one of them, itself or through
     * a scope that includes it. Empty when the operation takes no scope. Each is among {@link #getOperationScopes()}.
     *
     * @param request the request, before it is handled
     */
    Set<String> getRequiredScopes( WebRequest request );
}
