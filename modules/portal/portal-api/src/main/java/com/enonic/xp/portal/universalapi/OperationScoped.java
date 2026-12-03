package com.enonic.xp.portal.universalapi;

import java.util.Set;

import org.jspecify.annotations.NullMarked;

/**
 * A {@link UniversalApiHandler} that decides itself which scope a request requires, such as an API where reading
 * requires a narrower scope than changing, or an endpoint that dispatches to parts that each name theirs.
 * <p>
 * Register the handler without {@code scope}. XP lists the scopes the handler supports and grants them to clients;
 * the handler checks each request while it handles it, with
 * {@link com.enonic.xp.security.token.ScopeService#hasScope}, and answers a token that lacks the scope with 403 and
 * {@link com.enonic.xp.security.token.ScopeService#insufficientScopeChallenge} as {@code WWW-Authenticate}.
 * <p>
 * A request requires one scope. Where several scopes should open it, define them so that they include its scope.
 * <p>
 * A handler that requires the same scope for every request is registered with {@code scope}, and XP checks it.
 */
@NullMarked
public interface OperationScoped
{
    /**
     * The ids of the scopes the handler supports: every scope a request to it may require. XP lists them in the
     * metadata as {@code scopes_supported} and grants them to clients. They may change over time, as when the
     * handler dispatches to what applications bring; XP asks each time.
     */
    Set<String> getSupportedScopes();
}
