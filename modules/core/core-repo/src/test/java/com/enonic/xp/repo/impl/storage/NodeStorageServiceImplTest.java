package com.enonic.xp.repo.impl.storage;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.blob.BlobKeys;
import com.enonic.xp.branch.Branch;
import com.enonic.xp.node.Attributes;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.repo.impl.NodeStoreVersion;
import com.enonic.xp.node.NodeVersionId;
import com.enonic.xp.node.NodeVersionKey;
import com.enonic.xp.node.NodeVersion;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.branch.BranchService;
import com.enonic.xp.repo.impl.commit.CommitService;
import com.enonic.xp.repo.impl.node.dao.NodeVersionService;
import com.enonic.xp.repo.impl.version.VersionService;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.acl.AccessControlEntry;
import com.enonic.xp.security.acl.AccessControlList;
import com.enonic.xp.security.acl.Permission;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.util.GenericValue;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class NodeStorageServiceImplTest
{
    private NodeStorageServiceImpl instance;

    private VersionService versionService;

    private BranchService branchService;

    private NodeVersionService nodeVersionService;

    private NodeVersionId nodeVersionId;

    private InternalContext context;

    private NodeVersionKey versionKey;

    @BeforeEach
    void setUp()
    {
        versionService = mock( VersionService.class );
        nodeVersionService = mock( NodeVersionService.class );
        branchService = mock( BranchService.class );
        CommitService commitService = mock( CommitService.class );
        IndexDataService indexDataService = mock( IndexDataService.class );

        instance = new NodeStorageServiceImpl( versionService, branchService, commitService, nodeVersionService, indexDataService );

        nodeVersionId = NodeVersionId.from( "000-000-000-000" );

        versionKey = mock( NodeVersionKey.class );

        context = InternalContext.create()
            .repositoryId( RepositoryId.from( "repository-id" ) )
            .principalsKeys( AuthenticationInfo.unAuthenticated().getPrincipals() )
            .branch( Branch.from( "branch" ) )
            .build();
    }

    @Test
    void testGetNode()
    {
        final NodeVersion nodeVersion = NodeVersion.create()
            .nodeId( NodeId.from( "nodeid1" ) )
            .nodeVersionKey( versionKey )
            .binaryBlobKeys( BlobKeys.empty() )
            .nodeVersionId( nodeVersionId )
            .nodePath( NodePath.create().addElement( "node1" ).build() )
            .timestamp( Instant.EPOCH )
            .build();

        final NodeStoreVersion nodeStoreVersion = NodeStoreVersion.create()
            .id( NodeId.from( "nodeid1" ) )
            .permissions( AccessControlList.create()
                              .add( AccessControlEntry.create().principal( RoleKeys.EVERYONE ).allow( Permission.READ ).build() )
                              .build() )
            .build();

        when( versionService.getVersion( any( NodeVersionId.class ), any( InternalContext.class ) ) ).thenReturn( nodeVersion );
        when( nodeVersionService.get( any( NodeVersionKey.class ), any( InternalContext.class ) ) ).thenReturn( nodeStoreVersion );

        final Node result = instance.get( nodeVersionId, context );

        assertNotNull( result );

        verify( versionService, times( 1 ) ).getVersion( any( NodeVersionId.class ), any( InternalContext.class ) );
        verify( nodeVersionService, times( 1 ) ).get( any( NodeVersionKey.class ), any( InternalContext.class ) );
        verifyNoMoreInteractions( versionService, nodeVersionService );
    }

    @Test
    void testGetNode_NodeVersionNotFound()
    {
        when( versionService.getVersion( any( NodeVersionId.class ), any( InternalContext.class ) ) ).thenReturn( null );

        final Node result = instance.get( nodeVersionId, context );

        assertNull( result );

        verify( versionService, times( 1 ) ).getVersion( any( NodeVersionId.class ), any( InternalContext.class ) );
        verifyNoMoreInteractions( versionService );
    }

    @Test
    void testGetNode_NodeStoreVersionNotFound()
    {
        when( versionService.getVersion( any( NodeVersionId.class ), any( InternalContext.class ) ) ).thenReturn(
            NodeVersion.create()
                .nodeId( NodeId.from( "nodeid1" ) )
                .nodeVersionKey( versionKey )
                .binaryBlobKeys( BlobKeys.empty() )
                .nodeVersionId( nodeVersionId )
                .nodePath( NodePath.ROOT )
                .timestamp( Instant.EPOCH )
                .build() );

        when( nodeVersionService.get( any( NodeVersionKey.class ), any( InternalContext.class ) ) ).thenReturn( null );

        final Node result = instance.get( nodeVersionId, context );

        assertNull( result );

        verify( versionService, times( 1 ) ).getVersion( any( NodeVersionId.class ), any( InternalContext.class ) );
        verify( nodeVersionService, times( 1 ) ).get( any( NodeVersionKey.class ), any( InternalContext.class ) );

        verifyNoMoreInteractions( versionService, nodeVersionService );
    }

    @Test
    void version_and_branch_entry_are_stored_together()
    {
        instance.store( createStoreParams( "key" ), context );

        verify( branchService ).storeWithVersion( any(), eq( context ) );
        verifyNoInteractions( versionService );
    }

    @Test
    void version_with_long_attribute_key_is_stored_first()
    {
        instance.store( createStoreParams( "k".repeat( 40_000 ) ), context );

        final InOrder inOrder = inOrder( versionService, branchService );
        inOrder.verify( versionService ).store( any(), eq( context ) );
        inOrder.verify( branchService ).store( any(), eq( context ) );
    }

    private StoreNodeParams createStoreParams( final String attributeKey )
    {
        when( nodeVersionService.store( any(), any() ) ).thenReturn( versionKey );
        when( versionKey.getNodeBlobKey() ).thenReturn( BlobKey.from( "node" ) );

        final Node node = Node.create().id( NodeId.from( "nodeid1" ) ).name( "node1" ).parentPath( NodePath.ROOT ).build();
        return StoreNodeParams.newVersion( node,
                                           Attributes.create().attribute( attributeKey, GenericValue.stringValue( "value" ) ).build() );
    }
}
