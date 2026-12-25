package com.enonic.xp.lib.content;

import java.util.List;
import java.util.stream.Collectors;

import com.enonic.xp.content.ContentInheritType;
import com.enonic.xp.content.ContentService;
import com.enonic.xp.content.ResetContentInheritParams;
import com.enonic.xp.content.SyncContentService;
import com.enonic.xp.project.ProjectName;

import static java.util.Objects.requireNonNull;

public class ResetInheritanceHandler
    extends BaseContextHandler
{
    private String key;

    private String projectName;

    private List<String> inherit;

    public void setKey( final String key )
    {
        this.key = key;
    }

    public void setProjectName( final String projectName )
    {
        this.projectName = projectName;
    }

    public void setInherit( final List<String> inherit )
    {
        this.inherit = inherit;
    }

    @Override
    protected Object doExecute( final ContentService contentService )
    {
        validate();

        final ResetContentInheritParams params = ResetContentInheritParams.create()
            .contentId( getContentId( contentService, this.key ) )
            .projectName( ProjectName.from( projectName ) )
            .inherit( inherit.stream().map( ContentInheritType::valueOf ).collect( Collectors.toSet() ) )
            .build();

        return beanContext.withService( SyncContentService.class, service -> {
            service.resetInheritance( params );
            return null;
        } );
    }

    private void validate()
    {
        requireNonNull( key, "key is required" );
        requireNonNull( projectName, "projectName is required" );
        requireNonNull( inherit, "inherit is required" );
    }
}
