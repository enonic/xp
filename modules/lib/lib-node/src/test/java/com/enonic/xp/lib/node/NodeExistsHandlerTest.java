package com.enonic.xp.lib.node;

import org.junit.jupiter.api.Test;

import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.resource.ResourceKey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NodeExistsHandlerTest
    extends BaseNodeHandlerTest
{
    @Test
    void connectionUsesCurrentServiceForEachOperation()
    {
        final var factory = new NodeHandleFactory();
        factory.initialize( newBeanContext( ResourceKey.from( "myapp:/test" ) ) );
        final NodeHandler connection = factory.create( new NodeHandleContext() );
        assertThat( connection.exist( "123" ) ).isEqualTo( false );

        final NodeService replacement = mock( NodeService.class );
        when( replacement.nodeExists( NodeId.from( "123" ) ) ).thenReturn( true );
        addService( NodeService.class, replacement );

        assertThat( connection.exist( "123" ) ).isEqualTo( true );
    }

    @Test
    void testExistsByPath()
    {
        when( this.nodeService.nodeExists( new NodePath( "/path/to/mynode" ) ) ).thenReturn( true );

        runScript( "/lib/xp/examples/node/exists.js" );
    }

    @Test
    void testExistsById()
    {
        when( this.nodeService.nodeExists( NodeId.from( "123" ) ) ).thenReturn( true );

        runScript( "/lib/xp/examples/node/exists-2.js" );
    }

}
