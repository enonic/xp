package com.enonic.xp.core.jsonschema;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.networknt.schema.Schema;

import static org.assertj.core.api.Assertions.assertThat;

class ApiSchemaValidationTest
    extends AbstractSchemaValidationTest
{
    private static Schema schema;

    @BeforeAll
    static void initSchema()
    {
        schema = schemaFor( "api" );
    }

    @Test
    void emptyDocumentIsValid()
    {
        assertThat( validateYaml( schema, "fixtures/api/valid-minimal.yml" ) ).isEmpty();
    }

    @Test
    void fullDocumentIsValid()
    {
        assertThat( validateYaml( schema, "fixtures/api/valid-full.yml" ) ).isEmpty();
    }

    @Test
    void mountMustBeKnownValue()
    {
        assertThat( validateYaml( schema, "fixtures/api/invalid-mount-unknown-value.yml" ) ).isNotEmpty();
    }

    @Test
    void supportedScopesAreAList()
    {
        assertThat( validateYaml( schema, "fixtures/api/valid-supported-scopes.yml" ) ).isEmpty();
    }

    @Test
    void scopeAndSupportedScopesExcludeEachOther()
    {
        assertThat( validateYaml( schema, "fixtures/api/invalid-scope-and-supported-scopes.yml" ) ).isNotEmpty();
    }

    @Test
    void additionalPropertiesAreNotAllowed()
    {
        assertThat( validateYaml( schema, "fixtures/api/invalid-unknown-property.yml" ) ).isNotEmpty();
    }
}
