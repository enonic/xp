package com.enonic.xp.lib.portal.url;

import java.util.List;
import java.util.Map;

import com.enonic.xp.portal.url.GenerateUrlParams;
import com.enonic.xp.portal.url.PortalUrlService;
import com.enonic.xp.script.ScriptValue;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class UrlHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private String path;

    private List<String> pathSegments;

    private String urlType;

    private Map<String, List<String>> queryParams;

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }

    public void setPath( final Object value )
    {
        if ( value instanceof ScriptValue scriptValue && scriptValue.isArray() )
        {
            this.pathSegments = scriptValue.getArray( String.class );
        }
        else if ( value instanceof String )
        {
            this.path = (String) value;
        }
        else
        {
            throw new IllegalArgumentException( "Invalid path value" );
        }
    }

    public void setUrlType( final String urlType )
    {
        this.urlType = urlType;
    }

    public void setQueryParams( final ScriptValue params )
    {
        this.queryParams = UrlHandlerHelper.resolveQueryParams( params );
    }

    public String createUrl()
    {
        final GenerateUrlParams params = new GenerateUrlParams().url( this.path ).pathSegments( this.pathSegments ).type( this.urlType );

        if ( this.queryParams != null )
        {
            this.queryParams.forEach( params::param );
        }

        return beanContext.withService( PortalUrlService.class, service -> service.generateUrl( params ) );
    }
}
