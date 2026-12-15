package com.enonic.xp.core.impl.app;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.google.common.io.ByteSource;
import com.google.common.io.ByteStreams;

import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.node.BinaryAttachment;
import com.enonic.xp.node.BinaryAttachments;
import com.enonic.xp.node.CreateNodeParams;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.util.BinaryReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ApplicationNodeTransformerTest
    extends BundleBasedTest
{
    @Test
    void binary_reference_added()
        throws Exception
    {
        final AppInfo app = new AppInfo();
        app.name = "myApp";
        app.version = "1.0.0";
        app.maxSystemVersion = "1.0.0";
        app.minSystemVersion = "1.0.0.";
        app.title = "displayName";

        final ByteSource appSource = ByteSource.wrap( ByteStreams.toByteArray( newBundle( "myBundle", true ).build() ) );

        final Instant installed = Instant.parse( "2025-03-01T10:00:00Z" );
        final CreateNodeParams createNodeParams = ApplicationNodeTransformer.toCreateNodeParams( app, appSource, installed );

        final PropertyTree data = createNodeParams.getData();
        assertEquals( installed, data.getInstant( ApplicationPropertyNames.INSTALLED_TIME ) );
        assertEquals( installed, data.getInstant( ApplicationPropertyNames.MODIFIED_TIME ) );

        final BinaryReference binaryReference = data.getBinaryReference( ApplicationNodeTransformer.APPLICATION_BINARY_REF );

        assertNotNull( binaryReference );

        final BinaryAttachment binaryAttachment = createNodeParams.getBinaryAttachments().get( binaryReference );

        assertEquals( appSource, binaryAttachment.getByteSource() );
    }


    @Test
    void app_binary_updated()
        throws Exception
    {
        final PropertyTree data = new PropertyTree();
        final BinaryReference appReference = BinaryReference.from( ApplicationNodeTransformer.APPLICATION_BINARY_REF );
        data.addBinaryReference( ApplicationNodeTransformer.APPLICATION_BINARY_REF, appReference );

        final AppInfo app = new AppInfo();
         app.name = "myApp";
         app.version = "1.0.0";
         app.maxSystemVersion = "1.0.0";
         app.minSystemVersion = "1.0.0.";
         app.title = "displayName";

        final ByteSource updatedSource = ByteSource.wrap( ByteStreams.toByteArray( newBundle( "myBundleUpdated", true ).build() ) );
        final UpdateNodeParams updateNodeParams = ApplicationNodeTransformer.toUpdateNodeParams( app, updatedSource, Instant.now() );

        final BinaryAttachments binaryAttachments = updateNodeParams.getBinaryAttachments();

        assertEquals( updatedSource, binaryAttachments.get( appReference ).getByteSource() );
    }
}
