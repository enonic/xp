package com.enonic.xp.lib.content;

import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentId;
import com.enonic.xp.content.ContentNotFoundException;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.content.ContentService;
import com.enonic.xp.content.DeleteContentParams;

public final class DeleteContentHandler
    extends BaseContextHandler
{
    private String key;

    @Override
    protected Object doExecute( final ContentService contentService )
    {
        if ( this.key.startsWith( "/" ) )
        {
            return deleteByPath( contentService, ContentPath.from( this.key ) );
        }
        else
        {
            return deleteById( contentService, ContentId.from( this.key ) );
        }
    }

    private boolean deleteById( final ContentService contentService, final ContentId id )
    {
        try
        {
            final Content content = contentService.getById( id );
            return deleteByPath( contentService, content.getPath() );
        }
        catch ( final ContentNotFoundException e )
        {
            return false;
        }
    }

    private boolean deleteByPath( final ContentService contentService, final ContentPath path )
    {
        final DeleteContentParams params = DeleteContentParams.create().
            contentPath( path ).
            build();
        return doDelete( contentService, params );
    }

    private boolean doDelete( final ContentService contentService, final DeleteContentParams params )
    {
        try
        {
            return contentService.delete( params ) != null;
        }
        catch ( final ContentNotFoundException e )
        {
            return false;
        }
    }

    public void setKey( final String key )
    {
        this.key = key;
    }
}
