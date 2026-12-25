package com.enonic.xp.app.system;

import java.time.Instant;
import java.util.Collection;
import java.util.Objects;
import java.util.Optional;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.exception.ForbiddenAccessException;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.task.TaskId;
import com.enonic.xp.task.TaskInfo;
import com.enonic.xp.task.TaskService;

public final class TaskUtils
{
    private TaskUtils()
    {
    }

    public static void requireAdmin()
    {
        final AuthenticationInfo authInfo = ContextAccessor.current().getAuthInfo();
        if ( !authInfo.hasRole( RoleKeys.ADMIN ) )
        {
            throw new ForbiddenAccessException( authInfo.getUser() );
        }
    }

    static void checkAlreadySubmitted( final BeanContext context, final TaskId taskId )
    {
        context.withService( TaskService.class, service -> {
            checkAlreadySubmitted( service.getTaskInfo( taskId ), service.getAllTasks() );
            return null;
        } );
    }

    public static void checkAlreadySubmitted( final TaskInfo currentTaskInfo, final Collection<TaskInfo> allTasks )
    {
        final TaskId currentTaskId = currentTaskInfo.getId();
        final String currentTaskName = currentTaskInfo.getName();
        final Instant currentTaskStartTime = currentTaskInfo.getStartTime();

        final Optional<TaskInfo> priorTask = allTasks.stream()
            .filter( ti -> !Objects.equals( ti.getId(), currentTaskId ) )
            .filter( ti -> currentTaskName.equals( ti.getName() ) )
            .filter( ti -> !ti.isDone() )
            .filter( ti -> ti.getStartTime().isBefore( currentTaskStartTime ) ||
                ti.getStartTime().equals( currentTaskStartTime ) && ti.getId().toString().compareTo( currentTaskId.toString() ) < 0 )
            .findAny();

        if ( priorTask.isPresent() )
        {
            throw new IllegalStateException( "Task " + currentTaskName + " [" + priorTask.get().getId() + "] is already submitted" );
        }
    }

}
