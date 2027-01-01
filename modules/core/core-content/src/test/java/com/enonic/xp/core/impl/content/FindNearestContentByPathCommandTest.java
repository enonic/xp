package com.enonic.xp.core.impl.content;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentConstants;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodePaths;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.node.Nodes;
import com.enonic.xp.schema.content.ContentTypeService;
import com.enonic.xp.site.Site;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@NullMarked
@ExtendWith(MockitoExtension.class)
class FindNearestContentByPathCommandTest
{
    @Mock
    private NodeService nodeService;

    @Mock
    private ContentTypeService contentTypeService;

    @Mock
    private EventPublisher eventPublisher;

    private Site site;

    private Content folder;

    private Content page;

    private final Map<NodePath, Node> nodes = new HashMap<>();

    @BeforeEach
    void setUp()
    {
        lenient().when( nodeService.getByPath( any() ) ).thenAnswer( invocation -> nodes.get( invocation.<NodePath>getArgument( 0 ) ) );
        lenient().when( nodeService.getByPaths( any() ) )
            .thenAnswer( invocation -> invocation.<NodePaths>getArgument( 0 )
                .stream()
                .map( nodes::get )
                .filter( Objects::nonNull )
                .collect( Nodes.collector() ) );
        site = ContentFixture.mockSite();
        folder = ContentFixture.mockContent( site.getPath(), "folder" );
        page = ContentFixture.mockContent( folder.getPath(), "page" );
        stored( site );
        stored( folder );
        stored( page );
    }

    @Test
    void content_itself_matches()
    {
        assertThat( findNearestSite( site.getPath() ).getPath() ).isEqualTo( site.getPath() );
    }

    @Test
    void ancestor_matches_and_content_is_read_once()
    {
        assertThat( findNearestSite( page.getPath() ).getPath() ).isEqualTo( site.getPath() );

        verify( nodeService ).getByPaths( nodePaths( page.getPath(), site.getPath(), folder.getPath() ) );
        verifyNoMoreInteractions( nodeService );
    }

    @Test
    void missing_content_is_looked_up_once()
    {
        final ContentPath missing = ContentPath.from( folder.getPath(), "missing" );

        assertThat( findNearestSite( missing ).getPath() ).isEqualTo( site.getPath() );

        verify( nodeService ).getByPaths( any() );
        verifyNoMoreInteractions( nodeService );
    }

    @Test
    void missing_ancestor_stops_the_search()
    {
        final ContentPath missing = ContentPath.from( ContentPath.from( site.getPath(), "missing" ), "child" );

        assertThat( findNearestSite( missing ).getPath() ).isEqualTo( site.getPath() );
    }

    @Test
    void nothing_is_nearest_to_root()
    {
        assertThat( findNearestSite( ContentPath.ROOT ) ).isNull();
    }

    @Test
    void nearest_of_two_sites()
    {
        final Site inner = ContentFixture.mockSite( folder.getPath().toString(), "inner" );
        final Content innerPage = ContentFixture.mockContent( inner.getPath(), "page" );
        stored( inner );
        stored( innerPage );

        assertThat( findNearestSite( innerPage.getPath() ).getPath() ).isEqualTo( inner.getPath() );
    }

    @Test
    void site_below_hidden_ancestor_is_skipped()
    {
        final Site inner = ContentFixture.mockSite( ContentPath.from( site.getPath(), "hidden" ).toString(), "inner" );
        final Content innerPage = ContentFixture.mockContent( inner.getPath(), "page" );
        stored( inner );
        stored( innerPage );

        assertThat( findNearestSite( innerPage.getPath() ).getPath() ).isEqualTo( site.getPath() );
    }

    @Test
    void long_missing_path_does_not_add_reads()
    {
        assertThat( findNearestSite( ContentPath.from( "/a".repeat( 1000 ) ) ) ).isNull();

        final ArgumentCaptor<NodePaths> captor = ArgumentCaptor.captor();
        verify( nodeService ).getByPaths( captor.capture() );
        assertThat( captor.getValue() ).hasSize( 11 );
        verifyNoMoreInteractions( nodeService );
    }

    @Test
    void long_missing_path_below_site_does_not_add_reads()
    {
        assertThat( findNearestSite( ContentPath.from( site.getPath() + "/a".repeat( 1000 ) ) ).getPath() ).isEqualTo( site.getPath() );

        final ArgumentCaptor<NodePaths> captor = ArgumentCaptor.captor();
        verify( nodeService ).getByPaths( captor.capture() );
        assertThat( captor.getValue() ).hasSize( 11 );
        verifyNoMoreInteractions( nodeService );
    }

    @Test
    void content_at_top_level_is_read_alone()
    {
        findNearestSite( site.getPath() );

        verify( nodeService ).getByPath( ContentNodeHelper.translateContentPathToNodePath( site.getPath() ) );
        verifyNoMoreInteractions( nodeService );
    }

    @ParameterizedTest
    @CsvSource({"10,1,0", "11,1,1", "12,2,0", "25,3,0"})
    void deep_path_is_read_in_batches( final int ancestorsCount, final int together, final int alone )
    {
        Content parent = site;
        for ( int i = 1; i < ancestorsCount; i++ )
        {
            parent = ContentFixture.mockContent( parent.getPath(), "folder" + i );
            stored( parent );
        }
        final Content deepPage = ContentFixture.mockContent( parent.getPath(), "page" );
        stored( deepPage );

        assertThat( findNearestSite( deepPage.getPath() ).getPath() ).isEqualTo( site.getPath() );
        verify( nodeService, times( together ) ).getByPaths( any() );
        verify( nodeService, times( alone ) ).getByPath( any() );
    }

    @Test
    void nearest_site_is_deeper_than_first_batch()
    {
        Content parent = site;
        for ( int i = 1; i < 12; i++ )
        {
            parent = ContentFixture.mockContent( parent.getPath(), "folder" + i );
            stored( parent );
        }
        final Site inner = ContentFixture.mockSite( parent.getPath().toString(), "inner" );
        stored( inner );

        assertThat( findNearestSite( ContentPath.from( inner.getPath(), "missing" ) ).getPath() ).isEqualTo( inner.getPath() );
    }

    @Test
    void other_letter_case()
    {
        assertThat( findNearestSite( ContentPath.from( page.getPath().toString().toUpperCase( Locale.ROOT ) ) ).getPath() ).isEqualTo(
            site.getPath() );

        verify( nodeService, never() ).getByPath( any() );
    }

    @Test
    void node_at_path_that_only_index_recognizes()
    {
        final ContentPath requested = ContentPath.from( "/i/page" );
        final Site indexMatch = ContentFixture.mockSite( "/", "\u0130" );
        final Node node = ContentFixture.mockContentNode( indexMatch );
        doReturn( Nodes.from( node ) ).when( nodeService ).getByPaths( any() );
        nodes.put( ContentNodeHelper.translateContentPathToNodePath( ContentPath.from( "/i" ) ), node );

        assertThat( findNearestSite( requested ).getPath() ).isEqualTo( indexMatch.getPath() );
    }

    private void stored( final Content content )
    {
        nodes.put( ContentNodeHelper.translateContentPathToNodePath( content.getPath() ), ContentFixture.mockContentNode( content ) );
    }

    private static NodePaths nodePaths( final ContentPath... paths )
    {
        return Stream.of( paths ).map( ContentNodeHelper::translateContentPathToNodePath ).collect( NodePaths.collector() );
    }

    private @Nullable Content findNearestSite( final ContentPath path )
    {
        return ContextBuilder.create()
            .repositoryId( "com.enonic.cms.default" )
            .branch( ContentConstants.BRANCH_DRAFT )
            .build()
            .callWith( () -> FindNearestContentByPathCommand.create()
                .contentPath( path )
                .predicate( Content::isSite )
                .nodeService( nodeService )
                .contentTypeService( contentTypeService )
                .eventPublisher( eventPublisher )
                .build()
                .execute() );
    }
}
