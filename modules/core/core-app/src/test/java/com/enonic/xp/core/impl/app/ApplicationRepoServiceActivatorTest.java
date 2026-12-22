package com.enonic.xp.core.impl.app;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;

import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.index.IndexService;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.repository.internal.InternalRepositoryService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApplicationRepoServiceActivatorTest
{
    @Mock
    private BundleContext bundleContext;

    @Mock
    private ServiceRegistration<ApplicationRepoService> service;

    @Mock
    private NodeService nodeService;

    @Mock(stubOnly = true)
    private IndexService indexService;

    @Mock(stubOnly = true)
    private InternalRepositoryService repositoryService;

    @Mock(stubOnly = true)
    private EventPublisher eventPublisher;

    @BeforeEach
    void setUp()
    {
        when( indexService.waitForYellowStatus() ).thenReturn( true );
        when( indexService.isMaster() ).thenReturn( true );
        when( repositoryService.isInitialized( any() ) ).thenReturn( true );
        final Node root = Node.createRoot().data( new PropertyTree() ).build();
        when( nodeService.getById( NodeId.ROOT ) ).thenReturn( root );
    }

    @Test
    void lifecycle()
    {
        final ApplicationRepoServiceActivator activator = new ApplicationRepoServiceActivator( nodeService, indexService, repositoryService, eventPublisher );

        when( bundleContext.registerService( same( ApplicationRepoService.class ), any( ApplicationRepoService.class ), isNull() ) ).
            thenReturn( service );

        activator.activate( bundleContext );

        activator.deactivate();
        verify( service ).unregister();
    }

    @Test
    void master_records_the_migration()
    {
        when( bundleContext.registerService( same( ApplicationRepoService.class ), any( ApplicationRepoService.class ), isNull() ) ).
            thenReturn( service );

        new ApplicationRepoServiceActivator( nodeService, indexService, repositoryService, eventPublisher ).activate( bundleContext );

        final ArgumentCaptor<UpdateNodeParams> captor = ArgumentCaptor.forClass( UpdateNodeParams.class );
        verify( nodeService ).update( captor.capture() );
        assertEquals( NodeId.ROOT, captor.getValue().getId() );
    }
}
