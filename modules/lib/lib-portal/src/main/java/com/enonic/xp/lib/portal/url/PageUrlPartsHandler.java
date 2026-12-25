package com.enonic.xp.lib.portal.url;

import java.util.List;
import java.util.Map;

import com.enonic.xp.portal.url.PageUrlPartsParams;
import com.enonic.xp.portal.url.PortalScope;
import com.enonic.xp.portal.url.PortalUrlService;
import com.enonic.xp.script.ScriptValue;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.script.serializer.MapSerializable;

/**
 * Backs {@code pageUrlParts} of {@code /lib/xp/portal}.
 */
public final class PageUrlPartsHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private String id;

    private String path;

    private PortalScope scope;

    private Map<String, List<String>> queryParams;

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }

    public void setId( final String id )
    {
        this.id = id;
    }

    public void setPath( final String path )
    {
        this.path = path;
    }

    public void setScope( final PortalScope scope )
    {
        this.scope = scope;
    }

    public void setQueryParams( final ScriptValue params )
    {
        this.queryParams = UrlHandlerHelper.resolveQueryParams( params );
    }

    public MapSerializable createParts()
    {
        final PageUrlPartsParams.Builder params = PageUrlPartsParams.create().setId( this.id ).setPath( this.path ).setScope( this.scope );

        if ( this.queryParams != null )
        {
            params.setQueryParams( this.queryParams );
        }

        return beanContext.withService( PortalUrlService.class, service -> UrlPartsMapper.of( service.pageUrlParts( params.build() ) ) );
    }
}
