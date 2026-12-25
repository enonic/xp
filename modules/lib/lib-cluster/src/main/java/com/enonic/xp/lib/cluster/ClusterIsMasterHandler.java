package com.enonic.xp.lib.cluster;

import com.enonic.xp.index.IndexService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class ClusterIsMasterHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    public boolean isMaster()
    {
        return beanContext.withService( IndexService.class, IndexService::isMaster );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
