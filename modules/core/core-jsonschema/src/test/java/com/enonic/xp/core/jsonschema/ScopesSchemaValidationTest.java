package com.enonic.xp.core.jsonschema;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.networknt.schema.Schema;

import static org.assertj.core.api.Assertions.assertThat;

class ScopesSchemaValidationTest
    extends AbstractSchemaValidationTest
{
    private static Schema schema;

    @BeforeAll
    static void initSchema()
    {
        schema = schemaFor( "scopes" );
    }

    @Test
    void emptyDocumentIsValid()
    {
        assertThat( validateYaml( schema, "fixtures/scopes/valid-minimal.yml" ) ).isEmpty();
    }

    @Test
    void fullDocumentIsValid()
    {
        assertThat( validateYaml( schema, "fixtures/scopes/valid-full.yml" ) ).isEmpty();
    }

    @Test
    void aScopeHasAnId()
    {
        assertThat( validateYaml( schema, "fixtures/scopes/invalid-no-id.yml" ) ).isNotEmpty();
    }

    @Test
    void anIdIsAScopeName()
    {
        assertThat( validateYaml( schema, "fixtures/scopes/invalid-id-with-space.yml" ) ).isNotEmpty();
    }

    @Test
    void additionalPropertiesAreNotAllowed()
    {
        assertThat( validateYaml( schema, "fixtures/scopes/invalid-unknown-property.yml" ) ).isNotEmpty();
    }
}
