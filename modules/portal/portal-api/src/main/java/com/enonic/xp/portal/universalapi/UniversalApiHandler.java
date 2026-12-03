package com.enonic.xp.portal.universalapi;

import java.util.Set;

import com.enonic.xp.web.sse.SseEvent;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.websocket.WebSocketEvent;

public interface UniversalApiHandler
{
    WebResponse handle( WebRequest request );

    default void onSocketEvent( WebSocketEvent event )
    {
    }

    default void onSseEvent( SseEvent event )
    {
    }

    /**
     * The ids of the scopes the handler supports: every scope a request to it may require. A handler that decides
     * itself which scope a request requires, such as one where reading requires a narrower scope than changing, or
     * one that dispatches to parts that each name theirs, is registered without {@code scope} and answers here.
     * XP lists the scopes in the metadata as {@code scopes_supported} and grants them to clients; the handler
     * checks each request while it handles it, with {@link com.enonic.xp.security.token.ScopeService#hasScope},
     * and answers a token that lacks the scope with 403 and
     * {@link com.enonic.xp.security.token.ScopeService#insufficientScopeChallenge} as {@code WWW-Authenticate}.
     * <p>
     * A request requires one scope. Where several scopes should open it, define them so that they include its scope.
     * <p>
     * The scopes may change over time, as when the handler dispatches to what applications bring; XP asks each time.
     * A handler registered with {@code scope} requires that scope of every request: XP checks it and does not ask.
     *
     * @return the supported scopes, empty by default
     */
    default Set<String> getSupportedScopes()
    {
        return Set.of();
    }
}
