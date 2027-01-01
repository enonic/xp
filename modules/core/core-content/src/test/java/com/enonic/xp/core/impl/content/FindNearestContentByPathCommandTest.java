package com.enonic.xp.core.impl.content;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentConstants;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.schema.content.ContentTypeService;
import com.enonic.xp.site.Site;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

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

    @BeforeEach
    void setUp()
    {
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

        verify( nodeService, times( 1 ) ).getByPath( ContentNodeHelper.translateContentPathToNodePath( page.getPath() ) );
    }

    @Test
    void missing_content_is_looked_up_once()
    {
        final ContentPath missing = ContentPath.from( folder.getPath(), "missing" );

        assertThat( findNearestSite( missing ).getPath() ).isEqualTo( site.getPath() );

        verify( nodeService, times( 1 ) ).getByPath( ContentNodeHelper.translateContentPathToNodePath( missing ) );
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

        verify( nodeService, times( 2 ) ).getByPath( any() );
    }

    @Test
    void long_missing_path_below_site_does_not_add_reads()
    {
        assertThat( findNearestSite( ContentPath.from( site.getPath() + "/a".repeat( 1000 ) ) ).getPath() ).isEqualTo( site.getPath() );

        verify( nodeService, times( 3 ) ).getByPath( any() );
    }

    private void stored( final Content content )
    {
        lenient().when( nodeService.getByPath( ContentNodeHelper.translateContentPathToNodePath( content.getPath() ) ) )
            .thenReturn( ContentFixture.mockContentNode( content ) );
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
