package com.enonic.xp.core.impl.content;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentConstants;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.schema.content.ContentTypeService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FindNearestContentByPathCommandTest
{
    @Mock
    private NodeService nodeService;

    @Mock
    private ContentTypeService contentTypeService;

    @Mock
    private EventPublisher eventPublisher;

    @Test
    void content_itself()
    {
        site( "/", "a" );
        site( "/a", "b" );

        assertThat( findNearestSite( "/a/b" ).getPath() ).isEqualTo( ContentPath.from( "/a/b" ) );
        verify( nodeService, times( 1 ) ).getByPath( any() );
    }

    @Test
    void nearest_of_two_sites()
    {
        site( "/", "a" );
        site( "/a", "b" );
        folder( "/a/b", "c" );
        folder( "/a/b/c", "d" );

        assertThat( findNearestSite( "/a/b/c/d" ).getPath() ).isEqualTo( ContentPath.from( "/a/b" ) );
    }

    @Test
    void every_content_read_once()
    {
        site( "/", "a" );
        folder( "/a", "b" );
        folder( "/a/b", "c" );

        assertThat( findNearestSite( "/a/b/c" ).getPath() ).isEqualTo( ContentPath.from( "/a" ) );

        verify( nodeService ).getByPath( nodePath( "/a/b/c" ) );
        verify( nodeService ).getByPath( nodePath( "/a" ) );
        verify( nodeService ).getByPath( nodePath( "/a/b" ) );
        verifyNoMoreInteractions( nodeService );
    }

    @Test
    void stops_at_hidden_ancestor()
    {
        site( "/", "a" );
        site( "/a/hidden", "b" );
        folder( "/a/hidden/b", "c" );

        assertThat( findNearestSite( "/a/hidden/b/c" ).getPath() ).isEqualTo( ContentPath.from( "/a" ) );
    }

    @Test
    void missing_content_read_once()
    {
        site( "/", "a" );

        assertThat( findNearestSite( "/a/missing" ).getPath() ).isEqualTo( ContentPath.from( "/a" ) );

        verify( nodeService ).getByPath( nodePath( "/a/missing" ) );
        verify( nodeService ).getByPath( nodePath( "/a" ) );
        verifyNoMoreInteractions( nodeService );
    }

    @Test
    void long_missing_path_does_not_add_reads()
    {
        assertThat( findNearestSite( "/a".repeat( 1000 ) ) ).isNull();
        verify( nodeService, times( 2 ) ).getByPath( any() );
    }

    @Test
    void long_missing_path_below_site_does_not_add_reads()
    {
        site( "/", "a" );

        assertThat( findNearestSite( "/a".repeat( 1000 ) ).getPath() ).isEqualTo( ContentPath.from( "/a" ) );
        verify( nodeService, times( 3 ) ).getByPath( any() );
    }

    @Test
    void root()
    {
        assertThat( findNearestSite( "/" ) ).isNull();
    }

    private void site( final String parent, final String name )
    {
        content( ContentFixture.mockSite( parent, name ) );
    }

    private void folder( final String parent, final String name )
    {
        content( ContentFixture.mockContent( ContentPath.from( parent ), name ) );
    }

    private void content( final Content content )
    {
        when( nodeService.getByPath( nodePath( content.getPath().toString() ) ) ).thenReturn( ContentFixture.mockContentNode( content ) );
    }

    private static NodePath nodePath( final String contentPath )
    {
        return ContentNodeHelper.translateContentPathToNodePath( ContentPath.from( contentPath ) );
    }

    private Content findNearestSite( final String path )
    {
        return ContextBuilder.create()
            .repositoryId( "com.enonic.cms.default" )
            .branch( ContentConstants.BRANCH_DRAFT )
            .build()
            .callWith( () -> FindNearestContentByPathCommand.create()
                .contentPath( ContentPath.from( path ) )
                .predicate( Content::isSite )
                .nodeService( nodeService )
                .contentTypeService( contentTypeService )
                .eventPublisher( eventPublisher )
                .build()
                .execute() );
    }
}
