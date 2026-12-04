package com.enonic.xp.core.impl.image;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

import com.google.common.base.Preconditions;
import com.google.common.io.ByteSink;
import com.google.common.io.ByteSource;
import com.google.common.io.MoreFiles;

public class ImmutableFilesHelper
{
    // One lock per file: only requests for the same file wait for each other
    private static final ConcurrentMap<Path, FileLock> FILE_LOCKS = new ConcurrentHashMap<>();

    public static ByteSource computeIfAbsent( Path path, Function<ByteSink, Boolean> consumer )
        throws IOException
    {
        Preconditions.checkNotNull( path, "path is required" );
        Preconditions.checkNotNull( consumer, "consumer is required" );

        final FileLock lock = FILE_LOCKS.compute( path, ( key, existing ) -> {
            final FileLock fileLock = existing != null ? existing : new FileLock();
            fileLock.users++;
            return fileLock;
        } );
        lock.lock();

        try
        {
            if ( !Files.exists( path ) )
            {
                Files.createDirectories( path.getParent() );

                Boolean written = false;
                try
                {
                    written = consumer.apply( MoreFiles.asByteSink( path ) );
                    if ( !Boolean.TRUE.equals( written ) )
                    {
                        return null;
                    }
                }
                catch ( UncheckedIOException e )
                {
                    throw e.getCause();
                }
                finally
                {
                    if ( !Boolean.TRUE.equals( written ) )
                    {
                        Files.deleteIfExists( path );
                    }
                }
            }
        }
        finally
        {
            lock.unlock();
            FILE_LOCKS.computeIfPresent( path, ( key, fileLock ) -> --fileLock.users == 0 ? null : fileLock );
        }

        return MoreFiles.asByteSource( path );
    }

    static int lockCount()
    {
        return FILE_LOCKS.size();
    }

    private static final class FileLock
        extends ReentrantLock
    {
        // guarded by FILE_LOCKS map compute
        int users;
    }
}
