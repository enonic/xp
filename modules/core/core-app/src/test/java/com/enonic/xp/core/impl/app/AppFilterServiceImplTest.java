package com.enonic.xp.core.impl.app;

import org.junit.jupiter.api.Test;

import com.enonic.xp.app.ApplicationKey;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AppFilterServiceImplTest
{
    @Test
    void default_allows_all()
    {
        assertTrue( new AppFilterServiceImpl( config( "*" ) ).accept( ApplicationKey.from( "some.app" ) ) );
    }

    @Test
    void modified_configuration_takes_effect_at_the_next_start()
    {
        final ApplicationKey applicationKey = ApplicationKey.from( "some.app" );
        final AppFilterServiceImpl service = new AppFilterServiceImpl( config( "!some.app,*" ) );
        assertFalse( service.accept( applicationKey ) );

        service.modified( config( "*" ) );
        assertFalse( service.accept( applicationKey ) );
        assertTrue( service.accept( ApplicationKey.from( "another.app" ) ) );
    }

    private static AppConfig config( final String filter )
    {
        final AppConfig config = mock( AppConfig.class, invocation -> invocation.getMethod().getDefaultValue() );
        when( config.filter() ).thenReturn( filter );
        return config;
    }
}
