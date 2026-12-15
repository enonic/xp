package com.enonic.xp.portal.impl.idprovider;

import java.util.List;
import java.util.Locale;

import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.portal.impl.api.ScopeRegistry;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostHelper;

/**
 * A bearer challenge (RFC 6750) as XP sends it. The challenge names the scopes that the requested API supports and
 * the protected resource metadata of the request (RFC 9728), which tells the client where to get a token.
 */
@NullMarked
final class BearerChallenge
{
    static final String HEADER = "WWW-Authenticate";

    private static final String RESOURCE_METADATA = "resource_metadata";

    private static final String SCOPE = "scope";

    private BearerChallenge()
    {
    }

    /**
     * Whether the header value is a bearer challenge.
     */
    static boolean isBearer( final String value )
    {
        return value != null && value.regionMatches( true, 0, "Bearer", 0, 6 ) && ( value.length() == 6 || value.charAt( 6 ) == ' ' );
    }

    /**
     * Completes a bearer challenge for a request. Adds the scopes that the requested API supports, unless the
     * challenge names a scope already, and the resource metadata URL of the request.
     *
     * @param challenge     the challenge
     * @param request       the request
     * @param scopeRegistry the registry that resolves the scopes, or {@code null} to add no scope
     * @return the completed challenge
     */
    static String complete( final String challenge, final HttpServletRequest request, final @Nullable ScopeRegistry scopeRegistry )
    {
        final VirtualHost mapping = VirtualHostHelper.getVirtualHost( request );
        final String path = request.getPathInfo();
        if ( scopeRegistry == null || mapping == null || path == null || challenge.toLowerCase( Locale.ROOT ).contains( SCOPE + "=" ) )
        {
            return withResourceMetadata( challenge, request );
        }
        final List<String> scopes = scopeRegistry.getChallengeScopes( mapping, path );
        final String scoped = scopes.isEmpty()
            ? challenge
            : challenge + ( challenge.trim().length() > 6 ? ", " : " " ) + SCOPE + "=\"" + String.join( " ", scopes ) + "\"";
        return withResourceMetadata( scoped, request );
    }

    /**
     * Returns the challenge with the resource metadata URL of the request added, unless it names one already or the
     * host and path of the request are unknown.
     */
    static String withResourceMetadata( final String challenge, final HttpServletRequest request )
    {
        if ( challenge.toLowerCase( Locale.ROOT ).contains( RESOURCE_METADATA + "=" ) )
        {
            return challenge;
        }
        final String path = VirtualHostHelper.getRequestedPath( request );
        if ( VirtualHostHelper.getVirtualHost( request ) == null || path == null )
        {
            return challenge;
        }
        final String origin = OAuthMetadata.origin( request.getScheme(), request.getServerName(), request.getServerPort() );
        final String url = OAuthMetadata.resourceMetadataUrl( origin, path );
        return challenge + ( challenge.trim().length() > 6 ? ", " : " " ) + RESOURCE_METADATA + "=\"" + url + "\"";
    }
}
