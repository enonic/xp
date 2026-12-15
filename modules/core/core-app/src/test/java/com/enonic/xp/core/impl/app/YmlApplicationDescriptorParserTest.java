package com.enonic.xp.core.impl.app;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.enonic.xp.app.ApplicationDescriptor;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.security.token.Scope;
import com.enonic.xp.security.token.Scopes;
import com.enonic.xp.util.GenericValue;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class YmlApplicationDescriptorParserTest
{
    @Test
    void test()
        throws Exception
    {
        final String yml = readAsString( "/descriptors/application-descriptor.yml" );

        final ApplicationKey myapp = ApplicationKey.from( "myapp" );

        final ApplicationDescriptor.Builder descriptorBuilder = YmlApplicationDescriptorParser.parse( yml, myapp );
        descriptorBuilder.key( myapp );

        final ApplicationDescriptor descriptor = descriptorBuilder.build();
        assertNotNull( descriptor );
        assertEquals( myapp, descriptor.getKey() );
        assertEquals( "Brief description of the application", descriptor.getDescription() );

        final GenericValue schemaConfig = descriptor.getSchemaConfig();
        assertEquals( "value_1", schemaConfig.property( "property_1" ).asString() );
        assertEquals( "value_2", schemaConfig.property( "property_2" ).asString() );

        final Scopes scopes = descriptor.getScopes();
        assertEquals( Set.of( "myapp:write", "myapp:read" ), scopes.getIds() );
        final Scope write = scopes.get( "myapp:write" ).orElseThrow();
        assertEquals( "Change orders", write.getTitle() );
        assertEquals( "scope.write.title", write.getTitleI18nKey() );
        assertEquals( "Create and change orders", write.getDescription() );
        assertEquals( myapp, write.getApplication() );
        assertEquals( Set.of( "myapp:read" ), write.getIncludes() );
        assertFalse( write.isRequired() );
        final Scope read = scopes.get( "myapp:read" ).orElseThrow();
        assertEquals( "myapp:read", read.getTitle() );
        assertTrue( read.isRequired() );
        assertEquals( Set.of( "myapp:write", "myapp:read" ), scopes.expand( Set.of( "myapp:write" ) ) );
    }

    @Test
    void a_scope_includes_only_other_scopes_of_the_application_and_is_defined_once()
    {
        final ApplicationKey myapp = ApplicationKey.from( "myapp" );
        for ( String scopes : new String[]{"  - name: a\n    includes: [\"content\"]\n", "  - name: a\n    includes: [\"a\"]\n",
            "  - name: a\n  - name: a\n", "  - name: \"a b\"\n"} )
        {
            final ApplicationDescriptor.Builder builder =
                YmlApplicationDescriptorParser.parse( "kind: \"Application\"\nscopes:\n" + scopes, myapp ).key( myapp );
            assertThatThrownBy( builder::build ).as( scopes ).isInstanceOf( IllegalArgumentException.class );
        }
        assertTrue( YmlApplicationDescriptorParser.parse( "kind: \"Application\"\n", myapp ).key( myapp ).build().getScopes().isEmpty() );
    }

    private String readAsString( final String name )
        throws Exception
    {
        return Files.readString( Paths.get( YmlApplicationDescriptorParserTest.class.getResource( name ).toURI() ),
                                 StandardCharsets.UTF_8 );
    }
}
