package com.enonic.xp.repo.impl.node;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.blob.BlobKeys;
import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeNotFoundException;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeVersion;
import com.enonic.xp.node.NodeVersionId;
import com.enonic.xp.node.NodeVersionKey;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.repo.impl.NodeStoreVersion;
import com.enonic.xp.repo.impl.binary.BinaryService;
import com.enonic.xp.repo.impl.index.IndexServiceInternal;
import com.enonic.xp.repo.impl.search.NodeSearchService;
import com.enonic.xp.repo.impl.storage.NodeStorageService;
import com.enonic.xp.repository.BranchNotFoundException;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NodeServiceImplUpdateTest
{
    private static final Context CONTEXT = ContextBuilder.create()
        .repositoryId( "my-repo" )
        .branch( "my-branch" )
        .authInfo( AuthenticationInfo.create().principals( RoleKeys.ADMIN ).user( User.anonymous() ).build() )
        .build();

    private static final NodeId ID = NodeId.from( "my-node" );

    private static final Node NODE = Node.create()
        .id( ID )
        .name( "my-node" )
        .parentPath( NodePath.ROOT )
        .nodeVersionId( NodeVersionId.from( "my-version" ) )
        .timestamp( Instant.EPOCH )
        .build();

    private static final NodeVersion VERSION = NodeVersion.create()
        .nodeId( ID )
        .nodePath( NODE.path() )
        .nodeVersionId( NODE.getNodeVersionId() )
        .nodeVersionKey( NodeVersionKey.create()
                             .nodeBlobKey( BlobKey.from( "node" ) )
                             .indexConfigBlobKey( BlobKey.from( "index" ) )
                             .accessControlBlobKey( BlobKey.from( "access" ) )
                             .build() )
        .binaryBlobKeys( BlobKeys.empty() )
        .timestamp( Instant.EPOCH )
        .build();

    @Mock
    private IndexServiceInternal indexServiceInternal;

    @Mock
    private NodeStorageService storageService;

    @Mock
    private NodeSearchService searchService;

    @Mock
    private EventPublisher eventPublisher;

    @Mock
    private BinaryService binaryService;

    private NodeServiceImpl nodeService;

    @BeforeEach
    void setUp()
    {
        nodeService = new NodeServiceImpl( indexServiceInternal, storageService, searchService, eventPublisher, binaryService );
    }

    @Test
    void node_is_read_once()
    {
        when( storageService.exists( eq( NodeId.ROOT ), any() ) ).thenReturn( true );
        when( storageService.get( eq( ID ), any() ) ).thenReturn( NODE );
        when( storageService.getVersion( eq( NODE.getNodeVersionId() ), any() ) ).thenReturn( VERSION );
        when( storageService.getNodeVersion( eq( VERSION.getNodeVersionKey() ), any() ) ).thenReturn( NodeStoreVersion.from( NODE ) );

        assertThat( update().id() ).isEqualTo( ID );

        verify( storageService, times( 1 ) ).get( eq( ID ), any() );
        verify( storageService, never() ).getNodeBranchEntry( any( NodeId.class ), any() );
    }

    @Test
    void node_is_not_read_when_branch_is_missing()
    {
        assertThatThrownBy( this::update ).isInstanceOf( BranchNotFoundException.class );

        verify( storageService, never() ).get( any( NodeId.class ), any() );
    }

    @Test
    void missing_node()
    {
        when( storageService.exists( eq( NodeId.ROOT ), any() ) ).thenReturn( true );

        assertThatThrownBy( this::update ).isInstanceOf( NodeNotFoundException.class );
    }

    private Node update()
    {
        return CONTEXT.callWith( () -> nodeService.update( UpdateNodeParams.create().id( ID ).editor( edit -> {} ).build() ) );
    }
}
