package com.enonic.xp.core.impl.security.token;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.core.impl.security.InMemorySharedMapService;
import com.enonic.xp.core.impl.security.token.GrantNodes.GrantNode;
import com.enonic.xp.node.EditableNode;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.RoleRestriction;
import com.enonic.xp.security.token.Grant;
import com.enonic.xp.security.token.GrantedScope;
import com.enonic.xp.security.token.UpdateGrantParams;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Configuration handling and the write path; the behaviour against the node store is covered by the
 * integration test of the same name.
 */
class GrantServiceImplTest
{
    private static final PrincipalKey USER = PrincipalKey.ofUser( IdProviderKey.from( "enonic" ), "alice" );

    private final NodeService nodeService = mock( NodeService.class );

    private final GrantServiceImpl service = new GrantServiceImpl( nodeService, new InMemorySharedMapService(), Clock.systemUTC() );

    @Test
    void defaults_without_activation()
    {
        service.activate( Map.of() );
        verifyNoInteractions( nodeService );
    }

    @Test
    void invalid_settings_are_rejected()
    {
        assertThatThrownBy( () -> service.activate( Map.of( "token.grant.ttl", "PT0S" ) ) ).isInstanceOf( IllegalArgumentException.class );
        assertThatThrownBy( () -> service.activate( Map.of( "token.grant.maxPerUser", "0" ) ) ).isInstanceOf( IllegalArgumentException.class );
        assertThatThrownBy( () -> service.activate( Map.of( "token.grant.rotateAfter", "-PT1S" ) ) ).isInstanceOf( IllegalArgumentException.class );
        assertThatThrownBy( () -> service.activate( Map.of( "token.grant.reuseGrace", "soon" ) ) ).isInstanceOf( DateTimeParseException.class );
        assertThatThrownBy( () -> service.activate( Map.of( "token.grant.maxPerClient", "x" ) ) ).isInstanceOf( NumberFormatException.class );
    }

    /**
     * The update reads the grant and then writes it. Here another writer changes the audience in
     * between; the update must apply its change to the grant as it is at the write, so that change is kept.
     */
    @Test
    void update_keeps_a_change_made_after_the_read()
    {
        service.activate( Map.of() );
        final Instant now = Instant.now();
        final GrantNode stored =
            new GrantNode( "g1", USER, "cli", Set.of( "api" ), Map.of( "read", ApplicationKey.from( "com.example.orders" ) ),
                           RoleRestriction.none(), now, now, now.plusSeconds( 3600 ),
                           "hash", new byte[32], 0, null, null );
        when( nodeService.getById( NodeId.from( "g1" ) ) ).thenReturn( node( stored ) );
        when( nodeService.update( any( UpdateNodeParams.class ) ) ).thenAnswer( invocation -> {
            final EditableNode editable = new EditableNode( node( stored.changed( stored.grantedScopes(), Set.of( "api", "admin" ), stored.restriction() ) ) );
            invocation.<UpdateNodeParams>getArgument( 0 ).getEditor().edit( editable );
            return editable.build();
        } );

        final Optional<Grant> updated =
            service.update( UpdateGrantParams.create().subject( USER ).grantId( "g1" ).grantedScopes( Set.of( "read", "write" ).stream().map( GrantedScope::of ).toList() ).build() );

        assertThat( updated ).isPresent();
        assertThat( updated.get().getScope() ).containsExactlyInAnyOrder( "read", "write" );
        assertThat( updated.get().getAudience() ).as( "the audience the other writer set is kept" ).containsExactlyInAnyOrder( "api", "admin" );
        assertThat( updated.get().getGrantedScopes() ).as( "a scope that stays keeps its application, a new one is XP's" )
            .containsOnly( GrantedScope.of( "read", ApplicationKey.from( "com.example.orders" ) ), GrantedScope.of( "write", ApplicationKey.SYSTEM ) );
    }

    @Test
    void a_grant_keeps_the_applications_of_its_scopes_in_its_node()
    {
        final Instant now = Instant.parse( "2026-01-01T00:00:00Z" );
        final ApplicationKey orders = ApplicationKey.from( "com.example.orders" );
        final GrantNode stored =
            new GrantNode( "g1", USER, "cli", Set.of( "api" ), Map.of( "read", orders, "cms.read", ApplicationKey.SYSTEM ), RoleRestriction.none(), now,
                           now, now.plusSeconds( 3600 ), "hash", new byte[32], 0, null, null );

        final GrantNode read = GrantNode.from( node( stored ) );
        assertThat( read.toGrant().getScope() ).containsExactlyInAnyOrder( "read", "cms.read" );
        assertThat( read.toGrant().getGrantedScopes() ).containsOnly( GrantedScope.of( "read", orders ), GrantedScope.of( "cms.read", ApplicationKey.SYSTEM ) );
        assertThat( read.rotated( "next", now, null ).scope() ).as( "rotation keeps them" ).isEqualTo( read.scope() );
        assertThat( read.changed( Set.of( GrantedScope.of( "cms.read" ) ), read.audience(), read.restriction() ).scope() ).as(
            "a scope that goes takes its application with it" ).containsOnlyKeys( "cms.read" );
        final ApplicationKey bookings = ApplicationKey.from( "com.example.bookings" );
        assertThat( read.changed( Set.of( GrantedScope.of( "read" ), GrantedScope.of( "book", bookings ), GrantedScope.of( "cms" ) ), read.audience(), read.restriction() )
                        .scope() ).as( "an added scope takes the application the change names" )
            .containsOnly( Map.entry( "read", orders ), Map.entry( "book", bookings ), Map.entry( "cms", ApplicationKey.SYSTEM ) );
    }

    @Test
    void a_grant_keeps_the_key_it_is_bound_to_in_its_node()
    {
        final Instant now = Instant.parse( "2026-01-01T00:00:00Z" );
        final GrantNode bound =
            new GrantNode( "g1", USER, "cli", Set.of( "api" ), Map.of( "read", ApplicationKey.SYSTEM ), RoleRestriction.none(), now, now, now.plusSeconds( 3600 ),
                           "hash", new byte[32], 0, null, "0ZcOCORZNYy-DWpqq30jZyJGHTN0d2HglBV3uiguA4I" );

        final GrantNode read = GrantNode.from( node( bound ) );
        assertThat( read.keyThumbprint() ).isEqualTo( "0ZcOCORZNYy-DWpqq30jZyJGHTN0d2HglBV3uiguA4I" );
        assertThat( read.toGrant().getKeyThumbprint() ).isEqualTo( "0ZcOCORZNYy-DWpqq30jZyJGHTN0d2HglBV3uiguA4I" );
        assertThat( read.rotated( "next", now, null ).keyThumbprint() ).as( "rotation keeps the key" ).isEqualTo( read.keyThumbprint() );
        assertThat( read.changed( Set.of(), Set.of(), RoleRestriction.none() ).keyThumbprint() ).isEqualTo( read.keyThumbprint() );

        final GrantNode unbound =
            new GrantNode( "g2", USER, "cli", Set.of( "api" ), Map.of( "read", ApplicationKey.SYSTEM ), RoleRestriction.none(), now, now, now.plusSeconds( 3600 ),
                           "hash", new byte[32], 0, null, null );
        assertThat( unbound.toData().getRoot().hasProperty( "jkt" ) ).isFalse();
        assertThat( GrantNode.from( node( unbound ) ).toGrant().getKeyThumbprint() ).isNull();
    }

    @Test
    void a_grant_whose_node_holds_scopes_as_identifiers_reads_them_as_scopes_of_xp()
    {
        final Instant now = Instant.parse( "2026-01-01T00:00:00Z" );
        final GrantNode stored =
            new GrantNode( "g1", USER, "cli", Set.of( "api" ), Map.of(), RoleRestriction.none(), now, now, now.plusSeconds( 3600 ), "hash",
                           new byte[32], 0, null, null );
        final PropertyTree data = stored.toData();
        data.removeProperties( "scope" );
        data.addStrings( "scope", "cms.read", "read" );
        final Node legacy = Node.create( node( stored ) ).data( data ).build();

        assertThat( GrantNode.from( legacy ).toGrant().getGrantedScopes() ).containsOnly( GrantedScope.of( "cms.read", ApplicationKey.SYSTEM ),
                                                                                          GrantedScope.of( "read", ApplicationKey.SYSTEM ) );
    }

    private static Node node( final GrantNode grant )
    {
        return Node.create()
            .id( NodeId.from( grant.id() ) )
            .name( grant.id() )
            .parentPath( GrantNodes.grantsPath( grant.subject() ) )
            .nodeType( GrantNodes.GRANT_TYPE )
            .data( grant.toData() )
            .build();
    }
}
