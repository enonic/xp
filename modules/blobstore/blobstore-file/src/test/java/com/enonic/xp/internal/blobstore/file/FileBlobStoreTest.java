package com.enonic.xp.internal.blobstore.file;

import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.common.io.ByteSource;
import com.google.common.io.MoreFiles;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.blob.BlobRecord;
import com.enonic.xp.blob.BlobStoreException;
import com.enonic.xp.blob.Segment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class FileBlobStoreTest
{
    @TempDir
    public Path temporaryFolder;


    private FileBlobStore blobStore;

    private final Segment segment = Segment.from( "test", "blob" );

    @BeforeEach
    void setup()
    {
        this.blobStore = new FileBlobStore( this.temporaryFolder );
    }

    @Test
    void getRecord()
    {
        final BlobKey key = createRecord( "hello" ).getKey();
        final BlobRecord record = this.blobStore.getRecord( this.segment, key );
        assertNotNull( record );
    }

    @Test
    void getRecord_notFound()
    {
        final BlobRecord record = this.blobStore.getRecord( this.segment, BlobKey.from( "aaf4c61ddcc5e8a2dabede0f3b482cd9aea9434d" ) );
        assertNull( record );
    }

    @Test
    void addRecord()
        throws Exception
    {
        final BlobRecord record = this.blobStore.addRecord( this.segment, ByteSource.wrap( "hello".getBytes() ) );
        assertNotNull( record );
        assertNotNull( record.getKey() );
        assertEquals( "sha256:2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", record.getKey().toString() );
        assertEquals( 5, record.getLength() );
        assertEquals( "hello", new String( record.getBytes().read() ) );
    }

    @Test
    void reuse_existing_file_blob_without_reading()
        throws Exception
    {
        final BlobRecord original = createRecord( "hello" );
        final ByteSource source = spy( original.getBytes() );

        final BlobRecord added = assertDoesNotThrow( () -> blobStore.addRecord( segment, source ) );

        assertEquals( original.getKey(), added.getKey() );
        assertEquals( "hello", new String( added.getBytes().read() ) );
        verify( source, never() ).openStream();
    }

    @Test
    void copy_file_blob_to_another_segment_without_hashing()
        throws Exception
    {
        final BlobRecord original = createRecord( "hello" );
        final ByteSource source = spy( original.getBytes() );
        final Segment targetSegment = Segment.from( "other", "blob" );

        final BlobRecord added = blobStore.addRecord( targetSegment, source );

        assertEquals( original.getKey(), added.getKey() );
        assertEquals( "hello", new String( added.getBytes().read() ) );
        assertNotNull( blobStore.getRecord( targetSegment, original.getKey() ) );
        verify( source, times( 1 ) ).openStream();
    }

    @Test
    void hash_generic_file_source()
        throws Exception
    {
        final Path file = Files.writeString( temporaryFolder.resolve( "source" ), "hello" );
        final ByteSource source = spy( MoreFiles.asByteSource( file ) );

        final BlobRecord added = blobStore.addRecord( segment, source );

        assertEquals( "sha256:2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", added.getKey().toString() );
        assertEquals( "hello", new String( added.getBytes().read() ) );
        verify( source, times( 2 ) ).openStream();
    }

    @Test
    void copy_legacy_file_blob_preserves_key()
        throws Exception
    {
        final BlobKey legacyKey = BlobKey.from( "aaf4c61ddcc5e8a2dabede0f3b482cd9aea9434d" );
        final Path file = Files.writeString( temporaryFolder.resolve( "legacy" ), "hello" );
        final BlobRecord original = new FileBlobRecord( legacyKey, file );
        final BlobRecord legacy = blobStore.addRecord( segment, original );
        final ByteSource source = spy( legacy.getBytes() );
        final Segment targetSegment = Segment.from( "other", "blob" );

        final BlobRecord added = blobStore.addRecord( targetSegment, source );

        assertEquals( legacyKey, added.getKey() );
        assertEquals( "hello", new String( added.getBytes().read() ) );
        assertNotNull( blobStore.getRecord( targetSegment, legacyKey ) );
        verify( source, times( 1 ) ).openStream();
    }

    @Test
    void hash_legacy_file_blob_explicitly()
        throws Exception
    {
        final BlobKey legacyKey = BlobKey.from( "aaf4c61ddcc5e8a2dabede0f3b482cd9aea9434d" );
        final Path file = Files.writeString( temporaryFolder.resolve( "legacy" ), "hello" );
        final BlobRecord legacy = new FileBlobRecord( legacyKey, file );

        final BlobKey key = BlobKey.sha256( legacy.getBytes() );

        assertEquals( "sha256:2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", key.toString() );
    }

    @Test
    void hash_sliced_file_blob()
        throws Exception
    {
        final BlobRecord original = createRecord( "hello" );

        final BlobRecord added = blobStore.addRecord( segment, original.getBytes().slice( 1, 3 ) );

        assertEquals( BlobKey.sha256( ByteSource.wrap( "ell".getBytes() ) ), added.getKey() );
        assertEquals( "ell", new String( added.getBytes().read() ) );
    }

    @Test
    void hash_concatenated_file_blobs()
        throws Exception
    {
        final BlobRecord original = createRecord( "hello" );

        final BlobRecord added = blobStore.addRecord( segment, ByteSource.concat( original.getBytes(), original.getBytes() ) );

        assertEquals( BlobKey.sha256( ByteSource.wrap( "hellohello".getBytes() ) ), added.getKey() );
        assertEquals( "hellohello", new String( added.getBytes().read() ) );
    }

    @Test
    void missing_file_blob_cannot_be_copied()
    {
        final BlobRecord original = createRecord( "hello" );
        final ByteSource source = original.getBytes();
        final Segment targetSegment = Segment.from( "other", "blob" );
        blobStore.removeRecord( segment, original.getKey() );

        assertThatThrownBy( () -> blobStore.addRecord( targetSegment, source ) ).isInstanceOf( BlobStoreException.class )
            .hasRootCauseInstanceOf( NoSuchFileException.class );
        assertNull( blobStore.getRecord( targetSegment, original.getKey() ) );
    }

    @Test
    void removeRecord()
    {
        final BlobRecord createdRecord = createRecord( "bye" );
        final BlobRecord retrievedRecord = this.blobStore.getRecord( this.segment, createdRecord.getKey() );
        assertNotNull( retrievedRecord );
        assertEquals( createdRecord.getKey(), retrievedRecord.getKey() );

        this.blobStore.removeRecord( this.segment, createdRecord.getKey() );
        final BlobRecord removedRecord = this.blobStore.getRecord( this.segment, createdRecord.getKey() );
        assertNull( removedRecord );
    }

    @Test
    void list()
    {
        List<BlobRecord> stored = new ArrayList<>();
        stored.add( createRecord( "f1" ) );
        stored.add( createRecord( "f2" ) );
        stored.add( createRecord( "f3" ) );
        stored.add( createRecord( "f4" ) );
        stored.add( createRecord( "f5" ) );
        stored.add( createRecord( "f6" ) );
        stored.add( createRecord( "f7" ) );
        try (Stream<BlobRecord> stream = this.blobStore.list( this.segment ))
        {
            assertThat( stream ).containsAll( stored );
        }
    }

    @Test
    void listSegments()
    {
        final Segment secondSegment = Segment.from( "test", "blob2" );
        assertEquals( 0, blobStore.listSegments().count() );

        createRecord( "hello" ).getKey();
        assertEquals( 1, blobStore.listSegments().count() );
        assertEquals( segment, blobStore.listSegments().findFirst().get() );

        createRecord( secondSegment, "hello" ).getKey();
        assertEquals( 2, blobStore.listSegments().count() );
    }

    @Test
    void deleteSegment()
    {
        final Segment secondSegment = Segment.from( "test", "blob2" );
        createRecord( "hello" ).getKey();
        createRecord( secondSegment, "hello" ).getKey();
        blobStore.deleteSegment( secondSegment );
        assertEquals( 1, blobStore.listSegments().count() );
        assertEquals( segment, blobStore.listSegments().findFirst().get() );
    }

    private BlobRecord createRecord( final String str )
    {
        return createRecord( segment, str );
    }

    private BlobRecord createRecord( final Segment segment, final String str )
    {
        final ByteSource source = ByteSource.wrap( str.getBytes() );
        return this.blobStore.addRecord( segment, source );
    }
}
