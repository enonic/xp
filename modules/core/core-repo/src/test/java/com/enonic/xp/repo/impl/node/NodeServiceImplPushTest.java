package com.enonic.xp.repo.impl.node;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.branch.Branch;
import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeIds;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeStorageException;
import com.enonic.xp.node.NodeVersionId;
import com.enonic.xp.node.NodeVersionKey;
import com.enonic.xp.node.PushNodeParams;
import com.enonic.xp.node.PushNodeResult;
import com.enonic.xp.node.PushNodesResult;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntries;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.SearchPreference;
import com.enonic.xp.repo.impl.binary.BinaryService;
import com.enonic.xp.repo.impl.index.IndexServiceInternal;
import com.enonic.xp.repo.impl.search.NodeSearchService;
import com.enonic.xp.repo.impl.storage.NodeStorageService;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NodeServiceImplPushTest
{
    private static final Branch TARGET = Branch.from( "target" );

    private static final Context CONTEXT = ContextBuilder.create()
        .repositoryId( "my-repo" )
        .branch( "source" )
        .authInfo( AuthenticationInfo.create().principals( RoleKeys.ADMIN ).user( User.anonymous() ).build() )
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
        when( storageService.exists( eq( NodeId.ROOT ), any() ) ).thenReturn( true );
        lenient().when( storageService.getNodeBranchEntries( any(), inTarget() ) ).thenReturn( NodeBranchEntries.empty() );
    }

    @Test
    void target_paths_are_looked_up_together()
    {
        final NodeBranchEntry parent = createEntry( "parent", "/parent" );
        final NodeBranchEntry child = createEntry( "child", "/parent/child" );
        sourceContains( List.of( child, parent ) );
        when( storageService.getNodeBranchEntriesByPaths( any(), inTarget() ) ).thenReturn( Map.of() );

        final List<Integer> progress = new ArrayList<>();
        assertThat( push( List.of( child, parent ), progress ).getSuccessful() ).hasSize( 2 );
        assertThat( progress ).containsExactly( 1, 1 );

        final InOrder inOrder = inOrder( storageService );
        inOrder.verify( storageService ).getNodeBranchEntriesByPaths( any(), any() );
        inOrder.verify( storageService ).push( eq( parent ), inTarget() );
        inOrder.verify( storageService ).push( eq( child ), inTarget() );
        verify( storageService, never() ).getNodeBranchEntry( any( NodePath.class ), any() );
    }

    @Test
    void nodes_pushed_before_failure_are_reported()
    {
        final List<NodeBranchEntry> entries = List.of( createEntry( "a", "/a" ), createEntry( "b", "/b" ), createEntry( "c", "/c" ) );
        sourceContains( entries );
        when( storageService.getNodeBranchEntriesByPaths( any(), inTarget() ) ).thenReturn( Map.of() );
        final NodeStorageException failure = new NodeStorageException( "failed" );
        doNothing().doThrow( failure ).when( storageService ).push( any(), any() );

        final List<Integer> progress = new ArrayList<>();
        assertThatThrownBy( () -> push( entries, progress ) ).isSameAs( failure );
        assertThat( progress ).containsExactly( 1 );
        verify( storageService, never() ).push( eq( entries.getLast() ), any() );
    }

    @ParameterizedTest
    @ValueSource(strings = {"/parent/NODE", "/parent/\u0130"})
    void node_at_same_path_exists_in_target( final String existingPath )
    {
        final List<NodeBranchEntry> entries = List.of( createEntry( "node", "/parent/node" ) );
        sourceContains( entries );
        when( storageService.getNodeBranchEntriesByPaths( any(), inTarget() ) ).thenReturn(
            Map.of( new NodePath( "/parent" ), createEntry( "parent", "/parent" ), new NodePath( "/parent/node" ),
                    createEntry( "other", existingPath ) ) );

        assertThat( push( entries, new ArrayList<>() ).getFailed() ).extracting( PushNodeResult::getFailureReason )
            .containsExactly( PushNodeResult.Reason.ALREADY_EXIST );
        verify( storageService, never() ).push( any(), any() );
    }

    @Test
    void target_paths_are_read_from_primary()
    {
        final List<NodeBranchEntry> entries = List.of( createEntry( "node", "/parent/node" ) );
        sourceContains( entries );
        when( storageService.getNodeBranchEntriesByPaths( any(), inTarget() ) ).thenReturn( Map.of() );

        push( entries, new ArrayList<>() );

        verify( storageService ).getNodeBranchEntriesByPaths( any(), argThat(
            context -> context.getSearchPreference() == SearchPreference.PRIMARY ) );
    }

    @Test
    void parent_is_missing_in_target()
    {
        final List<NodeBranchEntry> entries = List.of( createEntry( "node", "/parent/node" ) );
        sourceContains( entries );
        when( storageService.getNodeBranchEntriesByPaths( any(), inTarget() ) ).thenReturn( Map.of() );

        assertThat( push( entries, new ArrayList<>() ).getFailed() ).extracting( PushNodeResult::getFailureReason )
            .containsExactly( PushNodeResult.Reason.PARENT_NOT_FOUND );
        verify( storageService, never() ).push( any(), any() );
    }

    private PushNodesResult push( final List<NodeBranchEntry> entries, final List<Integer> progress )
    {
        return CONTEXT.callWith( () -> nodeService.push( PushNodeParams.create()
                                                            .ids( entries.stream()
                                                                      .map( NodeBranchEntry::getNodeId )
                                                                      .collect( NodeIds.collector() ) )
                                                            .target( TARGET )
                                                            .publishListener( progress::add )
                                                            .build() ) );
    }

    private void sourceContains( final List<NodeBranchEntry> entries )
    {
        when( storageService.getNodeBranchEntries( any(), argThat( context -> context != null && !TARGET.equals( context.getBranch() ) ) ) )
            .thenReturn( createEntries( entries ) );
    }

    private static InternalContext inTarget()
    {
        return argThat( context -> context != null && TARGET.equals( context.getBranch() ) );
    }

    private static NodeBranchEntries createEntries( final List<NodeBranchEntry> entries )
    {
        final NodeBranchEntries.Builder builder = NodeBranchEntries.create();
        entries.forEach( builder::add );
        return builder.build();
    }

    private static NodeBranchEntry createEntry( final String id, final String path )
    {
        return NodeBranchEntry.create()
            .nodeId( NodeId.from( id ) )
            .nodePath( new NodePath( path ) )
            .nodeVersionId( NodeVersionId.from( "version-" + id ) )
            .nodeVersionKey( NodeVersionKey.create()
                                 .nodeBlobKey( BlobKey.from( "node" ) )
                                 .indexConfigBlobKey( BlobKey.from( "index" ) )
                                 .accessControlBlobKey( BlobKey.from( "access" ) )
                                 .build() )
            .timestamp( Instant.EPOCH )
            .build();
    }
}
