package com.enonic.xp.internal.blobstore.file;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Path;

import org.jspecify.annotations.NullMarked;

import com.google.common.base.Optional;
import com.google.common.io.ByteSource;
import com.google.common.io.CharSource;
import com.google.common.io.MoreFiles;

import com.enonic.xp.blob.BlobKey;

import static java.util.Objects.requireNonNull;

@NullMarked
final class FileBlobByteSource
    extends ByteSource
{
    private final BlobKey key;

    private final ByteSource source;

    FileBlobByteSource( final BlobKey key, final Path file )
    {
        this.key = requireNonNull( key );
        this.source = MoreFiles.asByteSource( file );
    }

    BlobKey getKey()
    {
        return key;
    }

    @Override
    public InputStream openStream()
        throws IOException
    {
        return source.openStream();
    }

    @Override
    public Optional<Long> sizeIfKnown()
    {
        return source.sizeIfKnown();
    }

    @Override
    public long size()
        throws IOException
    {
        return source.size();
    }

    @Override
    public byte[] read()
        throws IOException
    {
        return source.read();
    }

    @Override
    public CharSource asCharSource( final Charset charset )
    {
        return source.asCharSource( charset );
    }

    @Override
    public String toString()
    {
        return source.toString();
    }
}
