package com.enonic.xp.lib.app;

import java.util.function.Supplier;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.lib.app.mapper.ApplicationMapper;
import com.enonic.xp.resource.DynamicSchemaService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class GetApplicationHandler
    implements ScriptBean
{
    private String key;

    private Supplier<ApplicationService> applicationServiceSupplier;

    private Supplier<DynamicSchemaService> dynamicSchemaServiceSupplier;

    public ApplicationMapper execute()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( key );
        final Application application = applicationServiceSupplier.get().get( applicationKey );
        if ( application == null )
        {
            return null;
        }
        return new ApplicationMapper( application, dynamicSchemaServiceSupplier.get().isSchemaWritable( applicationKey ) );
    }

    public void setKey( final String key )
    {
        this.key = key;
    }


    @Override
    public void initialize( final BeanContext context )
    {
        applicationServiceSupplier = context.getService( ApplicationService.class );
        dynamicSchemaServiceSupplier = context.getService( DynamicSchemaService.class );
    }
}
