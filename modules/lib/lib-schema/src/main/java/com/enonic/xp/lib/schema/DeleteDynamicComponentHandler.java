package com.enonic.xp.lib.schema;

import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.resource.DeleteDynamicComponentParams;
import com.enonic.xp.resource.DynamicComponentType;
import com.enonic.xp.resource.DynamicSchemaService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class DeleteDynamicComponentHandler
    implements ScriptBean
{
    private String key;

    private String type;

    private BeanContext beanContext;

    public void setKey( final String key )
    {
        this.key = key;
    }

    public void setType( final String type )
    {
        this.type = type;
    }

    public boolean execute()
    {
        final DynamicComponentType dynamicComponentType = DynamicComponentType.valueOf( type );
        final DescriptorKey descriptorKey = DescriptorKey.from( key );

        final DeleteDynamicComponentParams params =
            DeleteDynamicComponentParams.create().descriptorKey( descriptorKey ).type( dynamicComponentType ).build();

        return beanContext.withService( DynamicSchemaService.class, service -> service.deleteComponent( params ) );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
