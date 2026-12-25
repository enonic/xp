package com.enonic.xp.lib.schema;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.lib.schema.mapper.CmsDescriptorMapper;
import com.enonic.xp.resource.DynamicSchemaResult;
import com.enonic.xp.resource.DynamicSchemaService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.site.CmsDescriptor;

public final class GetDynamicSiteHandler
    implements ScriptBean
{
    private String application;

    private BeanContext beanContext;

    public void setApplication( final String application )
    {
        this.application = application;
    }

    public CmsDescriptorMapper execute()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( application );
        final DynamicSchemaResult<CmsDescriptor> result =
            beanContext.withService( DynamicSchemaService.class, service -> service.getCmsDescriptor( applicationKey ) );
        return result != null ? new CmsDescriptorMapper( result.getSchema(), result.getResource() ) : null;
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
