package com.enonic.xp.lib.portal.url;

import com.enonic.xp.portal.url.BaseUrlParams;
import com.enonic.xp.portal.url.PortalUrlService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public class BaseUrlHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private String urlType;

    private String projectName;

    private String branch;

    private String id;

    private String path;

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }

    public BaseUrlHandler setUrlType( final String urlType )
    {
        this.urlType = urlType;
        return this;
    }

    public BaseUrlHandler setProjectName( final String projectName )
    {
        this.projectName = projectName;
        return this;
    }

    public BaseUrlHandler setBranch( final String branch )
    {
        this.branch = branch;
        return this;
    }

    public BaseUrlHandler setId( final String id )
    {
        this.id = id;
        return this;
    }

    public BaseUrlHandler setPath( final String path )
    {
        this.path = path;
        return this;
    }

    public String createUrl()
    {
        final BaseUrlParams params = BaseUrlParams.create()
                                         .setUrlType( this.urlType )
                                         .setProjectName( this.projectName )
                                         .setBranch( this.branch )
                                         .setId( this.id )
                                         .setPath( this.path )
                                         .build();
        return beanContext.withService( PortalUrlService.class, service -> service.baseUrl( params ) );
    }
}
