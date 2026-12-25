package com.enonic.xp.lib.schema;

import java.util.List;
import java.util.stream.Collectors;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.lib.schema.mapper.SchemaConverter;
import com.enonic.xp.lib.schema.mapper.SchemaMapper;
import com.enonic.xp.resource.DynamicContentSchemaType;
import com.enonic.xp.resource.DynamicSchemaService;
import com.enonic.xp.resource.ListDynamicContentSchemasParams;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public final class ListDynamicSchemasHandler
    implements ScriptBean
{
    private String application;

    private String type;

    private BeanContext beanContext;

    public void setApplication( final String application )
    {
        this.application = application;
    }

    public void setType( final String type )
    {
        this.type = type;
    }

    public List<SchemaMapper> execute()
    {
        final ListDynamicContentSchemasParams params = ListDynamicContentSchemasParams.create()
            .applicationKey( ApplicationKey.from( application ) )
            .type( DynamicContentSchemaType.valueOf( type ) )
            .build();

        return beanContext.withService( DynamicSchemaService.class, service -> service.listContentSchemas( params ) )
            .stream()
            .map( SchemaConverter::convert )
            .collect( Collectors.toList() );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
