package com.enonic.xp.lib.content;

import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentId;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.content.ContentService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public abstract class BaseContextHandler
    implements ScriptBean
{
    protected BeanContext beanContext;

    public final Object execute()
    {
        return beanContext.withService( ContentService.class, this::doExecute );
    }

    protected abstract Object doExecute( ContentService contentService );

    protected ContentId getContentId( final ContentService contentService, final String key )
    {
        if ( key == null || key.isEmpty() )
        {
            throw new IllegalArgumentException( "Parameter 'key' is required" );
        }
        if ( key.startsWith( "/" ) )
        {
            // source is path
            final Content sourceContent = contentService.getByPath( ContentPath.from( key ) );
            return sourceContent.getId();
        }
        else
        {
            // source is key
            return ContentId.from( key );
        }
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
