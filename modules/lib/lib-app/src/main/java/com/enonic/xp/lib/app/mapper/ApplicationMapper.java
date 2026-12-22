package com.enonic.xp.lib.app.mapper;

import com.enonic.xp.app.Application;
import com.enonic.xp.script.serializer.MapGenerator;
import com.enonic.xp.script.serializer.MapSerializable;

public class ApplicationMapper
    implements MapSerializable
{
    private final Application application;

    private final boolean schemaWritable;

    public ApplicationMapper( final Application application, final boolean schemaWritable )
    {
        this.application = application;
        this.schemaWritable = schemaWritable;
    }

    @Override
    public void serialize( final MapGenerator gen )
    {
        gen.value( "key", application.getKey() );
        gen.value( "version", application.getVersion() );
        gen.value( "systemVersion", application.getSystemVersion() );
        gen.value( "minSystemVersion", application.getMinSystemVersion() );
        gen.value( "maxSystemVersion", application.getMaxSystemVersion() );
        gen.value( "installedTime", application.getInstalledTime() );
        gen.value( "modifiedTime", application.getModifiedTime() );
        gen.value( "started", application.isStarted() );
        gen.value( "system", application.isSystem() );
        gen.value( "codeless", application.isCodeless() );
        gen.value( "onThisNode", application.isOnThisNode() );
        gen.value( "schemaWritable", schemaWritable );
    }
}
