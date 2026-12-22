package com.enonic.xp.lib.app;

import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.lib.app.mapper.ApplicationMapper;
import com.enonic.xp.resource.DynamicSchemaService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class ListApplicationsHandler
    implements ScriptBean
{
    private Supplier<ApplicationService> applicationServiceSupplier;

    private Supplier<DynamicSchemaService> dynamicSchemaServiceSupplier;

    public List<ApplicationMapper> execute()
    {
        final DynamicSchemaService dynamicSchemaService = dynamicSchemaServiceSupplier.get();
        return applicationServiceSupplier.get()
            .list()
            .stream()
            .map( application -> map( application, dynamicSchemaService ) )
            .collect( Collectors.toList() );
    }

    private static ApplicationMapper map( final Application application, final DynamicSchemaService dynamicSchemaService )
    {
        return new ApplicationMapper( application, dynamicSchemaService.isSchemaWritable( application.getKey() ) );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        applicationServiceSupplier = context.getService( ApplicationService.class );
        dynamicSchemaServiceSupplier = context.getService( DynamicSchemaService.class );
    }
}
