package com.enonic.xp.lib.vhost;

import com.enonic.xp.lib.vhost.mapper.VirtualHostsMapper;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.web.vhost.VirtualHostService;

public class VirtualHostHandler
    implements ScriptBean
{

    private BeanContext beanContext;

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }

    public boolean isEnabled()
    {
        return beanContext.withService( VirtualHostService.class, VirtualHostService::isEnabled );
    }

    public Object getVirtualHosts()
    {
        return new VirtualHostsMapper( beanContext.withService( VirtualHostService.class, VirtualHostService::getVirtualHosts ) );
    }

}
