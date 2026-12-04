package com.enonic.xp.core.impl.image;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import com.google.common.io.ByteSink;
import com.google.common.io.ByteSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ImmutableFilesHelperTest
{
    @TempDir
    public Path temporaryFolder;

    private int supplierCall;


    @Test
    public void test_computeIfAbsent()
        throws Exception
    {
        supplierCall = 0;

        final byte[] bytes = new byte[]{2, 3, 5, 7, 13};
        final ByteSource source = ByteSource.wrap( bytes );
        Path path = temporaryFolder.resolve( "file.txt" );

        Function<ByteSink, Boolean> consumer = sink -> {
            supplierCall++;
            try
            {
                sink.write( bytes );
            }
            catch ( IOException e )
            {
                throw new UncheckedIOException( e );
            }
            return true;
        };

        ByteSource byteSource = ImmutableFilesHelper.computeIfAbsent( path, consumer );
        assertEquals( 1, supplierCall );
        assertTrue( source.contentEquals( byteSource ) );

        byteSource = ImmutableFilesHelper.computeIfAbsent( path, consumer );
        assertEquals( 1, supplierCall );
        assertTrue( source.contentEquals( byteSource ) );
    }

    @Test
    public void test_incorrect_computeIfAbsent()
        throws Exception
    {
        Path path = temporaryFolder.resolve( "unknown_file.txt" );
        Function<ByteSink, Boolean> consumer = sink -> false;

        ByteSource byteSource = ImmutableFilesHelper.computeIfAbsent( path, consumer );
        assertNull( byteSource );
        assertEquals( 0, ImmutableFilesHelper.lockCount() );
    }

    @Test
    @Timeout(10)
    void differentFilesDoNotBlockEachOther()
        throws Exception
    {
        final Path slowPath = temporaryFolder.resolve( "slow.txt" );
        final Path fastPath = temporaryFolder.resolve( "fast.txt" );

        final CountDownLatch slowStarted = new CountDownLatch( 1 );
        final CountDownLatch slowCanFinish = new CountDownLatch( 1 );

        final ExecutorService executor = Executors.newSingleThreadExecutor();
        try
        {
            final Future<ByteSource> slow = executor.submit( () -> ImmutableFilesHelper.computeIfAbsent( slowPath, sink -> {
                slowStarted.countDown();
                try
                {
                    slowCanFinish.await();
                    sink.write( new byte[]{1} );
                }
                catch ( InterruptedException e )
                {
                    Thread.currentThread().interrupt();
                    return false;
                }
                catch ( IOException e )
                {
                    throw new UncheckedIOException( e );
                }
                return true;
            } ) );
            slowStarted.await();

            // slow file is locked while being computed, another file is not blocked by it
            final ByteSource fast = ImmutableFilesHelper.computeIfAbsent( fastPath, sink -> {
                try
                {
                    sink.write( new byte[]{2} );
                }
                catch ( IOException e )
                {
                    throw new UncheckedIOException( e );
                }
                return true;
            } );
            assertTrue( fast.contentEquals( ByteSource.wrap( new byte[]{2} ) ) );

            slowCanFinish.countDown();
            assertTrue( slow.get( 5, TimeUnit.SECONDS ).contentEquals( ByteSource.wrap( new byte[]{1} ) ) );
            assertEquals( 0, ImmutableFilesHelper.lockCount() );
        }
        finally
        {
            executor.shutdownNow();
        }
    }
}
