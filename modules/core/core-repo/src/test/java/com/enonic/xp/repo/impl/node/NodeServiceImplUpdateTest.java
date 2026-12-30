package com.enonic.xp.repo.impl.node;

import java.time.Instant;

import org.elasticsearch.index.IndexNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.blob.BlobKeys;
import com.enonic.xp.node.NodeVersionKey;
import com.enonic.xp.branch.Branch;
import com.enonic.xp.branch.Branches;
import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeIds;
import com.enonic.xp.node.NodeNotFoundException;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeVersion;
import com.enonic.xp.node.NodeVersionId;
import com.enonic.xp.node.PatchNodeParams;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.repo.impl.binary.BinaryService;
import com.enonic.xp.repo.impl.index.IndexServiceInternal;
import com.enonic.xp.repo.impl.NodeBranchEntries;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.NodeStoreVersion;
import com.enonic.xp.repo.impl.search.NodeSearchService;
import com.enonic.xp.repo.impl.storage.NodeStorageService;
import com.enonic.xp.repository.BranchNotFoundException;
import com.enonic.xp.repository.RepositoryNotFoundException;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.User;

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
    private static final Context CONTEXT = ContextBuilder.create().repositoryId( "my-repo" ).branch( "my-branch" ).authInfo( AuthenticationInfo.create().principals( RoleKeys.ADMIN ).user( User.anonymous() ).build() ).build();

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
    void branch_and_node_are_read_once()
    {
        final NodeBranchEntry entry = createEntry( ID, "/my-node" );
        when( storageService.getNodeBranchEntries( eq( NodeIds.from( NodeId.ROOT, ID ) ), any() ) ).thenReturn(
            createEntries( createEntry( NodeId.ROOT, "/" ), entry ) );
        when( storageService.get( eq( entry ), any() ) ).thenReturn( NODE );
        when( storageService.getVersion( eq( NODE.getNodeVersionId() ), any() ) ).thenReturn( VERSION );
        when( storageService.getNodeVersion( eq( VERSION.getNodeVersionKey() ), any() ) ).thenReturn( NodeStoreVersion.from( NODE ) );

        assertThat( update().id() ).isEqualTo( ID );

        verify( storageService, never() ).exists( any(), any() );
        verify( storageService, never() ).getNodeBranchEntry( any( NodeId.class ), any() );
        verify( storageService, times( 1 ) ).getNodeBranchEntries( any(), any() );
    }

    @Test
    void node_left_behind_in_removed_branch()
    {
        when( storageService.getNodeBranchEntries( any(), any() ) ).thenReturn( createEntries( createEntry( ID, "/my-node" ) ) );

        assertThatThrownBy( this::update ).isInstanceOf( BranchNotFoundException.class );
    }

    @Test
    void missing_node()
    {
        when( storageService.getNodeBranchEntries( any(), any() ) ).thenReturn( createEntries( createEntry( NodeId.ROOT, "/" ) ) );

        assertThatThrownBy( this::update ).isInstanceOf( NodeNotFoundException.class );
    }

    @Test
    void unreadable_node()
    {
        when( storageService.getNodeBranchEntries( any(), any() ) ).thenReturn(
            createEntries( createEntry( NodeId.ROOT, "/" ), createEntry( ID, "/my-node" ) ) );

        assertThatThrownBy( this::update ).isInstanceOf( NodeNotFoundException.class );
    }

    @Test
    void missing_repository()
    {
        when( storageService.getNodeBranchEntries( any(), any() ) ).thenThrow( new IndexNotFoundException( "storage-my-repo" ) );

        assertThatThrownBy( this::update ).isInstanceOf( RepositoryNotFoundException.class );
    }

    @Test
    void missing_branch_is_reported_before_wrong_branches()
    {
        when( storageService.getNodeBranchEntries( any(), any() ) ).thenReturn( NodeBranchEntries.empty() );

        final PatchNodeParams params =
            PatchNodeParams.create().id( ID ).editor( edit -> {} ).branches( Branches.from( Branch.from( "other" ) ) ).build();

        assertThatThrownBy( () -> CONTEXT.callWith( () -> nodeService.patch( params ) ) ).isInstanceOf( BranchNotFoundException.class );
    }

    @Test
    void missing_branch_by_path()
    {
        final UpdateNodeParams params = UpdateNodeParams.create().path( new NodePath( "/my-node" ) ).editor( edit -> {} ).build();

        assertThatThrownBy( () -> CONTEXT.callWith( () -> nodeService.update( params ) ) ).isInstanceOf( BranchNotFoundException.class );
    }

    private Node update()
    {
        return CONTEXT.callWith( () -> nodeService.update( UpdateNodeParams.create().id( ID ).editor( edit -> {} ).build() ) );
    }

    private static NodeBranchEntries createEntries( final NodeBranchEntry... entries )
    {
        final NodeBranchEntries.Builder builder = NodeBranchEntries.create();
        for ( final NodeBranchEntry entry : entries )
        {
            builder.add( entry );
        }
        return builder.build();
    }

    private static NodeBranchEntry createEntry( final NodeId id, final String path )
    {
        return NodeBranchEntry.create()
            .nodeId( id )
            .nodePath( new NodePath( path ) )
            .nodeVersionId( VERSION.getNodeVersionId() )
            .nodeVersionKey( VERSION.getNodeVersionKey() )
            .timestamp( Instant.EPOCH )
            .build();
    }
}
