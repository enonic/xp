package com.enonic.xp.lib.event;

import java.util.function.Consumer;

import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.script.event.ScriptEventListenerBuilder;
import com.enonic.xp.script.event.ScriptEventManager;

public final class EventListenerHelper
    implements ScriptBean
{
    private BeanContext beanContext;

    private ScriptEventListenerBuilder builder;

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
        this.builder = new ScriptEventListenerBuilder();
        this.builder.application( context.getApplicationKey() );
    }

    public void setType( final String pattern )
    {
        this.builder.typePattern( pattern );
    }

    public void setListener( final Consumer<Object> callback )
    {
        this.builder.listener( callback );
    }

    public void setLocalOnly( final boolean localOnly )
    {
        this.builder.localOnly( localOnly );
    }

    public void register()
    {
        beanContext.withService( ScriptEventManager.class, manager -> {
            manager.add( this.builder.build() );
            return null;
        } );
    }
}
