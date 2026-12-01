package com.enonic.xp.security.token;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AccessTokenInfo;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScopeTest
{
    private static final Scope READ = Scope.create().id( "app:read" ).build();

    private static final Scope WRITE = Scope.create().id( "app:write" ).includes( List.of( "app:read" ) ).build();

    private static final Scope ALL = Scope.create().id( "app:all" ).includes( List.of( "app:write", "app:all" ) ).required( true ).build();

    private static final Scopes SCOPES = Scopes.from( READ, WRITE, ALL );

    @Test
    void defaults()
    {
        assertThat( READ.getTitle() ).as( "the title falls back to the id" ).isEqualTo( "app:read" );
        assertThat( READ.getDescription() ).isNull();
        assertThat( READ.getIncludes() ).isEmpty();
        assertThat( READ.getApplication() ).isNull();
        assertThat( READ.isRequired() ).isFalse();
        assertThat( ALL.isRequired() ).isTrue();
    }

    @Test
    void only_scope_names()
    {
        assertThatThrownBy( () -> Scope.create().id( "content read" ).build() ).isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "Not a scope name" );
        assertThatThrownBy( () -> Scope.create().id( "x" ).includes( List.of( "a b" ) ).build() ).isInstanceOf(
            IllegalArgumentException.class );
        assertThatThrownBy( () -> Scope.create().build() ).isInstanceOf( NullPointerException.class );
    }

    @Test
    void a_scope_stands_for_those_it_includes_through_others_too()
    {
        assertThat( SCOPES.expand( Set.of( "app:read" ) ) ).containsExactly( "app:read" );
        assertThat( SCOPES.expand( Set.of( "app:write" ) ) ).containsExactlyInAnyOrder( "app:write", "app:read" );
        assertThat( SCOPES.expand( Set.of( "app:all" ) ) ).as( "a scope that names itself does not loop" )
            .containsExactlyInAnyOrder( "app:all", "app:write", "app:read" );
        assertThat( SCOPES.expand( Set.of( "openid", "app:read" ) ) ).as( "an unknown scope stands for itself" )
            .containsExactlyInAnyOrder( "openid", "app:read" );
        assertThat( SCOPES.expand( Set.of() ) ).isEmpty();
    }

    @Test
    void xp_scopes()
    {
        final Scopes xp = XpScopes.all();
        assertThat( xp.getIds() ).containsExactly( "admin", "read:admin", "content", "read:content", "repo", "read:repo", "app", "read:app",
                                                   "idprovider", "read:idprovider", "system", "read:system" );
        assertThat( xp.expand( Set.of( "content" ) ) ).containsExactlyInAnyOrder( "content", "read:content" );
        assertThat( xp.expand( Set.of( "read:admin" ) ) ).containsExactlyInAnyOrder( "read:admin", "read:content", "read:repo", "read:app",
                                                                               "read:idprovider", "read:system" );
        assertThat( xp.expand( Set.of( "admin" ) ) ).containsExactlyInAnyOrder( xp.getIds().toArray( String[]::new ) );
        assertThat( xp.expand( Set.of( "read:repo" ) ) ).containsExactly( "read:repo" );
    }

    @Test
    void xp_scopes_belong_to_the_system_application_which_words_them()
    {
        assertThat( XpScopes.all() ).allSatisfy( scope -> {
            assertThat( scope.getId() ).as( "no application prefix" ).doesNotContain( "." );
            assertThat( scope.getApplication() ).isEqualTo( ApplicationKey.SYSTEM );
            assertThat( scope.getTitle() ).isNotEqualTo( scope.getId() );
            assertThat( scope.getDescription() ).isNotBlank();
        } );
        final Scope readContent = XpScopes.all().get( "read:content" ).orElseThrow();
        assertThat( readContent.getTitleI18nKey() ).isEqualTo( "system.scope.read.content.title" );
        assertThat( readContent.getDescriptionI18nKey() ).isEqualTo( "system.scope.read.content.description" );
        assertThat( XpScopes.all().get( "admin" ).orElseThrow().getTitleI18nKey() ).isEqualTo( "system.scope.admin.title" );
        assertThat( XpScopes.all().get( "read:admin" ).orElseThrow().getTitleI18nKey() ).isEqualTo( "system.scope.read.admin.title" );
    }

    private static boolean hasScope( final AccessTokenInfo accessToken, final String scope )
    {
        final ScopeService service = () -> SCOPES;
        final AuthenticationInfo authInfo = AuthenticationInfo.create()
            .user( User.create().key( PrincipalKey.from( "user:system:alice" ) ).login( "alice" ).build() )
            .accessToken( accessToken )
            .build();
        return ContextBuilder.copyOf( ContextAccessor.current() ).authInfo( authInfo ).build().callWith( () -> service.hasScope( scope ) );
    }

    @Test
    void a_request_may_use_the_scopes_its_token_carries_and_those_they_include()
    {
        final AccessTokenInfo write = AccessTokenInfo.create().issuer( "xp" ).scope( List.of( "app:write" ) ).build();
        assertThat( hasScope( write, "app:write" ) ).isTrue();
        assertThat( hasScope( write, "app:read" ) ).isTrue();
        assertThat( hasScope( write, "app:all" ) ).isFalse();
        assertThat( hasScope( AccessTokenInfo.create().issuer( "xp" ).build(), "app:read" ) ).as( "a token without scopes" ).isFalse();
    }

    @Test
    void a_request_without_a_token_is_not_limited_by_scopes()
    {
        assertThat( hasScope( null, "app:all" ) ).isTrue();
    }

    private static boolean hasAnyScope( final AccessTokenInfo accessToken, final AtomicInteger lookups, final String... scopes )
    {
        final ScopeService service = () -> {
            lookups.incrementAndGet();
            return SCOPES;
        };
        final AuthenticationInfo authInfo = AuthenticationInfo.create()
            .user( User.create().key( PrincipalKey.from( "user:system:alice" ) ).login( "alice" ).build() )
            .accessToken( accessToken )
            .build();
        return ContextBuilder.copyOf( ContextAccessor.current() )
            .authInfo( authInfo )
            .build()
            .callWith( () -> service.hasAnyScope( List.of( scopes ) ) );
    }

    @Test
    void a_request_may_use_any_of_several_scopes_when_its_token_carries_one()
    {
        final AccessTokenInfo write = AccessTokenInfo.create().issuer( "xp" ).scope( List.of( "app:write" ) ).build();
        final AtomicInteger lookups = new AtomicInteger();

        assertThat( hasAnyScope( write, lookups, "other:x", "other:y", "app:read" ) ).isTrue();
        assertThat( lookups ).as( "the defined scopes are looked up once for the whole check" ).hasValue( 1 );

        assertThat( hasAnyScope( write, lookups, "other:x", "other:y", "app:all" ) ).isFalse();
        assertThat( lookups ).hasValue( 2 );

        assertThat( hasAnyScope( write, lookups ) ).as( "none of no scopes" ).isFalse();
    }

    @Test
    void a_request_without_a_token_may_use_any_of_several_scopes_without_a_lookup()
    {
        final AtomicInteger lookups = new AtomicInteger();

        assertThat( hasAnyScope( null, lookups, "app:all", "other:x" ) ).isTrue();
        assertThat( lookups ).hasValue( 0 );
    }
}
