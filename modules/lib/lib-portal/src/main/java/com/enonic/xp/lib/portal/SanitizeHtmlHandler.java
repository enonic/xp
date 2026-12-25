package com.enonic.xp.lib.portal;

import com.enonic.xp.portal.owasp.HtmlSanitizer;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class SanitizeHtmlHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    public String sanitizeHtml( final String html )
    {
        return html == null ? null : beanContext.withService( HtmlSanitizer.class, service -> service.sanitizeHtml( html ) );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
