package com.enonic.xp.web.vhost;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.IdProviderKeys;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.web.HttpStatus;

/**
 * A virtual host mapping, as configured in {@code com.enonic.xp.web.vhost.cfg}.
 */
@NullMarked
public interface VirtualHost
{
    /**
     * Returns the mapping's name: the {@code <name>} of its {@code mapping.<name>.*} configuration keys.
     */
    String getName();

    /**
     * Returns the host requests must match: a host name, or a regular expression when prefixed with {@code ~}.
     */
    String getHost();

    /**
     * Returns the path prefix requests must match, in the client-facing URL space.
     */
    String getSource();

    /**
     * Returns the path prefix the source is rewritten to, in the internal URL space.
     */
    String getTarget();

    /**
     * Returns the vhost's default id provider: the one marked {@code default} in the mapping
     * ({@code mapping.<name>.idProvider.<idp> = default}), or null when none is. An id provider
     * that is only {@code enabled} never becomes the default, so a mapping can enable id providers
     * and have no default.
     * <p>
     * The default id provider serves what a request does not name an id provider for: the
     * identity URLs built without an id provider, the login page shown on a 401, and the id
     * provider of the request in an application. Without a default, only what names an id provider
     * works, such as {@code /_/idprovider/<idp>/...}, and flows that need none, such as
     * {@code autologin} and the OAuth endpoints. A 401 is then answered without a login page.
     */
    @Nullable
    IdProviderKey getDefaultIdProviderKey();

    /**
     * Returns the id providers enabled on this vhost.
     *
     * @deprecated Use the keys of {@link #getIdProviders()}.
     */
    @Deprecated
    IdProviderKeys getIdProviderKeys();

    /**
     * Returns the id providers enabled on this vhost with their per-vhost configuration
     * ({@link VirtualHostIdProvider}), the default id provider first.
     */
    Map<IdProviderKey, VirtualHostIdProvider> getIdProviders();

    /**
     * Returns the connector this vhost applies to: web ({@code xp}, the default), management
     * ({@code api}) or statistics ({@code status}).
     */
    String getConnector();

    /**
     * Returns the principals allowed to pass through this vhost (the mapping's {@code allow} list).
     * An empty set means no restriction.
     */
    PrincipalKeys getAllowedPrincipals();

    /**
     * Returns which requests the mapping serves by how they arrived (the mapping's
     * {@code forwarded} setting). {@code false} serves only requests that came without forwarded
     * headers: requests sent straight to XP, such as a local metrics scraper. {@code true} serves
     * only requests that a reverse proxy forwarded. Empty serves both.
     */
    default Optional<Boolean> getForwarded()
    {
        return Optional.empty();
    }

    /**
     * Returns the mapping's order: mappings with lower values are matched first.
     */
    int getOrder();

    /**
     * The audiences this vhost is configured to serve (the mapping's {@code audience} list); empty
     * if none is declared. A token of another issuer is accepted by one of these names only. See
     * {@link #acceptsAudience(Set, String)}.
     */
    Set<String> getAudience();

    /**
     * The mapping's own identifier as a resource (RFC 8707): the URL its source path is served at
     * for the given scheme and port, {@code https://host/source}, without a trailing slash. The
     * port is left out when it is the scheme's default or unknown. For a mapping matching hosts by
     * pattern it is the identifier for the given host name.
     *
     * @param scheme the request scheme, {@code http} or {@code https}
     * @param host   the host name the request was for
     * @param port   the request port, or a value no greater than zero when unknown
     */
    String identifier( String scheme, String host, int port );

    /**
     * Whether the mapping matches a host name: the mapping's host, one of its space-separated
     * hosts, or its regular expression when prefixed with {@code ~}.
     */
    boolean matchesHost( String serverName );

    /**
     * Whether a token with the given audiences is accepted here. An audience is what a client named with the
     * {@code resource} parameter (RFC 8707) when it asked for the token. The token must name one of the declared
     * audiences, or a resource under this mapping that the request is at or below: the mapping's own
     * {@link #identifier identifier}, which covers every path the mapping serves, or that identifier with more of the
     * request's path, which covers that path and the paths below it.
     *
     * @param audience   the audiences of the token
     * @param requestUrl the external URL the request came to, without query, or null when unknown
     * @return {@code true} if the token is accepted
     */
    boolean acceptsAudience( Set<String> audience, @Nullable String requestUrl );

    /**
     * Returns the mapping's context attributes ({@code mapping.<name>.context.*}), copied into the
     * request's execution context.
     */
    Map<String, String> getContext();

    /**
     * Returns the APIs this vhost exposes ({@code mapping.<name>.context.api.filter}), or empty when the mapping does
     * not restrict them. When present, an API the filter rejects is treated as not existing on this vhost, even when
     * it is mounted: requests for it get the same response as requests for an unknown API.
     */
    Optional<VirtualHostApiFilter> getApiFilter();

    /**
     * The status an anonymous visitor gets for content they may not read (the mapping's
     * {@code deniedStatus.anonymous} setting): {@code 401 Unauthorized} by default, which asks the
     * vhost's id provider to log them in. {@code 403 Forbidden} refuses without a login prompt;
     * on such a vhost no {@code 403} sent to an anonymous visitor brings up the login page.
     * {@code 402 Payment Required} leaves the response to the site's error handler.
     * {@code 404 Not Found} handles the request as if the content did not exist: unreadable content
     * and an unreadable site count as absent, so controller mappings and error handlers answer as they
     * do for a missing path.
     */
    HttpStatus getAnonymousDeniedStatus();

    /**
     * The status a signed-in visitor gets for content they may not read (the mapping's
     * {@code deniedStatus.authenticated} setting): {@code 403 Forbidden} by default.
     * {@code 401 Unauthorized} asks the vhost's id provider to log them in again, for instance as
     * another user, {@code 402 Payment Required} leaves the response to the site's error handler,
     * and {@code 404 Not Found} handles the request as if the content did not exist, as described for
     * {@link #getAnonymousDeniedStatus()}.
     */
    HttpStatus getAuthenticatedDeniedStatus();
}
