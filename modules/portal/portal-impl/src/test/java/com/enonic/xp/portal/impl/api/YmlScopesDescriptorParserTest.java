package com.enonic.xp.portal.impl.api;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.security.token.Scope;
import com.enonic.xp.security.token.Scopes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class YmlScopesDescriptorParserTest
{
    private static final ApplicationKey ORDERS = ApplicationKey.from( "com.example.orders" );

    private static Scopes parse( final String scopes )
    {
        return YmlScopesDescriptorParser.parse( "kind: \"Scopes\"\n" + scopes, ORDERS );
    }

    @Test
    void a_scope_has_the_id_it_is_given()
    {
        final Scopes scopes = parse( """
                                         scopes:
                                           - id: "orders"
                                             title:
                                               text: "Manage orders"
                                               i18n: "scope.orders.title"
                                             description: "Create and change orders"
                                             includes: ["orders.read"]
                                           - id: "orders.read"
                                             required: true
                                         """ );

        assertThat( scopes.getIds() ).containsExactly( "orders", "orders.read" );
        final Scope orders = scopes.get( "orders" ).orElseThrow();
        assertThat( orders.getTitle() ).isEqualTo( "Manage orders" );
        assertThat( orders.getTitleI18nKey() ).isEqualTo( "scope.orders.title" );
        assertThat( orders.getDescription() ).isEqualTo( "Create and change orders" );
        assertThat( orders.getApplication() ).isEqualTo( ORDERS );
        assertThat( orders.getIncludes() ).containsExactly( "orders.read" );
        assertThat( orders.isRequired() ).isFalse();
        final Scope read = scopes.get( "orders.read" ).orElseThrow();
        assertThat( read.getTitle() ).isEqualTo( "orders.read" );
        assertThat( read.isRequired() ).isTrue();
        assertThat( scopes.expand( Set.of( "orders" ) ) ).containsExactlyInAnyOrder( "orders", "orders.read" );
    }

    @Test
    void an_id_may_have_a_prefix_of_any_form()
    {
        assertThat( parse( "scopes:\n  - id: \"com.example.orders:read\"\n  - id: \"https://example.com/orders.read\"\n" ).getIds() )
            .containsExactly( "com.example.orders:read", "https://example.com/orders.read" );
    }

    @Test
    void a_descriptor_may_define_none()
    {
        assertThat( parse( "" ) ).isEmpty();
        assertThat( parse( "scopes: []\n" ) ).isEmpty();
    }

    @Test
    void a_scope_includes_only_other_scopes_of_the_descriptor_and_is_defined_once()
    {
        for ( String scopes : new String[]{"  - id: a\n    includes: [\"b\"]\n", "  - id: a\n    includes: [\"a\"]\n", "  - id: a\n  - id: a\n",
            "  - id: \"a b\"\n", "  - title: a\n"} )
        {
            assertThatThrownBy( () -> parse( "scopes:\n" + scopes ) ).as( scopes ).isInstanceOf( RuntimeException.class );
        }
    }

    @Test
    void a_scope_that_is_xps_to_define_is_left_out()
    {
        final Scopes scopes = parse( """
                                         scopes:
                                           - id: "orders"
                                             includes: ["cms.read", "orders.read"]
                                           - id: "cms.read"
                                           - id: "cms.write"
                                           - id: "global"
                                           - id: "app"
                                           - id: "iam.admin"
                                           - id: "orders.read"
                                         """ );

        assertThat( scopes.getIds() ).containsExactly( "orders", "orders.read" );
        assertThat( scopes.get( "orders" ).orElseThrow().getIncludes() ).containsExactly( "orders.read" );
    }

    @Test
    void another_kind_is_not_read()
    {
        assertThatThrownBy( () -> YmlScopesDescriptorParser.parse( "kind: \"API\"\n", ORDERS ) ).isInstanceOf( IllegalArgumentException.class );
    }
}
