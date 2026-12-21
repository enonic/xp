package com.enonic.xp.portal.impl.api;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.osgi.framework.ServiceReference;
import org.osgi.service.component.ComponentServiceObjects;

import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.portal.universalapi.UniversalApiHandler;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DynamicUniversalApiHandlerRegistryTest
{
    private static final DescriptorKey KEY = DescriptorKey.from( "server:myapi" );

    private final DynamicUniversalApiHandlerRegistry registry = new DynamicUniversalApiHandlerRegistry();

    @Test
    void handler_is_taken_on_first_use_and_given_back_on_removal()
    {
        final UniversalApiHandler apiHandler = mock( UniversalApiHandler.class );
        when( apiHandler.handle( any() ) ).thenReturn( WebResponse.create().build() );
        final ComponentServiceObjects<UniversalApiHandler> serviceObjects = serviceObjects( apiHandler );

        registry.addApiHandler( serviceObjects, Map.of( "key", "server:myapi", "mount", "management", "allowedPrincipals", "role:system.admin" ) );
        assertThat( registry.getApiHandler( KEY ).getApiDescriptor().getKey() ).isEqualTo( KEY );
        verify( serviceObjects, never() ).getService();

        registry.getApiHandler( KEY ).handle( mock( WebRequest.class ) );
        registry.getApiHandler( KEY ).handle( mock( WebRequest.class ) );
        verify( serviceObjects ).getService();

        registry.removeApiHandler( serviceObjects );
        verify( serviceObjects ).ungetService( apiHandler );
        assertThat( registry.getApiHandler( KEY ) ).isNull();
    }

    @Test
    void removal_of_a_handler_never_used_gives_nothing_back()
    {
        final ComponentServiceObjects<UniversalApiHandler> serviceObjects = serviceObjects( mock( UniversalApiHandler.class ) );
        registry.addApiHandler( serviceObjects, Map.of( "key", "server:myapi", "allowedPrincipals", "role:system.admin" ) );

        registry.removeApiHandler( serviceObjects );

        verify( serviceObjects, never() ).getService();
        verify( serviceObjects, never() ).ungetService( any() );
        assertThat( registry.getAllApiHandlers() ).isEmpty();
    }

    @Test
    void removed_handler_is_never_taken_again()
    {
        final ComponentServiceObjects<UniversalApiHandler> serviceObjects = serviceObjects( mock( UniversalApiHandler.class ) );
        registry.addApiHandler( serviceObjects, Map.of( "key", "server:myapi", "allowedPrincipals", "role:system.admin" ) );
        final DynamicUniversalApiHandler handler = registry.getApiHandler( KEY );
        handler.handle( mock( WebRequest.class ) );

        registry.removeApiHandler( serviceObjects );

        assertThatThrownBy( () -> handler.handle( mock( WebRequest.class ) ) ).isInstanceOf( IllegalStateException.class )
            .hasMessage( "API handler server:myapi is not available" );
        assertThat( handler.getSupportedScopes() ).isEmpty();
        verify( serviceObjects ).getService();
    }

    @Test
    void concurrent_first_use_gives_back_every_extra_acquisition()
        throws Exception
    {
        final UniversalApiHandler apiHandler = mock( UniversalApiHandler.class );
        final ComponentServiceObjects<UniversalApiHandler> serviceObjects = serviceObjects( apiHandler );
        final CyclicBarrier bothTaking = new CyclicBarrier( 2 );
        when( serviceObjects.getService() ).thenAnswer( invocation -> {
            bothTaking.await( 5, SECONDS );
            return apiHandler;
        } );
        registry.addApiHandler( serviceObjects, Map.of( "key", "server:myapi", "allowedPrincipals", "role:system.admin" ) );
        final DynamicUniversalApiHandler handler = registry.getApiHandler( KEY );

        try (ExecutorService executor = Executors.newFixedThreadPool( 2 ))
        {
            final List<Future<WebResponse>> calls = executor.invokeAll(
                List.of( () -> handler.handle( mock( WebRequest.class ) ), () -> handler.handle( mock( WebRequest.class ) ) ) );
            for ( final Future<WebResponse> call : calls )
            {
                call.get( 5, SECONDS );
            }
        }

        verify( serviceObjects, times( 2 ) ).getService();
        verify( serviceObjects ).ungetService( apiHandler );
        registry.removeApiHandler( serviceObjects );
        verify( serviceObjects, times( 2 ) ).ungetService( apiHandler );
    }

    @Test
    void removal_matches_the_registration_by_its_service_reference()
    {
        final UniversalApiHandler apiHandler = mock( UniversalApiHandler.class );
        final ComponentServiceObjects<UniversalApiHandler> bound = serviceObjects( apiHandler );
        final ServiceReference<UniversalApiHandler> reference = bound.getServiceReference();
        final ComponentServiceObjects<UniversalApiHandler> unbound = serviceObjects( apiHandler );
        when( unbound.getServiceReference() ).thenReturn( reference );
        registry.addApiHandler( bound, Map.of( "key", "server:myapi", "allowedPrincipals", "role:system.admin" ) );
        registry.addApiHandler( serviceObjects( apiHandler ), Map.of( "key", "server:other", "allowedPrincipals", "role:system.admin" ) );

        registry.removeApiHandler( unbound );

        assertThat( registry.getAllApiDescriptors() ).extracting( descriptor -> descriptor.getKey().toString() )
            .containsExactly( "server:other" );
    }

    @Test
    void scopes_of_a_handler_that_cannot_be_taken_are_none()
    {
        final ComponentServiceObjects<UniversalApiHandler> serviceObjects = serviceObjects( null );
        registry.addApiHandler( serviceObjects, Map.of( "key", "server:myapi", "allowedPrincipals", "role:system.admin" ) );

        assertThat( registry.getApiHandler( KEY ).getSupportedScopes() ).isEmpty();
        assertThatThrownBy( () -> registry.getApiHandler( KEY ).handle( mock( WebRequest.class ) ) ).isInstanceOf(
            IllegalStateException.class );
    }

    @Test
    void scopes_of_a_handler_registered_with_a_scope_come_from_the_registration()
    {
        final ComponentServiceObjects<UniversalApiHandler> serviceObjects = serviceObjects( mock( UniversalApiHandler.class ) );
        registry.addApiHandler( serviceObjects,
                                Map.of( "key", "server:myapi", "scope", "server:myapi", "allowedPrincipals", "role:system.admin" ) );

        assertThat( registry.getApiHandler( KEY ).getSupportedScopes() ).isEqualTo( Set.of( "server:myapi" ) );
        verify( serviceObjects, never() ).getService();
    }

    @SuppressWarnings("unchecked")
    private static ComponentServiceObjects<UniversalApiHandler> serviceObjects( final UniversalApiHandler apiHandler )
    {
        final ComponentServiceObjects<UniversalApiHandler> serviceObjects = mock( ComponentServiceObjects.class );
        when( serviceObjects.getService() ).thenReturn( apiHandler );
        when( serviceObjects.getServiceReference() ).thenReturn( mock( ServiceReference.class ) );
        return serviceObjects;
    }
}
