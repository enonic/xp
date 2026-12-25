package com.enonic.xp.lib.app;

import java.util.Optional;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.lib.app.mapper.ApplicationMapper;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class GetApplicationHandler
    implements ScriptBean
{
    private String key;

    private BeanContext beanContext;

    public ApplicationMapper execute()
    {
        final var application =
            beanContext.withService( ApplicationService.class, service -> service.get( ApplicationKey.from( key ) ) );
        return Optional.ofNullable( application ).map( ApplicationMapper::new ).orElse( null );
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
