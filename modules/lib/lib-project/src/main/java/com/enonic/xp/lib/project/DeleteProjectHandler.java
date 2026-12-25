package com.enonic.xp.lib.project;

import com.enonic.xp.project.ProjectName;
import com.enonic.xp.project.ProjectService;

public final class DeleteProjectHandler
    extends BaseProjectHandler
{
    private ProjectName id;

    @Override
    protected Boolean doExecute( final ProjectService projectService )
    {
        return projectService.delete( this.id );
    }

    public void setId( final String value )
    {
        this.id = ProjectName.from( value );
    }
}
