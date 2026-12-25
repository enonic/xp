package com.enonic.xp.lib.portal.url;

import java.util.List;

import com.enonic.xp.portal.url.PortalUrlService;
import com.enonic.xp.portal.url.ProcessHtmlParams;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class ProcessHtmlHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private String urlType;

    private String value;

    private Integer imageSrcWidth;

    private List<Integer> imageWidths;

    private String imageSizes;

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }

    public ProcessHtmlHandler setUrlType( final String urlType )
    {
        this.urlType = urlType;
        return this;
    }

    public ProcessHtmlHandler setValue( final String value )
    {
        this.value = value;
        return this;
    }

    public ProcessHtmlHandler setImageSrcWidth( final Integer imageSrcWidth )
    {
        this.imageSrcWidth = imageSrcWidth;
        return this;
    }

    public ProcessHtmlHandler setImageWidths( final List<Integer> imageWidths )
    {
        this.imageWidths = imageWidths;
        return this;
    }

    public ProcessHtmlHandler setImageSizes( final String imageSizes )
    {
        this.imageSizes = imageSizes;
        return this;
    }

    public String createUrl()
    {
        final ProcessHtmlParams params = new ProcessHtmlParams().type( this.urlType )
            .value( this.value )
            .imageSrcWidth( this.imageSrcWidth )
            .imageWidths( this.imageWidths )
            .imageSizes( this.imageSizes );

        return beanContext.withService( PortalUrlService.class, service -> service.processHtml( params ) );
    }
}
