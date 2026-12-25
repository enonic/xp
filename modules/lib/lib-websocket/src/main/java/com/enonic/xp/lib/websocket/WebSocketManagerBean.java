package com.enonic.xp.lib.websocket;

import com.enonic.xp.portal.websocket.WebSocketManager;

public final class WebSocketManagerBean
    extends AbstractWebSocketBean
{
    public void addToGroup( final String group, final String id )
    {
        withManager( manager -> manager.addToGroup( group, id ) );
    }

    public void removeFromGroup( final String group, final String id )
    {
        withManager( manager -> manager.removeFromGroup( group, id ) );
    }

    public void sendToGroup( final String group, final String message )
    {
        withManager( manager -> manager.sendToGroup( group, message ) );
    }

    public int getGroupSize( final String group )
    {
        return beanContext.withService( WebSocketManager.class, manager -> manager.getGroupSize( group ) );
    }

    public void send( final String id, final String message )
    {
        withManager( manager -> manager.send( id, message ) );
    }
}
