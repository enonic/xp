package com.enonic.xp.core.export;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.core.AbstractNodeTest;
import com.enonic.xp.core.impl.export.NodeExporter;
import com.enonic.xp.core.impl.export.NodeImporter;
import com.enonic.xp.core.impl.export.reader.ZipVirtualFile;
import com.enonic.xp.core.impl.export.writer.ZipExportWriter;
import com.enonic.xp.core.internal.orderkey.OrderKeyCodec;
import com.enonic.xp.export.NodeExportResult;
import com.enonic.xp.export.NodeImportResult;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.node.DeleteNodeParams;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.PatchNodeParams;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.node.ReorderChildNodeParams;
import com.enonic.xp.node.SortNodeParams;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.node.NodeHelper;
import com.enonic.xp.repo.impl.node.SortNodeCommand;
import com.enonic.xp.repo.impl.storage.StoreNodeParams;
import com.enonic.xp.security.acl.AccessControlEntry;
import com.enonic.xp.security.acl.AccessControlList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class OrderKeyExportImportTest
    extends AbstractNodeTest
{
    @TempDir
    Path temporaryFolder;

    @BeforeEach
    void setUp()
    {
        this.createDefaultRootNode();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void round_trip_preserves_positions_with_fresh_keys( final boolean importNodeIds )
        throws Exception
    {
        final Node parent = createNode( NodePath.ROOT, "parent" );
        final Node childA = storeChild( parent.path(), "child-a", 3000, true );
        storeChild( parent.path(), "child-b", 5000, true );
        storeChild( parent.path(), "child-c", 4000, true );
        nodeService.sort( SortNodeParams.create().nodeId( childA.id() ).childOrder( ChildOrder.orderKeyOrder() ).build() );

        storeChild( parent.path(), "legacy-first", 2000, false );
        storeChild( parent.path(), "legacy-last", 1000, false );

        SortNodeCommand.create()
            .params( SortNodeParams.create().nodeId( parent.id() ).childOrder( ChildOrder.orderKeyOrder() ).build() )
            .indexServiceInternal( this.indexServiceInternal )
            .storageService( this.storageService )
            .searchService( this.searchService )
            .build()
            .execute();
        refresh();

        final Map<String, String> sourceOrder = childOrderSnapshot( parent.path() );
        assertThat( sourceOrder.keySet() ).containsExactly( "child-b", "child-c", "child-a", "legacy-first", "legacy-last" );

        final Path archive = exportArchive( parent.path() );
        try (FileSystem zip = FileSystems.newFileSystem( archive ))
        {
            final Path metadata = zip.getPath( "/order-key-export/parent/_" );
            try (var entries = Files.list( metadata ))
            {
                assertThat( entries.map( entry -> entry.getFileName().toString() ) )
                    .containsExactlyInAnyOrder( "manualChildOrder.txt", "node.xml" );
            }
            assertThat( Files.readAllLines( metadata.resolve( "manualChildOrder.txt" ) ) )
                .containsExactlyElementsOf( sourceOrder.keySet() );
        }
        nodeService.delete( DeleteNodeParams.create().nodeId( parent.id() ).refresh( RefreshMode.ALL ).build() );

        final NodeImportResult importResult = NodeHelper.runAsAdmin( () -> importArchive( archive, importNodeIds ) );
        assertThat( importResult.getImportErrors() ).isEmpty();
        refresh();

        final Node importedParent = this.nodeService.getByPath( parent.path() );
        assertEquals( ChildOrder.orderKeyOrder(), importedParent.getChildOrder() );
        assertThat( importedParent.getOrderKey() ).isNotNull();

        final Node importedChildA = nodeService.getByPath( childA.path() );
        assertEquals( ChildOrder.orderKeyOrder(), importedChildA.getChildOrder() );
        assertEquals( importNodeIds, importedChildA.id().equals( childA.id() ) );

        final Map<String, String> importedOrder = childOrderSnapshot( parent.path() );
        assertThat( importedOrder.keySet() ).containsExactlyElementsOf( sourceOrder.keySet() );

        assertThat( importedOrder.values() ).doesNotContainNull();
        sourceOrder.forEach( ( name, key ) -> assertNotEquals( key, importedOrder.get( name ) ) );
    }

    @ParameterizedTest
    @CsvSource({"false,false,true", "true,false,true", "false,true,true", "true,true,true", "false,false,false", "true,false,false"})
    void root_round_trip( final boolean destinationKeyOrdered, final boolean destinationPopulated, final boolean sourceHasChildren )
        throws IOException
    {
        final SortNodeParams.Builder sort = SortNodeParams.create().nodeId( NodeId.ROOT ).childOrder( ChildOrder.orderKeyOrder() );
        if ( sourceHasChildren )
        {
            final Node childA = createNode( NodePath.ROOT, "child-a" );
            final Node childZ = createNode( NodePath.ROOT, "child-z" );
            sort.addManualOrder( ReorderChildNodeParams.create().nodeId( childZ.id() ).moveBefore( childA.id() ).build() );
        }
        nodeService.sort( sort.build() );
        refresh();

        final Map<String, String> sourceOrder = childOrderSnapshot( NodePath.ROOT );
        if ( sourceHasChildren )
        {
            assertThat( sourceOrder.keySet() ).containsExactly( "child-z", "child-a" );
        }
        final Path archive = exportArchive( NodePath.ROOT );

        ctxOther().callWith( () -> {
            final ChildOrder destinationOrder = destinationKeyOrdered ? ChildOrder.orderKeyOrder() : ChildOrder.name();
            final Node destinationRoot = nodeService.patch( PatchNodeParams.create()
                                                               .id( NodeId.ROOT )
                                                               .editor( node -> {
                                                                   node.childOrder = destinationOrder;
                                                                   node.data.setString( "rootData", "destination" );
                                                               } )
                                                               .build() ).getResult( ContextAccessor.current().getBranch() );
            final String existingKey = destinationPopulated ? createNode( NodePath.ROOT, "existing" ).getOrderKey() : null;
            final String replacedPathKey = destinationPopulated ? createNode( NodePath.ROOT, "child-a" ).getOrderKey() : null;

            final NodeImportResult imported = importArchive( archive, false );
            assertThat( imported.getImportErrors() ).isEmpty();
            final Node importedRoot = nodeService.getById( NodeId.ROOT );
            assertEquals( destinationRoot.data(), importedRoot.data() );
            assertEquals( destinationRoot.getPermissions(), importedRoot.getPermissions() );

            final Map<String, String> importedOrder = childOrderSnapshot( NodePath.ROOT );
            if ( destinationPopulated )
            {
                assertEquals( destinationOrder, importedRoot.getChildOrder() );
                assertThat( importedOrder.keySet() ).containsExactlyInAnyOrder( "child-a", "child-z", "existing" );
                assertEquals( existingKey, importedOrder.get( "existing" ) );
                assertEquals( replacedPathKey, importedOrder.get( "child-a" ) );
                assertNotEquals( sourceOrder.get( "child-z" ), importedOrder.get( "child-z" ) );
            }
            else
            {
                assertEquals( ChildOrder.orderKeyOrder(), importedRoot.getChildOrder() );
                assertThat( importedOrder.keySet() ).containsExactlyElementsOf( sourceOrder.keySet() );
                assertThat( importedOrder.values() ).doesNotContainNull();
                sourceOrder.forEach( ( name, key ) -> assertNotEquals( key, importedOrder.get( name ) ) );
            }

            if ( destinationPopulated || destinationKeyOrdered )
            {
                assertThat( imported.getSkippedNodes() ).containsExactly( NodePath.ROOT );
            }
            else
            {
                assertThat( imported.getUpdateNodes() ).containsExactly( NodePath.ROOT );
            }
            return null;
        } );
    }

    private Path exportArchive( final NodePath sourcePath )
        throws IOException
    {
        final Path exportDir = Files.createDirectories( temporaryFolder.resolve( "export" ) );
        try (ZipExportWriter writer = ZipExportWriter.create( exportDir, "order-key-export" ))
        {
            final NodeExportResult export = NodeHelper.runAsAdmin( NodeExporter.create()
                                       .nodeService( this.nodeService )
                                       .nodeExportWriter( writer )
                                       .sourceNodePath( sourcePath )
                                       .targetDirectory( exportDir.resolve( "order-key-export" ) )
                                       .xpVersion( "1.0.0" )
                                       .build()::execute );
            assertThat( export.getExportErrors() ).isEmpty();
            writer.complete();
        }
        return exportDir.resolve( "order-key-export.zip" );
    }

    private NodeImportResult importArchive( final Path archive, final boolean importNodeIds )
        throws IOException
    {
        return NodeImporter.create()
            .nodeService( this.nodeService )
            .sourceDirectory( ZipVirtualFile.from( archive ) )
            .targetNodePath( NodePath.ROOT )
            .importNodeIds( importNodeIds )
            .build()
            .execute();
    }

    private Map<String, String> childOrderSnapshot( final NodePath parentPath )
    {
        final Map<String, String> order = new LinkedHashMap<>();
        for ( final NodeId id : findByParent( parentPath ).getNodeIds() )
        {
            final Node node = this.nodeService.getById( id );
            order.put( node.name().toString(), node.getOrderKey() );
        }
        return order;
    }

    private Node storeChild( final NodePath parent, final String name, final long timestampSeconds, final boolean keyed )
    {
        final NodeId id = NodeId.from( name );
        final Instant timestamp = Instant.ofEpochSecond( timestampSeconds );
        final Node node = Node.create()
            .id( id )
            .parentPath( parent )
            .name( name )
            .timestamp( timestamp )
            .orderKey( keyed ? new OrderKeyCodec().initial( timestamp, id.toString() ) : null )
            .permissions( AccessControlList.of(
                AccessControlEntry.create().principal( TEST_DEFAULT_USER.getKey() ).allowAll().build() ) )
            .build();
        return this.storageService.store( StoreNodeParams.newVersion( node ), InternalContext.from( ContextAccessor.current() ) ).node();
    }
}
