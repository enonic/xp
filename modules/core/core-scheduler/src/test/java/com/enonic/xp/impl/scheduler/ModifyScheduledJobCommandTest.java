package com.enonic.xp.impl.scheduler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.enonic.xp.data.PropertySet;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.node.EditableNode;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.scheduler.ModifyScheduledJobParams;
import com.enonic.xp.scheduler.ScheduleCalendarType;
import com.enonic.xp.scheduler.ScheduledJob;
import com.enonic.xp.scheduler.ScheduledJobName;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ModifyScheduledJobCommandTest
{
    @Mock
    private NodeService nodeService;

    @Test
    void modify_edits_current_job()
    {
        final Node current = createNode( "changed meanwhile" );
        lenient().when( nodeService.getByPath( isA( NodePath.class ) ) ).thenReturn( createNode( "description" ) );
        when( nodeService.update( isA( UpdateNodeParams.class ) ) ).thenAnswer( invocation -> edit( current, invocation ) );

        final ScheduledJob job = ModifyScheduledJobCommand.create()
            .params( ModifyScheduledJobParams.create().name( ScheduledJobName.from( "job" ) ).editor( edit -> edit.enabled = true ).build() )
            .nodeService( nodeService )
            .build()
            .execute();

        assertTrue( job.isEnabled() );
        assertEquals( "changed meanwhile", job.getDescription() );
    }

    private static Node edit( final Node node, final InvocationOnMock invocation )
    {
        final EditableNode editableNode = new EditableNode( node );
        invocation.<UpdateNodeParams>getArgument( 0 ).getEditor().edit( editableNode );
        return editableNode.build();
    }

    private static Node createNode( final String description )
    {
        final PropertyTree data = new PropertyTree();
        data.setString( ScheduledJobPropertyNames.DESCRIPTION, description );
        data.setBoolean( ScheduledJobPropertyNames.ENABLED, false );
        data.setString( ScheduledJobPropertyNames.DESCRIPTOR, "com.enonic.app.test:task" );
        data.addSet( ScheduledJobPropertyNames.CONFIG );

        final PropertySet calendar = data.addSet( ScheduledJobPropertyNames.CALENDAR );
        calendar.setString( ScheduledJobPropertyNames.CALENDAR_TYPE, ScheduleCalendarType.CRON.name() );
        calendar.setString( ScheduledJobPropertyNames.CALENDAR_VALUE, "* * * * *" );
        calendar.setString( ScheduledJobPropertyNames.CALENDAR_TIMEZONE, "UTC" );

        return Node.create().id( NodeId.from( "job-id" ) ).name( "job" ).parentPath( NodePath.ROOT ).data( data ).build();
    }
}
