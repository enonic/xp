package com.enonic.xp.core.content;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.archive.ArchiveContentParams;
import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentId;
import com.enonic.xp.content.ContentName;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.content.FindContentByParentParams;
import com.enonic.xp.content.MoveContentParams;
import com.enonic.xp.content.ReorderChildContentParams;
import com.enonic.xp.content.SortContentParams;
import com.enonic.xp.content.UpdateContentParams;
import com.enonic.xp.content.UpdateWorkflowParams;
import com.enonic.xp.content.WorkflowInfo;
import com.enonic.xp.content.WorkflowState;
import com.enonic.xp.context.Context;
import com.enonic.xp.core.impl.content.ContentAttributesHelper;
import com.enonic.xp.core.impl.content.ContentEventsSyncParams;
import com.enonic.xp.core.impl.content.ContentSyncEventType;
import com.enonic.xp.core.impl.content.ParentContentSynchronizer;
import com.enonic.xp.core.internal.orderkey.OrderKeyCodec;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeVersion;
import com.enonic.xp.node.PatchNodeParams;
import com.enonic.xp.util.GenericValue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderKeySyncTest
    extends AbstractContentSynchronizerTest
{
    private ParentContentSynchronizer synchronizer;

    @BeforeEach
    void init()
    {
        synchronizer = new ParentContentSynchronizer( this.layersContentService );
    }

    @Test
    void created_content_carries_the_placement_of_its_source()
    {
        final Content sourceParent = projectContext.callWith( () -> createContent( ContentPath.ROOT ) );
        final Content sourceChild = projectContext.callWith( () -> createContent( sourceParent.getPath() ) );

        syncCreated( sourceParent.getId() );
        syncCreated( sourceChild.getId() );

        assertEquals( orderKeyIn( projectContext, sourceChild.getId() ), orderKeyIn( layerContext, sourceChild.getId() ),
                      "an inherited content holds the key it holds in the project it comes from" );
        assertEquals( orderKeyIn( layerContext, sourceChild.getId() ),
                      layerContext.callWith( () -> layersContentService.getById( sourceChild.getId() ).orElseThrow().getOrderKey() ),
                      "the content read surface shows the same key the node holds" );
    }

    @Test
    void inherited_creation_preserves_the_keyless_tail()
    {
        final Content parent = projectContext.callWith( () -> createContent( ContentPath.ROOT ) );
        final Content keyedChild = projectContext.callWith( () -> createContent( parent.getPath(), "keyed" ) );
        final Content keylessChild = projectContext.callWith( () -> createContent( parent.getPath(), "keyless" ) );
        projectContext.runWith( () -> {
            contentService.sort( SortContentParams.create().contentId( parent.getId() ).childOrder( ChildOrder.orderKeyOrder() ).build() );
            nodeService.patch( PatchNodeParams.create().id( NodeId.from( keylessChild.getId() ) )
                                   .editor( node -> node.orderKey = null )
                                   .build() );
        } );

        syncCreated( parent.getId() );
        syncCreated( keyedChild.getId() );
        syncCreated( keylessChild.getId() );

        assertNull( orderKeyIn( layerContext, keylessChild.getId() ) );
        assertThat( layerContext.callWith( () -> contentService.findByParent(
                FindContentByParentParams.create().parentId( parent.getId() ).build() ).getContents() ) )
            .map( Content::getId )
            .containsExactly( keyedChild.getId(), keylessChild.getId() );
    }

    @Test
    void reorder_in_the_source_project_travels_to_the_layer()
    {
        final Content sourceParent = projectContext.callWith( () -> createContent( ContentPath.ROOT ) );
        final Content childA = projectContext.callWith( () -> createContent( sourceParent.getPath(), "child-a" ) );
        final Content childB = projectContext.callWith( () -> createContent( sourceParent.getPath(), "child-b" ) );

        syncCreated( sourceParent.getId() );
        syncCreated( childA.getId() );
        syncCreated( childB.getId() );

        projectContext.runWith( () -> contentService.sort(
            SortContentParams.create().contentId( sourceParent.getId() ).childOrder( ChildOrder.orderKeyOrder() ).build() ) );
        final Content sortedTarget = syncSorted( sourceParent.getId() );
        assertEquals( ChildOrder.orderKeyOrder(), sortedTarget.getChildOrder() );

        layerContext.runWith( () -> contentService.move(
            MoveContentParams.create().contentId( sourceParent.getId() ).newName( ContentName.from( "layer-parent" ) ).build() ) );

        final String initialLayerKey = orderKeyIn( layerContext, childA.getId() );
        final String liftedKey = liftInSource( childA.getId() );
        syncSorted( sourceParent.getId() );
        assertEquals( initialLayerKey, orderKeyIn( layerContext, childA.getId() ) );

        syncUpdated( childA.getId() );

        final String layerKeyA = orderKeyIn( layerContext, childA.getId() );
        final String layerKeyB = orderKeyIn( layerContext, childB.getId() );
        assertEquals( liftedKey, layerKeyA, "the reordered child holds the same key in the layer" );
        assertTrue( layerKeyA.compareTo( layerKeyB ) < 0, "the layer shows the source order: lifted child first" );
    }

    @Test
    void source_placement_sync_preserves_local_folder_order_and_content()
    {
        final Content sourceParent = projectContext.callWith( () -> createContent( ContentPath.ROOT ) );
        final Content child = projectContext.callWith( () -> createContent( sourceParent.getPath() ) );
        final Content sibling = projectContext.callWith( () -> createContent( sourceParent.getPath(), "sibling" ) );
        syncCreated( sourceParent.getId() );
        syncCreated( child.getId() );
        syncCreated( sibling.getId() );

        layerContext.runWith( () -> contentService.sort( SortContentParams.create()
                                                            .contentId( sourceParent.getId() )
                                                            .childOrder( ChildOrder.orderKeyOrder() )
                                                            .addManualOrder( ReorderChildContentParams.create()
                                                                                 .contentToMove( child.getId() )
                                                                                 .contentToMoveBefore( sibling.getId() )
                                                                                 .build() )
                                                            .build() ) );
        layerContext.runWith( () -> contentService.update(
            new UpdateContentParams().contentId( child.getId() ).editor( edit -> edit.displayName = "Local child" ) ) );
        projectContext.runWith( () -> {
            contentService.sort(
                SortContentParams.create().contentId( sourceParent.getId() ).childOrder( ChildOrder.name() ).build() );
            contentService.update(
                new UpdateContentParams().contentId( sourceParent.getId() ).editor( edit -> edit.displayName = "Source parent" ) );
            contentService.updateWorkflow( UpdateWorkflowParams.create().contentId( sourceParent.getId() )
                                               .editor( edit -> edit.workflow = WorkflowInfo.ready() )
                                               .build() );
        } );
        syncSorted( sourceParent.getId() );
        syncUpdated( sourceParent.getId() );

        final String localKey = orderKeyIn( layerContext, child.getId() );
        final String sourceKey = liftInSource( child.getId() );
        assertNotEquals( localKey, sourceKey );

        syncUpdated( child.getId() );

        final Content layerParent = layerContext.callWith( () -> contentService.getById( sourceParent.getId() ) );
        assertEquals( ChildOrder.orderKeyOrder(), layerParent.getChildOrder() );
        assertEquals( "Source parent", layerParent.getDisplayName() );
        final Content layerChild = layerContext.callWith( () -> contentService.getById( child.getId() ) );
        assertEquals( sourceKey, layerChild.getOrderKey() );
        assertEquals( "Local child", layerChild.getDisplayName() );
    }

    @Test
    void source_placement_sync_preserves_layer_workflow()
    {
        final Content sourceParent = projectContext.callWith( () -> createContent( ContentPath.ROOT ) );
        final Content child = projectContext.callWith( () -> createContent( sourceParent.getPath() ) );
        syncCreated( sourceParent.getId() );
        syncCreated( child.getId() );

        projectContext.runWith( () -> contentService.updateWorkflow( UpdateWorkflowParams.create().contentId( child.getId() )
                                                                        .editor( edit -> edit.workflow = WorkflowInfo.inProgress() )
                                                                        .build() ) );
        final String sourceKey = liftInSource( child.getId() );

        syncUpdated( child.getId() );

        final Content layerChild = layerContext.callWith( () -> contentService.getById( child.getId() ) );
        assertEquals( sourceKey, layerChild.getOrderKey() );
        assertEquals( WorkflowState.READY, layerChild.getWorkflowInfo().getState() );
    }

    @Test
    void placement_only_sync_records_sync_action_and_keeps_editorial_version()
    {
        final Content parent = projectContext.callWith( () -> createContent( ContentPath.ROOT ) );
        final Content child = projectContext.callWith( () -> createContent( parent.getPath() ) );
        final NodeId nodeId = NodeId.from( child.getId() );
        syncCreated( parent.getId() );
        syncCreated( child.getId() );

        final Node editorial = layerContext.callWith( () -> nodeService.getById( nodeId ) );
        layerContext.runWith( () -> contentService.updateWorkflow( UpdateWorkflowParams.create().contentId( child.getId() )
                                                                      .editor( edit -> edit.workflow = WorkflowInfo.inProgress() )
                                                                      .build() ) );
        final Node beforeSync = layerContext.callWith( () -> nodeService.getById( nodeId ) );
        assertNotEquals( editorial.getNodeVersionId(), beforeSync.getNodeVersionId() );
        final String sourceKey = liftInSource( child.getId() );

        syncUpdated( child.getId() );

        layerContext.runWith( () -> {
            final Node active = nodeService.getById( nodeId );
            assertEquals( sourceKey, active.getOrderKey() );
            assertNotEquals( beforeSync.getNodeVersionId(), active.getNodeVersionId() );
            assertEquals( beforeSync.getTimestamp(), active.getTimestamp() );
            final NodeVersion activeVersion = nodeService.getVersion( nodeId, active.getNodeVersionId() );
            assertNotNull( activeVersion );
            assertNotNull( activeVersion.getAttributes() );
            final GenericValue syncAction = activeVersion.getAttributes().get( ContentAttributesHelper.SYNC_ATTR );
            assertNotNull( syncAction );
            assertEquals( editorial.getNodeVersionId().toString(),
                          syncAction.property( ContentAttributesHelper.EDITORIAL_PROPERTY ).asString() );
        } );
    }

    @Test
    void source_folder_order_syncs_independently_of_locally_edited_content()
    {
        final Content parent = projectContext.callWith( () -> createContent( ContentPath.ROOT ) );
        syncCreated( parent.getId() );
        layerContext.runWith( () -> contentService.update(
            new UpdateContentParams().contentId( parent.getId() ).editor( edit -> edit.displayName = "Local folder" ) ) );
        projectContext.runWith( () -> contentService.sort(
            SortContentParams.create().contentId( parent.getId() ).childOrder( ChildOrder.name() ).build() ) );

        syncUpdated( parent.getId() );

        final Content layerParent = layerContext.callWith( () -> contentService.getById( parent.getId() ) );
        assertEquals( ChildOrder.name(), layerParent.getChildOrder() );
        assertEquals( "Local folder", layerParent.getDisplayName() );
    }

    @Test
    void source_reorder_preserves_local_placement_under_another_parent()
    {
        final Content sourceParent = projectContext.callWith( () -> createContent( ContentPath.ROOT, "source" ) );
        final Content destination = projectContext.callWith( () -> createContent( ContentPath.ROOT, "destination" ) );
        final Content child = projectContext.callWith( () -> createContent( sourceParent.getPath() ) );
        syncCreated( sourceParent.getId() );
        syncCreated( destination.getId() );
        syncCreated( child.getId() );

        layerContext.runWith( () -> contentService.move(
            MoveContentParams.create().contentId( child.getId() ).parentContentPath( destination.getPath() ).build() ) );
        final String localKey = orderKeyIn( layerContext, child.getId() );
        assertNotEquals( localKey, liftInSource( child.getId() ) );

        syncUpdated( child.getId() );

        assertEquals( localKey, orderKeyIn( layerContext, child.getId() ) );
    }

    @Test
    void inherited_move_copies_the_destination_order_key()
    {
        final Content sourceParent = projectContext.callWith( () -> createContent( ContentPath.ROOT, "source" ) );
        final Content destination = projectContext.callWith( () -> createContent( ContentPath.ROOT, "destination" ) );
        final Content child = projectContext.callWith( () -> createContent( sourceParent.getPath() ) );
        syncCreated( sourceParent.getId() );
        syncCreated( destination.getId() );
        syncCreated( child.getId() );

        projectContext.runWith( () -> contentService.sort(
            SortContentParams.create().contentId( destination.getId() ).childOrder( ChildOrder.orderKeyOrder() ).build() ) );
        syncSorted( destination.getId() );

        final Content localSibling = layerContext.callWith( () -> createContent( destination.getPath(), "layer-only" ) );
        final String localSiblingKey =
            new OrderKeyCodec().initial( Instant.ofEpochSecond( 1_000 ), localSibling.getId().toString() );
        layerContext.runWith( () -> nodeService.patch( PatchNodeParams.create()
                                                           .id( NodeId.from( localSibling.getId() ) )
                                                           .editor( node -> node.orderKey = localSiblingKey )
                                                           .build() ) );
        projectContext.runWith( () -> contentService.move(
            MoveContentParams.create().contentId( child.getId() ).parentContentPath( destination.getPath() ).build() ) );

        sync( child.getId(), ContentSyncEventType.MOVED );

        final Content moved = layerContext.callWith( () -> layersContentService.getById( child.getId() ).orElseThrow() );
        assertEquals( destination.getPath(), moved.getParentPath() );
        assertNotEquals( child.getOrderKey(), moved.getOrderKey() );
        assertEquals( orderKeyIn( projectContext, child.getId() ), moved.getOrderKey() );
    }

    @Test
    void inherited_move_to_the_content_root_copies_the_order_key()
    {
        final Content sourceParent = projectContext.callWith( () -> createContent( ContentPath.ROOT, "source" ) );
        final Content child = projectContext.callWith( () -> createContent( sourceParent.getPath() ) );
        syncCreated( sourceParent.getId() );
        syncCreated( child.getId() );

        final ContentId sourceRoot = projectContext.callWith( () -> layersContentService.getByPath( ContentPath.ROOT ).orElseThrow().getId() );
        final ContentId targetRoot = layerContext.callWith( () -> layersContentService.getByPath( ContentPath.ROOT ).orElseThrow().getId() );
        assertNotEquals( sourceRoot, targetRoot );

        projectContext.runWith( () -> contentService.move(
            MoveContentParams.create().contentId( child.getId() ).parentContentPath( ContentPath.ROOT ).build() ) );
        final String rootOrderKey = liftInSource( child.getId() );

        sync( child.getId(), ContentSyncEventType.MOVED );

        final Content moved = layerContext.callWith( () -> layersContentService.getById( child.getId() ).orElseThrow() );
        assertEquals( ContentPath.ROOT, moved.getParentPath() );
        assertEquals( rootOrderKey, moved.getOrderKey() );

        final String staleKey = new OrderKeyCodec().initial( Instant.ofEpochSecond( 1_000 ), child.getId().toString() );
        layerContext.runWith( () -> nodeService.patch( PatchNodeParams.create().id( NodeId.from( child.getId() ) )
                                                           .editor( node -> node.orderKey = staleKey ).build() ) );
        assertEquals( staleKey, orderKeyIn( layerContext, child.getId() ) );

        sync( child.getId(), ContentSyncEventType.MOVED );

        assertEquals( rootOrderKey, orderKeyIn( layerContext, child.getId() ) );
    }

    @Test
    void inherited_archive_copies_the_source_order_key()
    {
        final Content source = projectContext.callWith( () -> createContent( ContentPath.ROOT ) );
        syncCreated( source.getId() );

        projectContext.runWith( () -> contentService.archive( ArchiveContentParams.create().contentId( source.getId() ).build() ) );
        final String archiveKey = new OrderKeyCodec().initial( Instant.ofEpochSecond( 1_000 ), source.getId().toString() );
        projectArchiveContext.runWith( () -> nodeService.patch( PatchNodeParams.create()
                                                                    .id( NodeId.from( source.getId() ) )
                                                                    .editor( node -> node.orderKey = archiveKey )
                                                                    .build() ) );

        sync( source.getId(), ContentSyncEventType.MOVED );

        final Content archived = layerArchiveContext.callWith( () -> layersContentService.getById( source.getId() ).orElseThrow() );
        assertEquals( ContentPath.ROOT, archived.getParentPath() );
        assertEquals( archiveKey, archived.getOrderKey() );
    }

    @Test
    void clearing_a_source_key_clears_the_inherited_key()
    {
        final Content sourceParent = projectContext.callWith( () -> createContent( ContentPath.ROOT ) );
        final Content sourceChild = projectContext.callWith( () -> createContent( sourceParent.getPath() ) );

        syncCreated( sourceParent.getId() );
        syncCreated( sourceChild.getId() );

        assertNotNull( orderKeyIn( layerContext, sourceChild.getId() ) );
        projectContext.runWith( () -> nodeService.patch( PatchNodeParams.create()
                                                             .id( NodeId.from( sourceChild.getId() ) )
                                                             .editor( toBeEdited -> toBeEdited.orderKey = null )
                                                             .build() ) );

        syncUpdated( sourceChild.getId() );

        assertNull( orderKeyIn( layerContext, sourceChild.getId() ) );
    }

    private String orderKeyIn( final Context context, final ContentId contentId )
    {
        return context.callWith( () -> nodeService.getById( NodeId.from( contentId ) ).getOrderKey() );
    }

    private String liftInSource( final ContentId id )
    {
        final String orderKey = new OrderKeyCodec().initial( Instant.now().plusSeconds( 60 ), id.toString() );
        projectContext.runWith( () -> nodeService.patch(
            PatchNodeParams.create().id( NodeId.from( id ) ).editor( node -> node.orderKey = orderKey ).build() ) );
        return orderKey;
    }

    private void syncCreated( final ContentId contentId )
    {
        sync( contentId, ContentSyncEventType.CREATED );
    }

    private void syncUpdated( final ContentId contentId )
    {
        sync( contentId, ContentSyncEventType.UPDATED );
    }

    private Content syncSorted( final ContentId contentId )
    {
        sync( contentId, ContentSyncEventType.SORTED );
        return layerContext.callWith( () -> layersContentService.getById( contentId ).orElseThrow() );
    }

    private void sync( final ContentId contentId, final ContentSyncEventType type )
    {
        synchronizer.sync( ContentEventsSyncParams.create()
                               .addContentId( contentId )
                               .sourceProject( project.getName() )
                               .targetProject( layer.getName() )
                               .syncEventType( type )
                               .build() );
    }
}
