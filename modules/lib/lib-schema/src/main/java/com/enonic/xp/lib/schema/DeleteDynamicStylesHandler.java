package com.enonic.xp.lib.schema;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.resource.DynamicSchemaService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public class DeleteDynamicStylesHandler
    implements ScriptBean
{
    private String application;

    private BeanContext beanContext;

    public void setApplication( final String application )
    {
        this.application = application;
    }

    public boolean execute()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( application );
        return beanContext.withService( DynamicSchemaService.class, service -> service.deleteStyles( applicationKey ) );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
