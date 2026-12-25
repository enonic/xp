package com.enonic.xp.lib.scheduler;

import java.util.Optional;

import com.google.common.base.Preconditions;

import com.enonic.xp.lib.scheduler.mapper.ScheduledJobMapper;
import com.enonic.xp.scheduler.ScheduledJobName;
import com.enonic.xp.scheduler.SchedulerService;

public final class GetScheduledJobHandler
    extends BaseSchedulerHandler
{
    private ScheduledJobName name;

    @Override
    protected ScheduledJobMapper doExecute( final SchedulerService schedulerService )
    {
        return Optional.ofNullable( schedulerService.get( name ) ).
            map( ScheduledJobMapper::from ).
            orElse( null );
    }

    @Override
    protected void validate()
    {
        Preconditions.checkArgument( name != null && !name.getValue().isBlank(), "name must be set" );
    }

    public void setName( final String value )
    {
        name = ScheduledJobName.from( value );
    }
}
