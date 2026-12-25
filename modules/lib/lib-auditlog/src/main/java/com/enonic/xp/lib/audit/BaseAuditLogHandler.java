package com.enonic.xp.lib.audit;

import com.enonic.xp.audit.AuditLogService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public abstract class BaseAuditLogHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    public final Object execute()
    {
        return beanContext.withService( AuditLogService.class, this::doExecute );
    }

    protected abstract Object doExecute( AuditLogService auditLogService );

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
