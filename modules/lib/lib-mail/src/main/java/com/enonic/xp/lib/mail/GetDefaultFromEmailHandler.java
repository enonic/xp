package com.enonic.xp.lib.mail;

import com.enonic.xp.mail.MailService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public class GetDefaultFromEmailHandler
    implements ScriptBean
{

    private BeanContext beanContext;

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }

    public String execute()
    {
        return beanContext.withService( MailService.class, MailService::getDefaultFromEmail );
    }
}
