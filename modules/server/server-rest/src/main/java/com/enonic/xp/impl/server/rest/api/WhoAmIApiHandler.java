package com.enonic.xp.impl.server.rest.api;

import java.util.Map;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import com.fasterxml.jackson.core.JsonProcessingException;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.portal.universalapi.UniversalApiHandler;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.security.token.ScopeService;
import com.enonic.xp.server.ServerInfo;
import com.enonic.xp.server.internal.WhoAmI;
import com.enonic.xp.web.HttpMethod;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;

/**
 * {@code server:whoami} - who the request is authenticated as and which XP answers: the user, the roles the request
 * holds, the access token it came with, if any, and the server's name and version (with the build's commit for a snapshot).
 * A client calls it to check a login and to learn what its credentials are good for.
 * <p>
 * Every authenticated user may call it, and no vhost can switch it off: it has no verb for a mapping to leave out.
 */
@Component(service = UniversalApiHandler.class, property = {"key=server:whoami", "title=Who Am I API", "mount=management",
    "allowedPrincipals=role:system.authenticated"})
public class WhoAmIApiHandler
    extends ManagementApiHandler
{
    static final String KEY = "server:whoami";

    @Activate
    public WhoAmIApiHandler( @Reference final ScopeService scopeService )
    {
        super( KEY, scopeService );

        route( HttpMethod.GET, "/", this::whoAmI );
    }

    private WebResponse whoAmI( final WebRequest request, final Map<String, String> params )
        throws JsonProcessingException
    {
        final AuthenticationInfo authInfo = ContextAccessor.current().getAuthInfo();
        if ( !authInfo.isAuthenticated() || authInfo.getUser() == null )
        {
            return error( HttpStatus.UNAUTHORIZED, null );
        }
        return WebResponse.create( json( WhoAmI.describe( authInfo, ServerInfo.get() ) ) )
            .header( "Cache-Control", "private, no-store" )
            .build();
    }
}
