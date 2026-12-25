package com.enonic.xp.lib.sse;

import java.util.UUID;
import java.util.function.Consumer;

import com.enonic.xp.portal.sse.SseManager;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.web.sse.SseMessage;

public final class SseManagerBean
    implements ScriptBean
{
    private BeanContext beanContext;

    public void send( final String clientId, final String id, final String event, final String data, final String comment )
    {
        withManager( manager -> manager.send( UUID.fromString( clientId ), buildMessage( id, event, data, comment ) ) );
    }

    public void sendToGroup( final String group, final String id, final String event, final String data, final String comment )
    {
        withManager( manager -> manager.sendToGroup( group, buildMessage( id, event, data, comment ) ) );
    }

    private static SseMessage buildMessage( final String id, final String event, final String data, final String comment )
    {
        final SseMessage.Builder builder = SseMessage.create();
        if ( id != null )
        {
            builder.id( id );
        }
        if ( event != null )
        {
            builder.event( event );
        }
        if ( data != null )
        {
            builder.data( data );
        }
        if ( comment != null )
        {
            builder.comment( comment );
        }
        return builder.build();
    }

    public void close( final String clientId )
    {
        withManager( manager -> manager.close( UUID.fromString( clientId ) ) );
    }

    public void addToGroup( final String group, final String clientId )
    {
        withManager( manager -> manager.addToGroup( group, UUID.fromString( clientId ) ) );
    }

    public void removeFromGroup( final String group, final String clientId )
    {
        withManager( manager -> manager.removeFromGroup( group, UUID.fromString( clientId ) ) );
    }

    public int getGroupSize( final String group )
    {
        return beanContext.withService( SseManager.class, manager -> manager.getGroupSize( group ) );
    }

    public boolean isOpen( final String clientId )
    {
        return beanContext.withService( SseManager.class, manager -> manager.isOpen( UUID.fromString( clientId ) ) );
    }

    private void withManager( final Consumer<SseManager> action )
    {
        beanContext.withService( SseManager.class, manager -> {
            action.accept( manager );
            return null;
        } );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
