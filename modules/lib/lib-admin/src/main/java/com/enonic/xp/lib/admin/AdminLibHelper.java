package com.enonic.xp.lib.admin;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.portal.url.GenerateUrlParams;
import com.enonic.xp.portal.url.PortalUrlService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.server.ServerInfo;
import com.enonic.xp.server.VersionInfo;

public final class AdminLibHelper
    implements ScriptBean
{
    private BeanContext beanContext;

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }

    public String getInstallation()
    {
        return ServerInfo.get().getName();
    }

    public String getVersion()
    {
        return VersionInfo.get().getVersion();
    }

    public String getToolUrl( final String application, final String toolName )
    {
        final GenerateUrlParams params = new GenerateUrlParams();
        params.url( "/admin/" + ApplicationKey.from( application ) + "/" + toolName );

        return beanContext.withService( PortalUrlService.class, service -> service.generateUrl( params ) );
    }

    public String getHomeToolUrl( final String urlType )
    {
        final GenerateUrlParams params = new GenerateUrlParams();
        params.url( "/admin" );
        params.type( urlType );

        return beanContext.withService( PortalUrlService.class, service -> service.generateUrl( params ) );
    }
}
