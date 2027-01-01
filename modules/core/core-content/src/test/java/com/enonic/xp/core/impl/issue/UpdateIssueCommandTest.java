package com.enonic.xp.core.impl.issue;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.invocation.InvocationOnMock;

import com.enonic.xp.data.PropertySet;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.issue.Issue;
import com.enonic.xp.issue.IssueConstants;
import com.enonic.xp.issue.IssueId;
import com.enonic.xp.issue.IssueName;
import com.enonic.xp.issue.IssueNotFoundException;
import com.enonic.xp.issue.IssueStatus;
import com.enonic.xp.issue.UpdateIssueParams;
import com.enonic.xp.name.NamePrettyfier;
import com.enonic.xp.node.EditableNode;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeNotFoundException;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.security.PrincipalKey;

import static com.enonic.xp.issue.IssuePropertyNames.CREATOR;
import static com.enonic.xp.issue.IssuePropertyNames.DESCRIPTION;
import static com.enonic.xp.issue.IssuePropertyNames.INDEX;
import static com.enonic.xp.issue.IssuePropertyNames.STATUS;
import static com.enonic.xp.issue.IssuePropertyNames.TITLE;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class UpdateIssueCommandTest
{

    private NodeService nodeService;

    @BeforeEach
    void setUp()
    {
        this.nodeService = Mockito.mock( NodeService.class );
        when( this.nodeService.update( any( UpdateNodeParams.class ) ) ).thenAnswer( this::mockNodeServiceUpdate );
        when( this.nodeService.getById( any( NodeId.class ) ) ).thenAnswer( this::mockNodeServiceGet );
    }

    @Test
    void update()
    {
        final UpdateIssueParams params = makeUpdateIssueParams();
        final UpdateIssueCommand command = updateIssueCommand( params );
        final IssueName issueName = IssueName.from( NamePrettyfier.create( "title" ) );

        final Issue issue = command.execute();
        assertNotNull( issue );
        assertEquals( "title", issue.getTitle() );
        assertEquals( IssueStatus.OPEN, issue.getStatus() );
        assertEquals( issueName, issue.getName() );
    }

    @Test
    void update_edits_current_issue()
    {
        final IssueId issueId = IssueId.create();
        final Node current = createMockNode( NodeId.from( issueId ) );
        current.data().setString( DESCRIPTION, "changed meanwhile" );
        when( this.nodeService.update( any( UpdateNodeParams.class ) ) ).thenAnswer( invocation -> edit( current, invocation ) );

        final Issue issue =
            updateIssueCommand( UpdateIssueParams.create().id( issueId ).editor( edit -> edit.title = "new title" ).build() ).execute();

        assertEquals( "new title", issue.getTitle() );
        assertEquals( "changed meanwhile", issue.getDescription() );
    }

    @Test
    void update_missing_issue()
    {
        when( this.nodeService.getById( any( NodeId.class ) ) ).thenThrow( new NodeNotFoundException( "missing" ) );
        when( this.nodeService.update( any( UpdateNodeParams.class ) ) ).thenThrow( new NodeNotFoundException( "missing" ) );

        assertThatThrownBy( () -> updateIssueCommand( makeUpdateIssueParams() ).execute() ).isInstanceOf( IssueNotFoundException.class );
    }

    private static Node edit( final Node node, final InvocationOnMock invocation )
    {
        final EditableNode editableNode = new EditableNode( node );
        invocation.<UpdateNodeParams>getArgument( 0 ).getEditor().edit( editableNode );
        return editableNode.build();
    }

    private UpdateIssueParams makeUpdateIssueParams()
    {
        return UpdateIssueParams.create().id( IssueId.create() ).build();
    }

    private UpdateIssueCommand updateIssueCommand( UpdateIssueParams params )
    {
        return UpdateIssueCommand.create().params( params ).nodeService( this.nodeService ).build();
    }

    private Node mockNodeServiceUpdate( final InvocationOnMock invocation )
    {
        UpdateNodeParams params = invocation.getArgument( 0 );

        return createMockNode( params.getId() );
    }

    private Node mockNodeServiceGet( final InvocationOnMock invocation )
    {
        NodeId nodeId = invocation.getArgument( 0 );

        return createMockNode( nodeId );
    }

    private Node createMockNode( NodeId nodeId )
    {
        return Node.create()
            .id( nodeId )
            .parentPath( IssueConstants.ISSUE_ROOT_PATH )
            .name( "title" )
            .data( this.createMockData() )
            .childOrder( IssueConstants.DEFAULT_CHILD_ORDER )
            .nodeType( IssueConstants.ISSUE_NODE_COLLECTION )
            .timestamp( Instant.now() )
            .build();
    }

    private PropertyTree createMockData()
    {
        final PropertyTree propertyTree = new PropertyTree();
        final PropertySet issueAsData = propertyTree.getRoot();

        issueAsData.addString( STATUS, IssueStatus.OPEN.toString() );
        issueAsData.addString( CREATOR, PrincipalKey.from( "user:myStore:me" ).toString() );
        issueAsData.addString( TITLE, "title" );
        issueAsData.addLong( INDEX, 1L );

        return propertyTree;
    }
}
