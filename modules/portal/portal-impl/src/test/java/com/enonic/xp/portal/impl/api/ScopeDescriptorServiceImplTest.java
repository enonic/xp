package com.enonic.xp.portal.impl.api;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.resource.Resource;
import com.enonic.xp.resource.ResourceKey;
import com.enonic.xp.resource.ResourceProcessor;
import com.enonic.xp.resource.ResourceService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ScopeDescriptorServiceImplTest
{
    private static final ApplicationKey ORDERS = ApplicationKey.from( "com.example.orders" );

    private final ResourceService resourceService = mock( ResourceService.class );

    private final ScopeDescriptorServiceImpl service = new ScopeDescriptorServiceImpl( resourceService );

    private Resource resource( final String extension, final String content )
    {
        final Resource resource = mock( Resource.class );
        when( resource.exists() ).thenReturn( content != null );
        when( resource.readString() ).thenReturn( content );
        when( resourceService.getResource( ResourceKey.from( ORDERS, "/apis/scopes." + extension ) ) ).thenReturn( resource );
        return resource;
    }

    /**
     * The resource service as it is, less its keeping of answers: it hands the processor the resource of the key.
     */
    @BeforeEach
    void setUp()
    {
        when( resourceService.processResource( any() ) ).thenAnswer( invocation -> {
            final ResourceProcessor<?, ?> processor = invocation.getArgument( 0 );
            return processor.process( resourceService.getResource( processor.toResourceKey() ) );
        } );
    }

    @Test
    void the_scopes_of_the_descriptor_beside_the_apis()
    {
        resource( "yaml", null );
        resource( "yml", "kind: \"Scopes\"\nscopes:\n  - id: orders.read\n" );

        assertThat( service.getByApplication( ORDERS ).getIds() ).containsExactly( "orders.read" );
    }

    @Test
    void yaml_is_read_before_yml()
    {
        resource( "yaml", "kind: \"Scopes\"\nscopes:\n  - id: from.yaml\n" );
        resource( "yml", "kind: \"Scopes\"\nscopes:\n  - id: from.yml\n" );

        assertThat( service.getByApplication( ORDERS ).getIds() ).containsExactly( "from.yaml" );
    }

    @Test
    void an_application_without_a_descriptor_defines_none()
    {
        resource( "yaml", null );
        resource( "yml", null );

        assertThat( service.getByApplication( ORDERS ) ).isEmpty();
    }

    @Test
    void a_descriptor_that_is_not_valid_defines_none()
    {
        resource( "yaml", null );
        resource( "yml", "kind: \"Scopes\"\nscopes:\n  - id: a\n  - id: a\n" );
        assertThat( service.getByApplication( ORDERS ) ).isEmpty();

        resource( "yml", "kind: \"Scopes\"\nscopes: {\n" );
        assertThat( service.getByApplication( ORDERS ) ).isEmpty();
    }
}
