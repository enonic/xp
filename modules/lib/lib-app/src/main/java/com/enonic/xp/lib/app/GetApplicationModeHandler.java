package com.enonic.xp.lib.app;

import java.util.Locale;
import java.util.Optional;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class GetApplicationModeHandler
    implements ScriptBean
{
    private String key;

    private BeanContext beanContext;

    public String execute()
    {
        final var mode =
            beanContext.withService( ApplicationService.class, service -> service.getApplicationMode( ApplicationKey.from( key ) ) );
        return Optional.ofNullable( mode )
            .map( applicationMode -> applicationMode.toString().toLowerCase( Locale.ROOT ) )
            .orElse( null );
    }

    public void setKey( final String key )
    {
        this.key = key;
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
