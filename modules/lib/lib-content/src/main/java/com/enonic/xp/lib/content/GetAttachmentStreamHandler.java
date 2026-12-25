package com.enonic.xp.lib.content;

import com.google.common.io.ByteSource;

import com.enonic.xp.attachment.Attachment;
import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentId;
import com.enonic.xp.content.ContentNotFoundException;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.content.ContentService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class GetAttachmentStreamHandler
    implements ScriptBean

{
    private BeanContext beanContext;

    private String key;

    private String name;

    public ByteSource getStream()
    {
        return beanContext.withService( ContentService.class, this::getAttachment );
    }

    private ByteSource getAttachment( final ContentService contentService )
    {
        try
        {
            final Content content = this.key.startsWith( "/" )
                ? contentService.getByPath( ContentPath.from( key ) )
                : contentService.getById( ContentId.from( key ) );

            final Attachment attachment = content.getAttachments().byName( name );
            if ( attachment == null )
            {
                return null;
            }
            return contentService.getBinary( content.getId(), attachment.getBinaryReference() );
        }
        catch ( final ContentNotFoundException e )
        {
            return null;
        }
    }

    public void setKey( final String key )
    {
        this.key = key;
    }

    public void setName( final String name )
    {
        this.name = name;
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }

}
