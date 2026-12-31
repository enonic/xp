package com.enonic.xp.core.impl.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.enonic.xp.content.ContentConstants;
import com.enonic.xp.content.ContentPropertyNames;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.index.IndexService;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.project.Project;
import com.enonic.xp.project.ProjectName;
import com.enonic.xp.repository.RepositoryNotFoundException;
import com.enonic.xp.repository.RepositoryService;
import com.enonic.xp.repository.internal.InternalRepositoryService;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.SecurityService;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectServiceImplTest
{
    private static final ProjectName PROJECT_NAME = ProjectName.from( "my-project" );

    @Mock
    private RepositoryService repositoryService;

    @Mock
    private InternalRepositoryService internalRepositoryService;

    @Mock
    private IndexService indexService;

    @Mock
    private NodeService nodeService;

    @Mock
    private SecurityService securityService;

    @Mock
    private EventPublisher eventPublisher;

    @Mock
    private ProjectConfig config;

    @InjectMocks
    private ProjectServiceImpl projectService;

    @Test
    void get_reads_only_content_root()
    {
        final PropertyTree data = new PropertyTree();
        data.setString( ContentPropertyNames.DISPLAY_NAME, "My Project" );
        when( nodeService.getByPath( ContentConstants.CONTENT_ROOT_PATH ) ).thenReturn(
            Node.create().name( ContentConstants.CONTENT_ROOT_PATH.getName() ).parentPath( NodePath.ROOT ).data( data ).build() );

        final Project project = getAsAdmin();

        assertThat( project.getName() ).isEqualTo( PROJECT_NAME );
        assertThat( project.getDisplayName() ).isEqualTo( "My Project" );
        verify( nodeService ).getByPath( ContentConstants.CONTENT_ROOT_PATH );
        verifyNoMoreInteractions( nodeService );
        verifyNoInteractions( repositoryService, internalRepositoryService );
    }

    @Test
    void get_missing_content_root()
    {
        assertThat( getAsAdmin() ).isNull();
    }

    @Test
    void get_missing_repository()
    {
        when( nodeService.getByPath( ContentConstants.CONTENT_ROOT_PATH ) ).thenThrow(
            new RepositoryNotFoundException( PROJECT_NAME.getRepoId() ) );

        assertThat( getAsAdmin() ).isNull();
    }

    private Project getAsAdmin()
    {
        return ContextBuilder.create()
            .authInfo( AuthenticationInfo.create().user( User.anonymous() ).principals( RoleKeys.ADMIN ).build() )
            .build()
            .callWith( () -> projectService.get( PROJECT_NAME ) );
    }
}
