package com.enonic.xp.repo.impl.node;

import org.elasticsearch.index.IndexNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.repo.impl.binary.BinaryService;
import com.enonic.xp.repo.impl.index.IndexServiceInternal;
import com.enonic.xp.repo.impl.search.NodeSearchService;
import com.enonic.xp.repo.impl.storage.NodeStorageService;
import com.enonic.xp.repository.BranchNotFoundException;
import com.enonic.xp.repository.RepositoryNotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NodeServiceImplNodeExistsTest
{
    private static final Context CONTEXT = ContextBuilder.create().repositoryId( "my-repo" ).branch( "my-branch" ).build();

    private static final NodeId ID = NodeId.from( "my-node" );

    private static final NodePath PATH = new NodePath( "/my-node" );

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
    void node_left_behind_in_removed_branch()
    {
        final Node node = Node.create().id( ID ).name( "my-node" ).parentPath( NodePath.ROOT ).build();
        lenient().when( storageService.get( eq( ID ), any() ) ).thenReturn( node );
        lenient().when( storageService.get( eq( PATH ), any() ) ).thenReturn( node );
        when( storageService.exists( eq( NodeId.ROOT ), any() ) ).thenReturn( false );

        assertThatThrownBy( this::existsById ).isInstanceOf( BranchNotFoundException.class );
        assertThatThrownBy( this::existsByPath ).isInstanceOf( BranchNotFoundException.class );
    }

    @Test
    void missing_node_in_existing_branch()
    {
        when( storageService.exists( eq( NodeId.ROOT ), any() ) ).thenReturn( true );

        assertThat( existsById() ).isFalse();
        assertThat( existsByPath() ).isFalse();
    }

    @Test
    void missing_branch()
    {
        assertThatThrownBy( this::existsById ).isInstanceOf( BranchNotFoundException.class );
        assertThatThrownBy( this::existsByPath ).isInstanceOf( BranchNotFoundException.class );
    }

    @Test
    void missing_repository()
    {
        lenient().when( storageService.exists( eq( NodeId.ROOT ), any() ) ).thenThrow( new IndexNotFoundException( "storage-my-repo" ) );
        lenient().when( storageService.get( eq( ID ), any() ) ).thenThrow( new IndexNotFoundException( "storage-my-repo" ) );
        lenient().when( storageService.get( eq( PATH ), any() ) ).thenThrow( new IndexNotFoundException( "storage-my-repo" ) );

        assertThatThrownBy( this::existsById ).isInstanceOf( RepositoryNotFoundException.class );
        assertThatThrownBy( this::existsByPath ).isInstanceOf( RepositoryNotFoundException.class );
    }

    @Test
    void unreadable_node_data_fails()
    {
        lenient().when( storageService.exists( eq( NodeId.ROOT ), any() ) ).thenReturn( true );
        when( storageService.get( eq( ID ), any() ) ).thenThrow( new IllegalStateException( "Blob record not found" ) );
        when( storageService.get( eq( PATH ), any() ) ).thenThrow( new IllegalStateException( "Blob record not found" ) );

        assertThatThrownBy( this::existsById ).hasMessage( "Blob record not found" );
        assertThatThrownBy( this::existsByPath ).hasMessage( "Blob record not found" );
    }

    private boolean existsById()
    {
        return CONTEXT.callWith( () -> nodeService.nodeExists( ID ) );
    }

    private boolean existsByPath()
    {
        return CONTEXT.callWith( () -> nodeService.nodeExists( PATH ) );
    }
}
