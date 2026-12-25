package com.enonic.xp.lib.task;

import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.task.TaskService;

public final class IsRunningHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    public boolean isRunning( final String taskNameOrId )
    {
        return beanContext.withService( TaskService.class, TaskService::getRunningTasks ).stream().
            anyMatch( ( t ) -> t.getName().equals( taskNameOrId ) || t.getId().toString().equals( taskNameOrId ) );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
