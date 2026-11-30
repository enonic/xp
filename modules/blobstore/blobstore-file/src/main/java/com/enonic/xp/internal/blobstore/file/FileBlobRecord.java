package com.enonic.xp.internal.blobstore.file;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.google.common.base.Optional;
import com.google.common.io.ByteSource;
import com.google.common.io.CharSource;
import com.google.common.io.MoreFiles;

import com.enonic.xp.blob.BlobKey;
import com.enonic.xp.blob.BlobRecord;

import static java.util.Objects.requireNonNull;

@NullMarked
final class FileBlobRecord
    extends ByteSource
    implements BlobRecord
{
    private final BlobKey key;

    private final Path file;

    FileBlobRecord( final BlobKey key, final Path file )
    {
        this.key = requireNonNull( key );
        this.file = requireNonNull( file );
    }

    @Override
    public BlobKey getKey()
    {
        return key;
    }

    @Override
    public long getLength()
    {
        try
        {
            return Files.size( this.file );
        }
        catch ( IOException e )
        {
            throw new UncheckedIOException( e );
        }
    }

    @Override
    public ByteSource getBytes()
    {
        return this;
    }

    @Override
    public InputStream openStream()
        throws IOException
    {
        return Files.newInputStream( file );
    }

    @Override
    public Optional<Long> sizeIfKnown()
    {
        return MoreFiles.asByteSource( file ).sizeIfKnown();
    }

    @Override
    public long size()
        throws IOException
    {
        return MoreFiles.asByteSource( file ).size();
    }

    @Override
    public byte[] read()
        throws IOException
    {
        return MoreFiles.asByteSource( file ).read();
    }

    @Override
    public CharSource asCharSource( final Charset charset )
    {
        return MoreFiles.asCharSource( file, charset );
    }

    @Override
    public long lastModified()
    {
        try
        {
            return Files.getLastModifiedTime( this.file ).toMillis();
        }
        catch ( IOException e )
        {
            return 0;
        }
    }

    @Override
    public boolean equals( final @Nullable Object o )
    {
        return this == o || o instanceof FileBlobRecord that && key.equals( that.key ) && file.equals( that.file );
    }

    @Override
    public int hashCode()
    {
        return 31 * key.hashCode() + file.hashCode();
    }
}
