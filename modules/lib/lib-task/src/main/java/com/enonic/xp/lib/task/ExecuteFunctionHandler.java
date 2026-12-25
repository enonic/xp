package com.enonic.xp.lib.task;

import java.util.function.Function;

import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.task.SubmitLocalTaskParams;
import com.enonic.xp.task.TaskId;
import com.enonic.xp.task.TaskService;

public final class ExecuteFunctionHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private String description;

    private Function<Object, Object> taskFunction;

    public void setDescription( final String description )
    {
        this.description = description;
    }

    public void setFunc( final Function<Object, Object> taskFunction )
    {
        this.taskFunction = taskFunction;
    }

    public String executeFunction()
    {
        final SubmitLocalTaskParams params = SubmitLocalTaskParams.create()
                                                 .runnableTask( new TaskWrapper( taskFunction, description ) )
                                                 .description( description )
                                                 .build();
        final TaskId taskId = beanContext.withService( TaskService.class, service -> service.submitLocalTask( params ) );
        return taskId.toString();
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
