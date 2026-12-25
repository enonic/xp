package com.enonic.xp.lib.project;

import com.enonic.xp.lib.project.mapper.ProjectMapper;
import com.enonic.xp.project.Project;
import com.enonic.xp.project.ProjectName;
import com.enonic.xp.project.ProjectPermissions;
import com.enonic.xp.project.ProjectService;

public final class GetProjectHandler
    extends BaseProjectHandler
{
    private ProjectName id;

    @Override
    protected ProjectMapper doExecute( final ProjectService projectService )
    {
        final Project project = projectService.get( this.id );

        if ( project == null )
        {
            return null;
        }

        final ProjectPermissions projectPermissions = projectService.getPermissions( project.getName() );

        final boolean publicRead = projectService.getPublicRead( project.getName() );

        return ProjectMapper.create().setProject( project ).setProjectPermissions( projectPermissions ).setPublicRead( publicRead ).build();
    }

    public void setId( final String value )
    {
        this.id = ProjectName.from( value );
    }
}
