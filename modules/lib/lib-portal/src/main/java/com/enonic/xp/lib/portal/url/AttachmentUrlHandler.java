package com.enonic.xp.lib.portal.url;

import java.util.List;
import java.util.Map;
import com.enonic.xp.portal.url.AttachmentUrlParams;
import com.enonic.xp.portal.url.PortalUrlService;
import com.enonic.xp.script.ScriptValue;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

import static java.util.Objects.requireNonNullElse;

public final class AttachmentUrlHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private String id;

    private String path;

    private String urlType;

    private String name;

    private String label;

    private String projectName;

    private String branch;

    private String baseUrl;

    private boolean download;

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

    public void setUrlType( final String urlType )
    {
        this.urlType = urlType;
    }

    public void setName( final String name )
    {
        this.name = name;
    }

    public void setLabel( final String label )
    {
        this.label = label;
    }

    public void setProjectName( final String projectName )
    {
        this.projectName = projectName;
    }

    public void setBranch( final String branch )
    {
        this.branch = branch;
    }

    /**
     * @deprecated kept for the deprecated {@code baseUrl} parameter of the JS API
     */
    @Deprecated
    public void setBaseUrl( final String baseUrl )
    {
        this.baseUrl = baseUrl;
    }

    public void setDownload( final Boolean download )
    {
        this.download = requireNonNullElse( download, false );
    }

    public void setQueryParams( final ScriptValue params )
    {
        this.queryParams = UrlHandlerHelper.resolveQueryParams( params );
    }

    public String createUrl()
    {
        final AttachmentUrlParams params = new AttachmentUrlParams().id( this.id )
            .path( this.path )
            .type( this.urlType )
            .name( this.name )
            .label( this.label )
            .download( this.download )
            .projectName( this.projectName )
            .branch( this.branch )
            .baseUrl( this.baseUrl );

        if ( this.queryParams != null )
        {
            this.queryParams.forEach( params::param );
        }

        return beanContext.withService( PortalUrlService.class, service -> service.attachmentUrl( params ) );
    }
}
