package com.enonic.xp.repo.impl.storage;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.blob.BlobKeys;
import com.enonic.xp.branch.Branch;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodePaths;
import com.enonic.xp.node.NodeStorageException;
import com.enonic.xp.repo.impl.NodeStoreVersion;
import com.enonic.xp.node.NodeVersionId;
import com.enonic.xp.node.NodeVersionKey;
import com.enonic.xp.node.NodeVersion;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.branch.BranchService;
import com.enonic.xp.repo.impl.commit.CommitService;
import com.enonic.xp.repo.impl.node.dao.NodeVersionService;
import com.enonic.xp.repo.impl.version.VersionService;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.acl.AccessControlEntry;
import com.enonic.xp.security.acl.AccessControlList;
import com.enonic.xp.security.acl.Permission;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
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
    void nodes_keep_order_of_paths_and_hidden_ones_are_left_out()
    {
        final NodePaths paths = NodePaths.from( "/a", "/hidden", "/missing", "/b" );
        final NodeBranchEntry a = stored( "a", RoleKeys.EVERYONE );
        final NodeBranchEntry hidden = stored( "hidden", RoleKeys.ADMIN );
        final NodeBranchEntry b = stored( "b", RoleKeys.EVERYONE );
        when( branchService.getByPaths( paths, context ) ).thenReturn(
            Map.of( b.getNodePath(), b, hidden.getNodePath(), hidden, a.getNodePath(), a ) );

        assertThat( instance.get( paths, context ) ).extracting( Node::path ).containsExactly( a.getNodePath(), b.getNodePath() );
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
    void branch_entry_is_not_stored_when_version_fails()
    {
        final NodeStorageException failure = new NodeStorageException( "failed" );
        doThrow( failure ).when( versionService ).store( any(), any() );

        assertThatThrownBy( () -> instance.store( createStoreParams(), context ) ).isSameAs( failure );
        verifyNoInteractions( branchService );
    }

    private StoreNodeParams createStoreParams()
    {
        when( nodeVersionService.store( any(), any() ) ).thenReturn( versionKey );
        when( versionKey.getNodeBlobKey() ).thenReturn( BlobKey.from( "node" ) );

        final Node node = Node.create().id( NodeId.from( "nodeid1" ) ).name( "node1" ).parentPath( NodePath.ROOT ).build();
        return StoreNodeParams.newVersion( node );
    }

    private NodeBranchEntry stored( final String name, final PrincipalKey reader )
    {
        final NodeId nodeId = NodeId.from( name );
        final NodeVersionKey key = NodeVersionKey.create()
            .nodeBlobKey( BlobKey.from( name ) )
            .indexConfigBlobKey( BlobKey.from( name ) )
            .accessControlBlobKey( BlobKey.from( name ) )
            .build();
        when( nodeVersionService.get( key, context ) ).thenReturn( NodeStoreVersion.create()
                                                                       .id( nodeId )
                                                                       .permissions( AccessControlList.create()
                                                                                         .add( AccessControlEntry.create()
                                                                                                   .principal( reader )
                                                                                                   .allow( Permission.READ )
                                                                                                   .build() )
                                                                                         .build() )
                                                                       .build() );
        return NodeBranchEntry.create()
            .nodeId( nodeId )
            .nodePath( new NodePath( "/" + name ) )
            .nodeVersionId( nodeVersionId )
            .nodeVersionKey( key )
            .timestamp( Instant.EPOCH )
            .build();
    }
}
