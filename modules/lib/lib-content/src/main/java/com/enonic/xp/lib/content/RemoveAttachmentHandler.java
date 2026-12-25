package com.enonic.xp.lib.content;

import java.util.Arrays;

import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentId;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.content.ContentService;
import com.enonic.xp.content.UpdateContentParams;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.util.BinaryReference;
import com.enonic.xp.util.BinaryReferences;

public final class RemoveAttachmentHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private String key;

    private String[] names;

    public void execute()
    {
        beanContext.withService( ContentService.class, this::doExecute );
    }

    private Content doExecute( final ContentService contentService )
    {
        UpdateContentParams updateContent = new UpdateContentParams();
        if ( !this.key.startsWith( "/" ) )
        {
            updateContent.contentId( ContentId.from( this.key ) );
        }
        else
        {
            final Content contentByPath = contentService.getByPath( ContentPath.from( key ) );
            updateContent.contentId( contentByPath.getId() );
        }

        BinaryReferences binaryRefs = Arrays.stream( this.names ).map( BinaryReference::from ).collect( BinaryReferences.collector() );
        updateContent.removeAttachments( binaryRefs );
        return contentService.update( updateContent );
    }

    public void setKey( final String key )
    {
        this.key = key;
    }

    public void setName( final String[] names )
    {
        this.names = names;
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }

}
