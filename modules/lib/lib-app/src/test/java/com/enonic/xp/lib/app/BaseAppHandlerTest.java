package com.enonic.xp.lib.app;

import java.nio.charset.StandardCharsets;

import org.mockito.Mockito;

import com.google.common.io.ByteSource;

import com.enonic.xp.app.ApplicationDescriptorService;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.resource.DynamicSchemaService;
import com.enonic.xp.testing.ScriptTestSupport;

public abstract class BaseAppHandlerTest
    extends ScriptTestSupport
{
    protected ApplicationService applicationService;

    protected ApplicationDescriptorService applicationDescriptorService;

    protected DynamicSchemaService dynamicSchemaService;

    @Override
    public void initialize()
        throws Exception
    {
        super.initialize();

        this.applicationService = Mockito.mock( ApplicationService.class );
        this.applicationDescriptorService = Mockito.mock( ApplicationDescriptorService.class );
        this.dynamicSchemaService = Mockito.mock( DynamicSchemaService.class );

        addService( ApplicationService.class, this.applicationService );
        addService( ApplicationDescriptorService.class, this.applicationDescriptorService );
        addService( DynamicSchemaService.class, this.dynamicSchemaService );
    }

    public ByteSource createByteSource( final String value )
    {
        return ByteSource.wrap( value.getBytes( StandardCharsets.UTF_8 ) );
    }
}
