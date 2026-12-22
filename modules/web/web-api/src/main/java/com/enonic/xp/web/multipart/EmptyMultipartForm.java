package com.enonic.xp.web.multipart;

import java.util.Collections;
import java.util.Iterator;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * A {@link MultipartForm} that contains no items.
 */
@NullMarked
final class EmptyMultipartForm
    implements MultipartForm
{
    static final EmptyMultipartForm INSTANCE = new EmptyMultipartForm();

    private EmptyMultipartForm()
    {
    }

    @Override
    public boolean isEmpty()
    {
        return true;
    }

    @Override
    public int getSize()
    {
        return 0;
    }

    @Override
    public @Nullable MultipartItem get( final String name )
    {
        return null;
    }

    @Override
    public @Nullable MultipartItem get( final String name, final int index )
    {
        return null;
    }

    @Override
    public @Nullable String getAsString( final String name )
    {
        return null;
    }

    @Override
    @Deprecated
    public void delete()
    {
    }

    @Override
    public Iterator<MultipartItem> iterator()
    {
        return Collections.emptyIterator();
    }
}
