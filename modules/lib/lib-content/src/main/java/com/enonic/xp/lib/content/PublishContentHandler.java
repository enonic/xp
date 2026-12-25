package com.enonic.xp.lib.content;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentConstants;
import com.enonic.xp.content.ContentId;
import com.enonic.xp.content.ContentIds;
import com.enonic.xp.content.ContentNotFoundException;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.content.ContentService;
import com.enonic.xp.content.PublishContentResult;
import com.enonic.xp.content.PushContentParams;
import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.lib.content.mapper.PublishContentResultMapper;
import com.enonic.xp.script.ScriptValue;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class PublishContentHandler
    implements ScriptBean
{
    private String[] keys;

    private Map<String, Object> contentPublishInfo;

    private String[] excludeDescendantsOf;

    private Boolean includeDependencies;

    private BeanContext beanContext;

    private String message;

    public PublishContentResultMapper execute()
    {
        final Context context = ContextBuilder.from( ContextAccessor.current() ).branch( ContentConstants.BRANCH_DRAFT ).build();

        return context.callWith( () -> beanContext.withService( ContentService.class, this::publishContent ) );
    }

    private PublishContentResultMapper publishContent( final ContentService contentService )
    {
        final List<ContentPath> contentNotFound = new ArrayList<>();
        final ContentIds.Builder contentIds = ContentIds.create();

        for ( final String key : this.keys )
        {
            if ( key.startsWith( "/" ) )
            {
                final ContentPath path = ContentPath.from( key );
                final Content content = getByPath( contentService, path );
                if ( content != null )
                {
                    contentIds.add( content.getId() );
                }
                else
                {
                    contentNotFound.add( path );
                }
            }
            else
            {
                contentIds.add( ContentId.from( key ) );
            }
        }

        final ContentIds idsToPublish = contentIds.build();

        if ( idsToPublish.isEmpty() )
        {
            return new PublishContentResultMapper( PublishContentResult.create().build(), contentNotFound );
        }

        final PushContentParams.Builder builder = PushContentParams.create().contentIds( idsToPublish );

        if ( this.contentPublishInfo != null )
        {
            final Object from = this.contentPublishInfo.get( "from" );
            final Object to = this.contentPublishInfo.get( "to" );
            builder.publishFrom( from == null ? null : Instant.parse( (String) from ) );
            builder.publishTo( to == null ? null : Instant.parse( (String) to ) );
        }
        if ( this.excludeDescendantsOf != null )
        {
            builder.excludeDescendantsOf( ContentIds.from( this.excludeDescendantsOf ) );
        }
        if ( this.includeDependencies != null )
        {
            builder.includeDependencies( includeDependencies );
        }
        builder.message( message );

        return new PublishContentResultMapper( contentService.publish( builder.build() ), contentNotFound );
    }

    private Content getByPath( final ContentService contentService, final ContentPath contentPath )
    {
        try
        {
            return contentService.getByPath( contentPath );
        }
        catch ( ContentNotFoundException e )
        {
            return null;
        }
    }

    public void setKeys( final String[] keys )
    {
        this.keys = keys;
    }

    public void setExcludeDescendantsOf( final String[] excludeDescendantsOf )
    {
        this.excludeDescendantsOf = excludeDescendantsOf;
    }

    public void setIncludeDependencies( final Boolean includeDependencies )
    {
        this.includeDependencies = includeDependencies;
    }

    public void setContentPublishInfo( final ScriptValue contentPublishInfo )
    {
        this.contentPublishInfo = contentPublishInfo != null ? contentPublishInfo.getMap() : null;
    }

    public void setMessage( final String message )
    {
        this.message = message;
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
