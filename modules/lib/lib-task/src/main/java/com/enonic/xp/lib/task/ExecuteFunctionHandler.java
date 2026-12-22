package com.enonic.xp.lib.task;

import java.util.function.Function;
import java.util.function.Supplier;

import com.enonic.xp.portal.PortalRequest;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.task.SubmitLocalTaskParams;
import com.enonic.xp.task.TaskId;
import com.enonic.xp.task.TaskService;

public final class ExecuteFunctionHandler
    implements ScriptBean
{
    private Supplier<TaskService> taskServiceSupplier;

    private Supplier<PortalRequest> requestSupplier;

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
        readRequestInput();
        final TaskService taskService = taskServiceSupplier.get();
        final TaskId taskId = taskService.submitLocalTask( SubmitLocalTaskParams.create()
                                                               .runnableTask( new TaskWrapper( taskFunction, description ) )
                                                               .description( description )
                                                               .build() );
        return taskId.toString();
    }

    private void readRequestInput()
    {
        final PortalRequest request = requestSupplier.get();
        if ( request != null )
        {
            request.getBody();
            request.getParams().size();
        }
    }

    @Override
    public void initialize( final BeanContext context )
    {
        taskServiceSupplier = context.getService( TaskService.class );
        requestSupplier = context.getBinding( PortalRequest.class );
    }
}
