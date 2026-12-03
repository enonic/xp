package com.enonic.xp.portal.impl.api;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Iterator;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.enonic.xp.api.ApiDescriptor;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.util.GenericValue;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class YmlApiDescriptorParserTest
{
    @Test
    void testParseApiDescriptor()
        throws Exception
    {
        final String yaml = readAsString( "/descriptors/api-descriptor.yml" );

        final ApplicationKey currentApplication = ApplicationKey.from( "myapp" );

        final ApiDescriptor.Builder builder = YmlApiDescriptorParser.parse( yaml, currentApplication );

        builder.key( DescriptorKey.from( currentApplication, "myapi" ) );

        final ApiDescriptor apiDescriptor = builder.build();

        assertEquals( "GraphQL API", apiDescriptor.getTitle() );
        assertEquals( "Description of GraphQL API", apiDescriptor.getDescription() );
        assertEquals( "https://docs.mygraphqlapi.com", apiDescriptor.getDocumentationUrl() );
        assertTrue( apiDescriptor.getMount().contains( "web" ) );

        final PrincipalKeys principalKeys = apiDescriptor.getAllowedPrincipals();
        assertEquals( 2, principalKeys.getSize() );

        final Iterator<PrincipalKey> iterator = principalKeys.iterator();
        assertEquals( "role:system.roleId_1", iterator.next().toString() );
        assertEquals( "role:system.roleId_2", iterator.next().toString() );

        final GenericValue schemaConfig = apiDescriptor.getSchemaConfig();
        assertEquals( "value_1", schemaConfig.property( "property_1" ).asString() );
        assertEquals( "value_2", schemaConfig.property( "property_2" ).asString() );

        assertEquals( Optional.of( "myapp:query" ), apiDescriptor.getScope() );
        assertEquals( Set.of( "myapp:query" ), apiDescriptor.getSupportedScopes(), "the scope it requires is the one it supports" );
    }

    @Test
    void testScopeIsOptionalAndIsAScopeName()
    {
        final ApplicationKey app = ApplicationKey.from( "myapp" );
        final ApiDescriptor none = YmlApiDescriptorParser.parse( "kind: \"API\"\nallow: [\"role:system.admin\"]\n", app )
            .key( DescriptorKey.from( app, "myapi" ) )
            .build();
        assertTrue( none.getScope().isEmpty() );
        assertTrue( none.getSupportedScopes().isEmpty() );

        final ApiDescriptor.Builder spaced = YmlApiDescriptorParser.parse(
            "kind: \"API\"\nallow: [\"role:system.admin\"]\nscope: \"read all\"\n", app ).key( DescriptorKey.from( app, "myapi" ) );
        assertThatThrownBy( spaced::build ).isInstanceOf( IllegalArgumentException.class );

        assertThatThrownBy( () -> YmlApiDescriptorParser.parse( "kind: \"API\"\nallow: [\"role:system.admin\"]\nscope:\n", app ) ).as(
            "a scope without a value" ).hasRootCauseInstanceOf( NullPointerException.class );
        assertThatThrownBy(
            () -> YmlApiDescriptorParser.parse( "kind: \"API\"\nallow: [\"role:system.admin\"]\nscopes: [\"myapp:query\"]\n", app ) ).as(
            "the list an API took before" ).isInstanceOf( RuntimeException.class );
    }

    @Test
    void testSupportedScopesAreListedAndExcludeScope()
    {
        final ApplicationKey app = ApplicationKey.from( "myapp" );
        final ApiDescriptor checksItself = YmlApiDescriptorParser.parse(
                "kind: \"API\"\nallow: [\"role:system.admin\"]\nsupportedScopes: [\"myapp:orders\", \"myapp:invoices\"]\n", app )
            .key( DescriptorKey.from( app, "myapi" ) )
            .build();
        assertTrue( checksItself.getScope().isEmpty(), "XP requires none at entry" );
        assertEquals( Set.of( "myapp:orders", "myapp:invoices" ), checksItself.getSupportedScopes() );

        final ApiDescriptor.Builder both = YmlApiDescriptorParser.parse(
                "kind: \"API\"\nallow: [\"role:system.admin\"]\nscope: \"myapp:orders\"\nsupportedScopes: [\"myapp:invoices\"]\n", app )
            .key( DescriptorKey.from( app, "myapi" ) );
        assertThatThrownBy( both::build ).isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "scope and supportedScopes cannot both be set" );

        final ApiDescriptor.Builder spaced = YmlApiDescriptorParser.parse(
            "kind: \"API\"\nallow: [\"role:system.admin\"]\nsupportedScopes: [\"read all\"]\n", app ).key( DescriptorKey.from( app, "myapi" ) );
        assertThatThrownBy( spaced::build ).isInstanceOf( IllegalArgumentException.class );
    }

    private String readAsString( final String name )
        throws Exception
    {
        return Files.readString( Paths.get( YmlApiDescriptorParserTest.class.getResource( name ).toURI() ), StandardCharsets.UTF_8 );
    }
}
