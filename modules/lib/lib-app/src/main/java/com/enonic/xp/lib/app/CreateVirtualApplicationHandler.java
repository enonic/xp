package com.enonic.xp.lib.app;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.app.CreateVirtualApplicationParams;
import com.enonic.xp.lib.app.mapper.ApplicationMapper;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class CreateVirtualApplicationHandler
    implements ScriptBean
{
    private String key;

    private BeanContext beanContext;

    public void setKey( final String key )
    {
        this.key = key;
    }

    public ApplicationMapper execute()
    {
        final ApplicationKey key = ApplicationKey.from( this.key );

        final CreateVirtualApplicationParams params = CreateVirtualApplicationParams.create().key( key ).build();

        final var application = beanContext.withService( ApplicationService.class, service -> service.createVirtualApplication( params ) );
        return new ApplicationMapper( application );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
