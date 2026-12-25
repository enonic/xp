package com.enonic.xp.lib.app;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class DeleteVirtualApplicationHandler
    implements ScriptBean
{
    private String key;

    private BeanContext beanContext;

    public void setKey( final String key )
    {
        this.key = key;
    }

    public Boolean execute()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( key );
        return beanContext.withService( ApplicationService.class, service -> service.deleteVirtualApplication( applicationKey ) );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
