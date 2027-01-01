package com.enonic.xp.core.impl.project;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import com.enonic.xp.branch.Branches;
import com.enonic.xp.content.ContentConstants;
import com.enonic.xp.content.ContentPropertyNames;
import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.data.PropertySet;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.index.IndexService;
import com.enonic.xp.node.EditableNode;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeNotFoundException;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.node.PatchNodeParams;
import com.enonic.xp.node.PatchNodeResult;
import com.enonic.xp.project.ModifyProjectParams;
import com.enonic.xp.project.Project;
import com.enonic.xp.project.ProjectConstants;
import com.enonic.xp.project.ProjectName;
import com.enonic.xp.project.ProjectNotFoundException;
import com.enonic.xp.repository.Repository;
import com.enonic.xp.repository.RepositoryService;
import com.enonic.xp.repository.internal.InternalRepositoryService;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.SecurityService;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProjectServiceImplTest
{
    private static final ProjectName PROJECT = ProjectName.from( "my-project" );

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

    private ProjectServiceImpl projectService;

    @BeforeEach
    void setUp()
    {
        projectService = new ProjectServiceImpl( repositoryService, internalRepositoryService, indexService, nodeService, securityService,
                                                 eventPublisher, config );
        when( repositoryService.get( PROJECT.getRepoId() ) ).thenReturn(
            Repository.create().id( PROJECT.getRepoId() ).branches( Branches.from( ContentConstants.BRANCH_MASTER ) ).build() );
    }

    @Test
    void modify_keeps_change_stored_after_separate_read()
    {
        when( nodeService.getByPath( ContentConstants.CONTENT_ROOT_PATH ) ).thenReturn( contentRoot( "name", "old description" ) );
        when( nodeService.patch( any() ) ).thenAnswer(
            invocation -> patch( contentRoot( "name", "new description" ), invocation.getArgument( 0 ) ) );

        final Project modified = adminContext().callWith( () -> projectService.modify(
            ModifyProjectParams.create().name( PROJECT ).editor( edit -> edit.displayName = "new name" ).build() ) );

        assertThat( modified.getDisplayName() ).isEqualTo( "new name" );
        assertThat( modified.getDescription() ).isEqualTo( "new description" );
    }

    @Test
    void modify_project_without_content_root()
    {
        when( nodeService.patch( any() ) ).thenThrow( new NodeNotFoundException( "missing" ) );

        final ModifyProjectParams params = ModifyProjectParams.create().name( PROJECT ).editor( edit -> edit.displayName = "new" ).build();

        assertThatThrownBy( () -> adminContext().callWith( () -> projectService.modify( params ) ) ).isInstanceOf(
            ProjectNotFoundException.class );
    }

    private static PatchNodeResult patch( final Node stored, final PatchNodeParams params )
    {
        final EditableNode editableNode = new EditableNode( stored );
        params.getEditor().edit( editableNode );
        return PatchNodeResult.create().nodeId( stored.id() ).addResult( ContentConstants.BRANCH_DRAFT, editableNode.build() ).build();
    }

    private static Node contentRoot( final String displayName, final String description )
    {
        final PropertyTree data = new PropertyTree();
        data.setString( ContentPropertyNames.DISPLAY_NAME, displayName );
        final PropertySet contentData = data.addSet( ContentPropertyNames.DATA );
        contentData.setString( ProjectConstants.PROJECT_DESCRIPTION_PROPERTY, description );
        return Node.create().id( NodeId.from( "content-root" ) ).parentPath( NodePath.ROOT ).name( "content" ).data( data ).build();
    }

    private static Context adminContext()
    {
        final User user = User.create().key( PrincipalKey.ofSuperUser() ).login( PrincipalKey.ofSuperUser().getId() ).build();
        return ContextBuilder.create().authInfo( AuthenticationInfo.create().user( user ).principals( RoleKeys.ADMIN ).build() ).build();
    }
}
