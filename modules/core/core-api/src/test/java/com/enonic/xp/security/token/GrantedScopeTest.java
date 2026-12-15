package com.enonic.xp.security.token;

import org.junit.jupiter.api.Test;

import com.enonic.xp.app.ApplicationKey;

import static org.assertj.core.api.Assertions.assertThat;

class GrantedScopeTest
{
    @Test
    void a_scope_of_an_application_has_it()
    {
        final ApplicationKey orders = ApplicationKey.from( "com.example.orders" );
        final GrantedScope scope = GrantedScope.of( "read", orders );

        assertThat( scope.getId() ).isEqualTo( "read" );
        assertThat( scope.getApplication() ).contains( orders );
        assertThat( scope ).isEqualTo( GrantedScope.of( "read", orders ) )
            .hasSameHashCodeAs( GrantedScope.of( "read", orders ) )
            .isNotEqualTo( GrantedScope.of( "read", ApplicationKey.SYSTEM ) )
            .isNotEqualTo( GrantedScope.of( "read" ) );
    }

    @Test
    void a_scope_of_another_issuers_token_has_no_application()
    {
        assertThat( GrantedScope.of( "read" ).getApplication() ).isEmpty();
    }
}
