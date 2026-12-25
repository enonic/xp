package com.enonic.xp.lib.app;

import java.util.Optional;

import com.enonic.xp.app.ApplicationDescriptorService;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.lib.app.mapper.ApplicationDescriptorMapper;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class GetApplicationDescriptorHandler
    implements ScriptBean
{
    private String key;

    private BeanContext beanContext;

    public ApplicationDescriptorMapper execute()
    {
        final var descriptor =
            beanContext.withService( ApplicationDescriptorService.class, service -> service.get( ApplicationKey.from( key ) ) );
        return Optional.ofNullable( descriptor ).map( ApplicationDescriptorMapper::new ).orElse( null );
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
