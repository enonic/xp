package com.enonic.xp.repo.impl.node.dao;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.type.TypeReference;
import com.google.common.io.ByteSource;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.blob.BlobRecord;
import com.enonic.xp.blob.Segment;
import com.enonic.xp.blob.SegmentLevel;
import com.enonic.xp.content.ContentConstants;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.core.internal.json.ObjectMapperHelper;
import com.enonic.xp.data.PropertyArrayJson;
import com.enonic.xp.data.PropertySet;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.data.PropertyTreeJson;
import com.enonic.xp.data.ValueTypes;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.index.IndexConfig;
import com.enonic.xp.index.PatternIndexConfigDocument;
import com.enonic.xp.internal.blobstore.MemoryBlobRecord;
import com.enonic.xp.internal.blobstore.MemoryBlobStore;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeType;
import com.enonic.xp.node.NodeVersionKey;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeStoreVersion;
import com.enonic.xp.repo.impl.config.RepoConfiguration;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.repository.RepositorySegmentUtils;
import com.enonic.xp.security.acl.AccessControlList;

import static com.enonic.xp.repo.impl.node.NodeConstants.INDEX_CONFIG_SEGMENT_LEVEL;
import static com.enonic.xp.repo.impl.node.NodeConstants.NODE_SEGMENT_LEVEL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NodeVersionServiceImplTest
{
    private static final MemoryBlobStore BLOB_STORE = new MemoryBlobStore();

    private NodeVersionServiceImpl nodeDao = new NodeVersionServiceImpl( BLOB_STORE, new RepoConfiguration( Map.of() ) );

    @BeforeEach
    void setUp()
    {
        this.nodeDao = new NodeVersionServiceImpl( BLOB_STORE, new RepoConfiguration( Map.of() ) );
    }

    @Test
    void store()
    {
        final PropertyTree data = new PropertyTree();
        data.addString( "myName", "myValue" );

        final NodeStoreVersion nodeVersion = NodeStoreVersion.create()
            .nodeType( NodeType.DEFAULT_NODE_COLLECTION )
            .id( new NodeId() )
            .childOrder( ChildOrder.defaultOrder() )
            .data( data )
            .permissions( AccessControlList.empty() )
            .indexConfigDocument( PatternIndexConfigDocument.create().defaultConfig( IndexConfig.BY_TYPE ).build() )
            .build();
        final NodeVersionKey nodeVersionKey = executeInContext( () -> nodeDao.store( nodeVersion, createInternalContext() ) );

        assertNotNull( nodeVersionKey );

        final BlobRecord nodeBlobRecord =
            BLOB_STORE.getRecord( executeInContext( () -> createSegment( NODE_SEGMENT_LEVEL ) ), nodeVersionKey.getNodeBlobKey() );
        assertNotNull( nodeBlobRecord );
        final BlobRecord indexBlobRecord = BLOB_STORE.getRecord( executeInContext( () -> createSegment( INDEX_CONFIG_SEGMENT_LEVEL ) ),
                                                                 nodeVersionKey.getIndexConfigBlobKey() );
        assertNotNull( indexBlobRecord );
    }

    @Test
    void getVersion()
    {
        final PropertyTree data = new PropertyTree();
        data.addString( "myName", "myValue" );
        final PropertySet set = data.newSet();
        set.setString( "myNameInSet", "myValueInSet" );
        set.addSet( "mySet", set );
        set.addSet( "myEmptySet", data.newSet() );
        set.ensureProperty( "myNoValuePropertySet", ValueTypes.PROPERTY_SET );
        set.ensureProperty( "myNoValueString", ValueTypes.STRING );
        set.addSet( "myNullSet", null );
        set.addString( "myNullString", null );

        final NodeStoreVersion nodeVersion = NodeStoreVersion.create()
            .nodeType( NodeType.DEFAULT_NODE_COLLECTION )
            .id( new NodeId() )
            .childOrder( ChildOrder.defaultOrder() )
            .data( data )
            .indexConfigDocument( PatternIndexConfigDocument.create().defaultConfig( IndexConfig.BY_TYPE ).build() )
            .build();

        final NodeVersionKey nodeVersionKey = executeInContext( () -> nodeDao.store( nodeVersion, createInternalContext() ) );

        final NodeStoreVersion returnedNodeVersion = executeInContext( () -> nodeDao.get( nodeVersionKey, createInternalContext() ) );

        assertEquals( returnedNodeVersion.id(), nodeVersion.id() );
        assertEquals( returnedNodeVersion.data(), nodeVersion.data() );
    }

    @Test
    void getVersion_issue_10558()
        throws Exception
    {
        final List<PropertyArrayJson> list = ObjectMapperHelper.create()
            .readValue(
                "[\n" + "    {\n" + "        \"name\": \"target\",\n" + "        \"type\": \"Reference\",\n" + "        \"values\": [\n" +
                    "            \n" + "        ]\n" + "    },\n" + "    {\n" + "        \"name\": \"parameters\",\n" +
                    "        \"type\": \"PropertySet\",\n" + "        \"values\": []\n" + "    }\n" + "]", new TypeReference<>()
                {
                } );

        final PropertyTree data = PropertyTreeJson.fromJson( list );

        final NodeStoreVersion nodeVersion = NodeStoreVersion.create()
            .nodeType( NodeType.DEFAULT_NODE_COLLECTION )
            .id( new NodeId() )
            .childOrder( ChildOrder.defaultOrder() )
            .data( data )
            .indexConfigDocument( PatternIndexConfigDocument.create().defaultConfig( IndexConfig.BY_TYPE ).build() )
            .build();

        final NodeVersionKey nodeVersionKey = executeInContext( () -> nodeDao.store( nodeVersion, createInternalContext() ) );
        final NodeStoreVersion returnedNodeVersion = executeInContext( () -> nodeDao.get( nodeVersionKey, createInternalContext() ) );

        assertEquals( returnedNodeVersion.id(), nodeVersion.id() );
        assertEquals( returnedNodeVersion.data(), nodeVersion.data() );
    }

    @Test
    void getVersions()
    {
        final PropertyTree data1 = new PropertyTree();
        data1.addString( "myName", "myValue1" );

        final NodeStoreVersion nodeVersion1 = NodeStoreVersion.create()
            .nodeType( NodeType.DEFAULT_NODE_COLLECTION )
            .id( new NodeId() )
            .childOrder( ChildOrder.defaultOrder() )
            .data( data1 )
            .indexConfigDocument( PatternIndexConfigDocument.create().defaultConfig( IndexConfig.BY_TYPE ).build() )
            .build();

        final NodeVersionKey nodeVersionKey1 = executeInContext( () -> nodeDao.store( nodeVersion1, createInternalContext() ) );

        final PropertyTree data2 = new PropertyTree();
        data2.addString( "myName", "myValue2" );

        final NodeStoreVersion nodeVersion2 = NodeStoreVersion.create()
            .nodeType( NodeType.DEFAULT_NODE_COLLECTION )
            .id( new NodeId() )
            .childOrder( ChildOrder.defaultOrder() )
            .data( data2 )
            .indexConfigDocument( PatternIndexConfigDocument.create().defaultConfig( IndexConfig.BY_TYPE ).build() )
            .build();

        final NodeVersionKey nodeVersionKey2 = executeInContext( () -> nodeDao.store( nodeVersion2, createInternalContext() ) );

        List<NodeStoreVersion> nodeVersions = new ArrayList<>();
        List.of( nodeVersionKey1, nodeVersionKey2 )
            .forEach(
                nodeVersionKey -> nodeVersions.add( executeInContext( () -> nodeDao.get( nodeVersionKey, createInternalContext() ) ) ) );

        assertEquals( 2, nodeVersions.size() );
        assertEquals( nodeVersion1.id(), nodeVersions.get( 0 ).id() );
        assertEquals( nodeVersion1.data(), nodeVersions.get( 0 ).data() );
        assertEquals( nodeVersion2.id(), nodeVersions.get( 1 ).id() );
        assertEquals( nodeVersion2.data(), nodeVersions.get( 1 ).data() );
    }

    @Test
    void getVersionCorrupted()
        throws Exception
    {
        final PropertyTree data = new PropertyTree();
        data.addString( "myName", "myValue" );

        final NodeStoreVersion nodeVersion = NodeStoreVersion.create()
            .nodeType( NodeType.DEFAULT_NODE_COLLECTION )
            .id( new NodeId() )
            .childOrder( ChildOrder.defaultOrder() )
            .data( data )
            .indexConfigDocument( PatternIndexConfigDocument.create().defaultConfig( IndexConfig.BY_TYPE ).build() )
            .build();

        final NodeVersionKey nodeVersionKey = executeInContext( () -> nodeDao.store( nodeVersion, createInternalContext() ) );

        final Segment segment = executeInContext( () -> createSegment( NODE_SEGMENT_LEVEL ) );
        final BlobRecord blob = BLOB_STORE.getRecord( segment, nodeVersionKey.getNodeBlobKey() );
        byte[] blobData = blob.getBytes().read();
        blobData = Arrays.copyOf( blobData, blobData.length / 2 );
        final MemoryBlobRecord corruptedBlob = new MemoryBlobRecord( blob.getKey(), ByteSource.wrap( blobData ) );
        BLOB_STORE.addRecord( segment, corruptedBlob );

        RuntimeException e =
            assertThrows( RuntimeException.class, () -> executeInContext( () -> nodeDao.get( nodeVersionKey, createInternalContext() ) ) );
        assertTrue( e.getMessage().startsWith( "Failed to load blob" ) );
    }

    @Test
    void avoidCachingVersionCorrupted()
        throws Exception
    {
        final PropertyTree data = new PropertyTree();
        data.addString( "myName", "myValue" );

        final NodeStoreVersion nodeVersion = NodeStoreVersion.create()
            .nodeType( NodeType.DEFAULT_NODE_COLLECTION )
            .id( new NodeId() )
            .childOrder( ChildOrder.defaultOrder() )
            .data( data )
            .indexConfigDocument( PatternIndexConfigDocument.create().defaultConfig( IndexConfig.BY_TYPE ).build() )
            .build();

        final NodeVersionKey nodeVersionKey = executeInContext( () -> nodeDao.store( nodeVersion, createInternalContext() ) );

        final Segment segment = executeInContext( () -> createSegment( NODE_SEGMENT_LEVEL ) );
        final BlobRecord blob = BLOB_STORE.getRecord( segment, nodeVersionKey.getNodeBlobKey() );
        final byte[] blobData = blob.getBytes().read();
        final byte[] blobDataTruncated = Arrays.copyOf( blobData, blobData.length / 2 );
        final MemoryBlobRecord corruptedBlob = new MemoryBlobRecord( blob.getKey(), ByteSource.wrap( blobDataTruncated ) );
        BLOB_STORE.addRecord( segment, corruptedBlob );

        RuntimeException e =
            assertThrows( RuntimeException.class, () -> executeInContext( () -> nodeDao.get( nodeVersionKey, createInternalContext() ) ) );
        assertTrue( e.getMessage().startsWith( "Failed to load blob" ) );

        // restore original blob in source blob store
        BLOB_STORE.addRecord( segment, blob );

        final NodeStoreVersion returnedNodeVersion = executeInContext( () -> nodeDao.get( nodeVersionKey, createInternalContext() ) );
        assertNotNull( returnedNodeVersion );
    }

    @Test
    void getVersionCached()
        throws Exception
    {
        final PropertyTree data = new PropertyTree();
        data.addString( "myName", "myCachedValue" );

        final NodeStoreVersion nodeVersion = NodeStoreVersion.create()
            .nodeType( NodeType.DEFAULT_NODE_COLLECTION )
            .id( new NodeId() )
            .childOrder( ChildOrder.defaultOrder() )
            .data( data )
            .indexConfigDocument( PatternIndexConfigDocument.create().defaultConfig( IndexConfig.BY_TYPE ).build() )
            .build();

        final NodeVersionKey nodeVersionKey = executeInContext( () -> nodeDao.store( nodeVersion, createInternalContext() ) );
        executeInContext( () -> nodeDao.get( nodeVersionKey, createInternalContext() ) );

        // corrupt the blob in the source blob store: further reads can only succeed from the cache
        corruptBlob( nodeVersionKey );

        final NodeStoreVersion returnedNodeVersion = executeInContext( () -> nodeDao.get( nodeVersionKey, createInternalContext() ) );
        assertEquals( nodeVersion.data(), returnedNodeVersion.data() );
    }

    @Test
    void getVersionWithManyPropertiesCached()
        throws Exception
    {
        this.nodeDao = new NodeVersionServiceImpl( BLOB_STORE, new RepoConfiguration( Map.of( "cache.capacity", "10kb" ) ) );

        final PropertyTree data = new PropertyTree();
        for ( int i = 0; i < 50; i++ )
        {
            data.addString( "manyProperties" + i, "value" + i );
        }

        final NodeStoreVersion nodeVersion = NodeStoreVersion.create()
            .nodeType( NodeType.DEFAULT_NODE_COLLECTION )
            .id( new NodeId() )
            .childOrder( ChildOrder.defaultOrder() )
            .data( data )
            .indexConfigDocument( PatternIndexConfigDocument.create().defaultConfig( IndexConfig.BY_TYPE ).build() )
            .build();

        final NodeVersionKey nodeVersionKey = executeInContext( () -> nodeDao.store( nodeVersion, createInternalContext() ) );
        executeInContext( () -> nodeDao.get( nodeVersionKey, createInternalContext() ) );

        corruptBlob( nodeVersionKey );

        final NodeStoreVersion returnedNodeVersion = executeInContext( () -> nodeDao.get( nodeVersionKey, createInternalContext() ) );
        assertEquals( nodeVersion.data(), returnedNodeVersion.data() );
    }

    @Test
    void getVersionTooHeavyToCache()
        throws Exception
    {
        this.nodeDao = new NodeVersionServiceImpl( BLOB_STORE, new RepoConfiguration( Map.of( "cache.capacity", "1kb" ) ) );

        final PropertyTree data = new PropertyTree();
        // heavier than the whole cache capacity, so it can never be retained
        data.addString( "myName", "myTooHeavyValue".repeat( 200 ) );

        final NodeStoreVersion nodeVersion = NodeStoreVersion.create()
            .nodeType( NodeType.DEFAULT_NODE_COLLECTION )
            .id( new NodeId() )
            .childOrder( ChildOrder.defaultOrder() )
            .data( data )
            .indexConfigDocument( PatternIndexConfigDocument.create().defaultConfig( IndexConfig.BY_TYPE ).build() )
            .build();

        final NodeVersionKey nodeVersionKey = executeInContext( () -> nodeDao.store( nodeVersion, createInternalContext() ) );

        // too heavy entries are still returned, just not cached
        final NodeStoreVersion returnedNodeVersion = executeInContext( () -> nodeDao.get( nodeVersionKey, createInternalContext() ) );
        assertEquals( nodeVersion.data(), returnedNodeVersion.data() );

        // corrupt the blob in the source blob store: the second read must hit the blob store again and fail
        corruptBlob( nodeVersionKey );

        RuntimeException e =
            assertThrows( RuntimeException.class, () -> executeInContext( () -> nodeDao.get( nodeVersionKey, createInternalContext() ) ) );
        assertTrue( e.getMessage().startsWith( "Failed to load blob" ) );
    }

    @Test
    void getVersionMissingBlob()
    {
        final NodeVersionKey nodeVersionKey = NodeVersionKey.create()
            .nodeBlobKey( BlobKey.from( "missingnode" ) )
            .indexConfigBlobKey( BlobKey.from( "missingindexconfig" ) )
            .accessControlBlobKey( BlobKey.from( "missingaccesscontrol" ) )
            .build();

        final IllegalStateException e = assertThrows( IllegalStateException.class, () -> executeInContext(
            () -> nodeDao.get( nodeVersionKey, createInternalContext() ) ) );
        assertTrue( e.getMessage().startsWith( "Blob record not found" ) );
    }

    private void corruptBlob( final NodeVersionKey nodeVersionKey )
        throws Exception
    {
        final Segment segment = executeInContext( () -> createSegment( NODE_SEGMENT_LEVEL ) );
        final BlobRecord blob = BLOB_STORE.getRecord( segment, nodeVersionKey.getNodeBlobKey() );
        final byte[] blobData = blob.getBytes().read();
        final byte[] blobDataTruncated = Arrays.copyOf( blobData, blobData.length / 2 );
        BLOB_STORE.addRecord( segment, new MemoryBlobRecord( blob.getKey(), ByteSource.wrap( blobDataTruncated ) ) );
    }

    protected Segment createSegment( SegmentLevel blobTypeLevel )
    {
        final RepositoryId repositoryId = ContextAccessor.current().getRepositoryId();
        return RepositorySegmentUtils.toSegment( repositoryId, blobTypeLevel );
    }

    protected InternalContext createInternalContext()
    {
        return InternalContext.from( ContextAccessor.current() );
    }

    private <T> T executeInContext( final Callable<T> runnable )
    {
        return ContextBuilder.from( ContextAccessor.current() )
            .repositoryId( RepositoryId.from( "com.enonic.cms.myproject" ) )
            .branch( ContentConstants.BRANCH_DRAFT )
            .build()
            .callWith( runnable );
    }
}
