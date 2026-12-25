package com.enonic.xp.lib.content;

import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentId;
import com.enonic.xp.content.ContentNotFoundException;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.content.ContentService;
import com.enonic.xp.lib.content.mapper.AttachmentsMapper;

public final class GetAttachmentsHandler
    extends BaseContextHandler
{
    private String key;

    @Override
    protected Object doExecute( final ContentService contentService )
    {
        if ( this.key == null || this.key.isEmpty() )
        {
            throw new IllegalArgumentException( "Parameter 'key' is required" );
        }
        if ( this.key.startsWith( "/" ) )
        {
            return getByPath( contentService, ContentPath.from( this.key ) );
        }
        else
        {
            return getById( contentService, ContentId.from( this.key ) );
        }
    }

    private AttachmentsMapper getByPath( final ContentService contentService, final ContentPath key )
    {
        try
        {
            return convert( contentService.getByPath( key ) );
        }
        catch ( final ContentNotFoundException e )
        {
            return null;
        }
    }

    private AttachmentsMapper getById( final ContentService contentService, final ContentId key )
    {
        try
        {
            return convert( contentService.getById( key ) );
        }
        catch ( final ContentNotFoundException e )
        {
            return null;
        }
    }

    private AttachmentsMapper convert( final Content content )
    {
        return new AttachmentsMapper( content.getAttachments() );
    }

    public void setKey( final String key )
    {
        this.key = key;
    }
}
