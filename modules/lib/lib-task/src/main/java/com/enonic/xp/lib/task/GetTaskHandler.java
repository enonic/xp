package com.enonic.xp.lib.task;

import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.task.TaskId;
import com.enonic.xp.task.TaskInfo;
import com.enonic.xp.task.TaskService;

public final class GetTaskHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private String taskId;

    public void setTaskId( final String taskId )
    {
        this.taskId = taskId;
    }

    public TaskMapper getTask()
    {
        final TaskInfo taskInfo = beanContext.withService( TaskService.class, service -> service.getTaskInfo( TaskId.from( taskId ) ) );

        return taskInfo == null ? null : new TaskMapper( taskInfo );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
