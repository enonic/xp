package com.enonic.xp.core.impl.app;

import org.junit.jupiter.api.Test;

import com.enonic.xp.app.ApplicationKey;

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

    private static AppConfig config( final String filter )
    {
        final AppConfig config = mock( AppConfig.class, invocation -> invocation.getMethod().getDefaultValue() );
        when( config.filter() ).thenReturn( filter );
        return config;
    }
}
