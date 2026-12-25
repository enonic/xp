package com.enonic.xp.lib.websocket;

import java.util.function.Consumer;

import com.enonic.xp.portal.websocket.WebSocketManager;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public abstract class AbstractWebSocketBean
    implements ScriptBean
{
    protected BeanContext beanContext;

    protected void withManager( final Consumer<WebSocketManager> action )
    {
        beanContext.withService( WebSocketManager.class, manager -> {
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
