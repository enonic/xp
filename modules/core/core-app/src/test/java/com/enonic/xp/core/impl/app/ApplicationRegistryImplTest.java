package com.enonic.xp.core.impl.app;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;

import com.enonic.xp.app.Application;
import com.enonic.xp.config.ConfigBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ApplicationRegistryImplTest
    extends BundleBasedTest
{
    private ApplicationRegistryImpl registry;

    @BeforeEach
    void setUp()
    {
        registry = new ApplicationRegistryImpl( getBundleContext(), new ApplicationListenerHub(), new ApplicationFactoryServiceMock() );
    }

    @Test
    void deactivate_unregisters_the_application_services_and_keeps_the_bundles()
        throws Exception
    {
        final Bundle bundle = deploy( "systemApp", newBundle( "systemApp", true ).setHeader( ApplicationManifestConstants.X_BUNDLE_TYPE,
                                                                                               "system" ) );
        bundle.start();
        registry.configure( bundle, ConfigBuilder.create().build() );
        assertThat( getBundleContext().getServiceReferences( Application.class, null ) ).hasSize( 1 );

        registry.deactivate();

        assertThat( getBundleContext().getServiceReferences( Application.class, null ) ).isEmpty();
        assertThat( registry.getAll() ).isEmpty();
        assertEquals( Bundle.ACTIVE, bundle.getState() );
    }
}
