package com.enonic.xp.security.auth;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.enonic.xp.security.token.GrantedScope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccessTokenInfoTest
{
    @Test
    void issuer_is_required()
    {
        assertThrows( NullPointerException.class, () -> AccessTokenInfo.create().build() );
    }

    @Test
    void the_rest_defaults_to_absent()
    {
        final AccessTokenInfo info = AccessTokenInfo.create().issuer( "xp" ).build();
        assertEquals( "xp", info.getIssuer() );
        assertNull( info.getClientId() );
        assertNull( info.getGrantId() );
        assertEquals( Set.of(), info.getScope() );
        assertEquals( Set.of(), info.getAudience() );
    }

    @Test
    void scopes_and_audiences_accumulate()
    {
        final AccessTokenInfo info = AccessTokenInfo.create()
            .issuer( "https://issuer.example" )
            .clientId( "cli" )
            .grantId( "grant-1" )
            .grantedScopes( List.of( "content:read" ).stream().map( GrantedScope::of ).toList() )
            .grantedScopes( List.of( "content:read", "profile" ).stream().map( GrantedScope::of ).toList() )
            .audience( List.of( "xp-api" ) )
            .build();
        assertEquals( "cli", info.getClientId() );
        assertEquals( "grant-1", info.getGrantId() );
        assertEquals( Set.of( "content:read", "profile" ), info.getScope() );
        assertEquals( Set.of( "xp-api" ), info.getAudience() );
    }

    @Test
    void equality_is_by_value()
    {
        final AccessTokenInfo a = AccessTokenInfo.create().issuer( "xp" ).grantedScopes( Set.of( "a", "b" ).stream().map( GrantedScope::of ).toList() ).audience( Set.of( "api" ) ).build();
        final AccessTokenInfo b = AccessTokenInfo.create().issuer( "xp" ).grantedScopes( List.of( "b", "a" ).stream().map( GrantedScope::of ).toList() ).audience( Set.of( "api" ) ).build();
        assertEquals( a, b );
        assertEquals( a.hashCode(), b.hashCode() );
        assertNotEquals( a, AccessTokenInfo.create().issuer( "other" ).grantedScopes( Set.of( "a", "b" ).stream().map( GrantedScope::of ).toList() ).audience( Set.of( "api" ) ).build() );
        assertNotEquals( a, AccessTokenInfo.create().issuer( "xp" ).grantedScopes( Set.of( "a" ).stream().map( GrantedScope::of ).toList() ).audience( Set.of( "api" ) ).build() );
        assertTrue( a.toString().contains( "issuer=xp" ) );
    }
}
