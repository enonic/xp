package com.enonic.xp.core.content;

import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentIds;
import com.enonic.xp.content.ContentNotFoundException;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.content.MoveContentParams;
import com.enonic.xp.content.PushContentParams;
import com.enonic.xp.content.UnpublishContentParams;
import com.enonic.xp.content.UpdateContentParams;
import com.enonic.xp.node.NodeCache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContentServiceImplTest_nodeCache
    extends AbstractContentServiceTest
{
    @Test
    void update_keeps_change_made_by_other_thread()
    {
        cached( () -> {
            final Content content = createContent( ContentPath.ROOT, "content" );
            contentService.getById( content.getId() );

            CompletableFuture.runAsync( () -> ctxDraft().runWith( () -> setString( content, "other", "1" ) ) ).join();
            setString( content, "mine", "2" );

            final Content updated = contentService.getById( content.getId() );
            assertThat( updated.getData().getString( "other" ) ).isEqualTo( "1" );
            assertThat( updated.getData().getString( "mine" ) ).isEqualTo( "2" );
        } );
    }

    @Test
    void move_with_children()
    {
        cached( () -> {
            final Content folder = createContent( ContentPath.ROOT, "folder" );
            final Content child = createContent( folder.getPath(), "child" );
            final Content target = createContent( ContentPath.ROOT, "target" );
            contentService.getById( child.getId() );

            contentService.move( MoveContentParams.create().contentId( folder.getId() ).parentContentPath( target.getPath() ).build() );

            assertThat( contentService.getById( child.getId() ).getPath() ).isEqualTo( ContentPath.from( "/target/folder/child" ) );
            assertThatThrownBy( () -> contentService.getByPath( child.getPath() ) ).isInstanceOf( ContentNotFoundException.class );
        } );
    }

    @Test
    void publish_and_unpublish()
    {
        cached( () -> {
            final Content content = createContent( ContentPath.ROOT, "content" );
            assertThat( isPublished( content ) ).isFalse();

            contentService.publish( PushContentParams.create().contentIds( ContentIds.from( content.getId() ) ).build() );
            assertThat( isPublished( content ) ).isTrue();

            contentService.unpublish( UnpublishContentParams.create().contentIds( ContentIds.from( content.getId() ) ).build() );
            assertThat( isPublished( content ) ).isFalse();
        } );
    }

    private boolean isPublished( final Content content )
    {
        return ctxMaster().callWith( () -> contentService.contentExists( content.getId() ) );
    }

    private void setString( final Content content, final String name, final String value )
    {
        contentService.update(
            new UpdateContentParams().contentId( content.getId() ).editor( edit -> edit.data.setString( name, value ) ) );
    }

    private void cached( final Runnable runnable )
    {
        NodeCache.cached( testprojectName.getRepoId().toString(), () -> {
            runnable.run();
            return null;
        } );
    }
}
