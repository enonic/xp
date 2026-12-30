package com.enonic.xp.repo.impl.node;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
import com.enonic.xp.node.NodeVersionId;
import com.enonic.xp.node.NodeVersionKey;
import com.enonic.xp.node.PushNodeParams;
import com.enonic.xp.node.PushNodeResult;
import com.enonic.xp.node.PushNodesResult;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntries;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.binary.BinaryService;
import com.enonic.xp.repo.impl.index.IndexServiceInternal;
import com.enonic.xp.repo.impl.search.NodeSearchService;
import com.enonic.xp.repo.impl.storage.NodeStorageService;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
    void nodes_are_pushed_in_batches()
    {
        final NodeBranchEntry parent = createEntry( "parent", "/parent" );
        final List<NodeBranchEntry> entries = new ArrayList<>( List.of( parent ) );
        IntStream.range( 0, 24 ).mapToObj( i -> createEntry( "child" + i, "/parent/child" + i ) ).forEach( entries::add );
        sourceContains( entries );
        when( storageService.getNodeBranchEntriesByPaths( any(), inTarget() ) ).thenReturn( NodeBranchEntries.empty() );

        final List<Integer> progress = new ArrayList<>();
        final PushNodesResult result = push( entries, progress );

        assertThat( result.getSuccessful() ).hasSize( 25 );
        assertThat( progress ).hasSize( 25 ).containsOnly( 1 );

        final ArgumentCaptor<Collection<NodeBranchEntry>> captor = ArgumentCaptor.captor();
        verify( storageService, times( 2 ) ).pushAll( captor.capture(), inTarget() );
        assertThat( captor.getAllValues() ).extracting( Collection::size ).containsExactly( 20, 5 );
        assertThat( captor.getAllValues().getFirst().iterator().next() ).isEqualTo( parent );
        verify( storageService ).getNodeBranchEntriesByPaths( any(), any() );
        verify( storageService, never() ).getNodeBranchEntry( any( NodePath.class ), any() );
    }

    @Test
    void node_at_same_path_exists_in_target()
    {
        final List<NodeBranchEntry> entries = List.of( createEntry( "node", "/parent/node" ) );
        sourceContains( entries );
        when( storageService.getNodeBranchEntriesByPaths( any(), inTarget() ) ).thenReturn(
            createEntries( List.of( createEntry( "parent", "/parent" ), createEntry( "other", "/parent/NODE" ) ) ) );

        assertThat( push( entries, new ArrayList<>() ).getFailed() ).extracting( PushNodeResult::getFailureReason )
            .containsExactly( PushNodeResult.Reason.ALREADY_EXIST );
        verify( storageService, never() ).pushAll( any(), any() );
    }

    @Test
    void parent_is_missing_in_target()
    {
        final List<NodeBranchEntry> entries = List.of( createEntry( "node", "/parent/node" ) );
        sourceContains( entries );
        when( storageService.getNodeBranchEntriesByPaths( any(), inTarget() ) ).thenReturn( NodeBranchEntries.empty() );

        assertThat( push( entries, new ArrayList<>() ).getFailed() ).extracting( PushNodeResult::getFailureReason )
            .containsExactly( PushNodeResult.Reason.PARENT_NOT_FOUND );
        verify( storageService, never() ).pushAll( any(), any() );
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
