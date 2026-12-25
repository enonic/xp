package com.enonic.xp.lib.cluster;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.cluster.ClusterService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class ClusterIsLeaderHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private ApplicationKey applicationKey;

    public boolean isLeader()
    {
        return beanContext.withService( ClusterService.class, service -> service.isLeader( this.applicationKey ) );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
        this.applicationKey = context.getApplicationKey();
    }
}
