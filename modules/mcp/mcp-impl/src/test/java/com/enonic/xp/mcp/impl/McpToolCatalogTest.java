package com.enonic.xp.mcp.impl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.Logger;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.Applications;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.mcp.impl.McpToolCatalog.InsufficientScope;
import com.enonic.xp.security.token.XpScopes;

import io.modelcontextprotocol.modern.McpException;
import io.modelcontextprotocol.modern.McpSchema.CallToolOutcome;
import io.modelcontextprotocol.modern.McpSchema.CallToolRequest;
import io.modelcontextprotocol.modern.McpSchema.CallToolResult;
import io.modelcontextprotocol.modern.McpSchema.Icon;
import io.modelcontextprotocol.modern.McpSchema.Tool;
import io.modelcontextprotocol.modern.McpSchema.ToolAnnotations;
import io.modelcontextprotocol.modern.server.McpRequestContext;
import io.modelcontextprotocol.modern.server.McpSyncResponse;
import io.modelcontextprotocol.modern.server.feature.McpSyncTool;
import io.modelcontextprotocol.modern.server.feature.ServerChange;

import static com.enonic.xp.mcp.impl.McpTestTools.loaded;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@NullMarked
class McpToolCatalogTest
{
    private final McpDescriptorServiceImpl descriptors = mock( McpDescriptorServiceImpl.class );

    private final ApplicationService applications = mock( ApplicationService.class );

    private final McpToolExecutor executor = mock( McpToolExecutor.class );

    private final McpRequestContext context = mock( McpRequestContext.class );

    private final Logger log = mock( Logger.class );

    private final McpCatalog sharedCatalog = new McpCatalog( descriptors, applications, log );

    private final McpToolCatalog catalog = new McpToolCatalog( sharedCatalog, executor );

    @Test
    void orders_applications_and_tools()
    {
        final var installed = Applications.from( app( "z", true ), app( "stopped", false ), app( "a", true ) );
        when( applications.getInstalledApplications() ).thenReturn( installed );
        tools( "z", loaded( "z:last" ) );
        tools( "a", loaded( "a:second" ), loaded( "a:z" ), loaded( "a:a" ) );
        sharedCatalog.refresh();

        final var page = catalog.list( context, null );

        assertThat( page.tools() ).extracting( Tool::name ).containsExactly( "a__a", "a__second", "a__z", "z__last" );
        assertThat( page.nextCursor() ).isNull();
        verify( descriptors ).getLoadedByApplication( ApplicationKey.from( "a" ) );
        verify( descriptors ).getLoadedByApplication( ApplicationKey.from( "z" ) );
        verifyNoInteractions( executor );
    }

    @Test
    void preserves_every_sdk_field_and_local_definition()
    {
        final var schema = new LinkedHashMap<String, @Nullable Object>();
        schema.put( "type", "object" );
        schema.put( "default", null );
        final var metadata = new LinkedHashMap<String, @Nullable Object>();
        metadata.put( "nullable", null );
        metadata.put( "nested", Map.of( "value", 42 ) );
        final var local = Tool.builder( "query", schema ).title( "Query title" ).description( "Query description" )
            .outputSchema( schema ).annotations( ToolAnnotations.builder().readOnlyHint( true ).build() )
            .icons( List.of( Icon.builder( "https://example.com/icon.svg" ).mimeType( "image/svg+xml" ).build() ) )
            .meta( metadata ).build();
        started( "com.enonic.app.guillotine" );
        tools( "com.enonic.app.guillotine", loaded( "com.enonic.app.guillotine", local ) );
        sharedCatalog.refresh();

        final var publicTool = catalog.list( context, null ).tools().getFirst();

        assertThat( publicTool ).isEqualTo( new Tool( "com.enonic.app.guillotine__query", local.title(), local.description(),
            local.inputSchema(), local.outputSchema(), local.annotations(), local.meta(), local.icons() ) );
        assertThat( publicTool.inputSchema() ).isSameAs( local.inputSchema() );
        assertThat( publicTool.outputSchema() ).isSameAs( local.outputSchema() );
        assertThat( publicTool.meta() ).isSameAs( local.meta() );
        assertThat( local.name() ).isEqualTo( "query" );
        assertThat( catalog.find( context, publicTool.name() ).definition() ).isEqualTo( publicTool );
    }

    @Test
    void escapes_delimiters_escape_sequences_and_invalid_characters_without_collisions()
    {
        assertThat( McpNames.qualify( DescriptorKey.from( "app:é" ) ) ).isEqualTo( "app___x00e9" );
        started( "app" );
        tools( "app", loaded( "app:b__c" ), loaded( "app:b_u_uc" ), loaded( "app:Echo" ), loaded( "app:echo" ),
               loaded( "app:_x00e9" ), loaded( "app:_b" ) );
        sharedCatalog.refresh();
        assertThat( catalog.list( context, null ).tools() ).extracting( Tool::name )
            .containsExactlyInAnyOrder( "app__b_u_uc", "app__b_uu_uuc", "app__Echo", "app__echo", "app___ux00e9", "app___ub" )
            .doesNotHaveDuplicates().allMatch( name -> name.matches( "[A-Za-z0-9_.-]{1,128}" ) );
    }

    @Test
    void escapes_application_component()
    {
        started( "my_app" );
        tools( "my_app", loaded( "my_app:t" ) );
        sharedCatalog.refresh();
        assertThat( catalog.list( context, null ).tools() ).extracting( Tool::name ).containsExactly( "my_uapp__t" );
    }

    @Test
    void accepts_128_characters_and_excludes_application_with_oversized_names()
    {
        final var installed = Applications.from( app( "a", true ), app( "b", true ) );
        when( applications.getInstalledApplications() ).thenReturn( installed );
        tools( "b", loaded( "b:t" ) );
        final var accepted = "t" + "_".repeat( 62 );
        tools( "a", loaded( "a:" + accepted ) );
        sharedCatalog.refresh();
        assertThat( catalog.list( context, null ).tools().getFirst().name() ).hasSize( 128 );

        final var oversized = "_".repeat( 63 );
        tools( "a", loaded( "a:" + oversized ) );
        sharedCatalog.refresh();
        assertThat( catalog.list( context, null ).tools() ).extracting( Tool::name ).containsExactly( "b__t" );
        assertThat( catalog.find( context, "a__" + oversized ) ).isNull();
        assertThat( catalog.find( context, "b__t" ) ).isNotNull();
        assertThat( warned( "a" ) ).isInstanceOf( IllegalArgumentException.class )
            .hasMessageContainingAll( "a:" + oversized, "129", "maximum is 128", "Shorten" );
    }

    @Test
    void counts_escaped_length_for_limit()
    {
        started( "a" );
        tools( "a", loaded( "a:" + "_".repeat( 63 ) ) );
        sharedCatalog.refresh();
        assertThat( catalog.list( context, null ).tools() ).isEmpty();
        assertThat( warned( "a" ) ).hasMessageContainingAll( "a:_", "129", "maximum is 128" );
    }

    @Test
    void binds_original_key_and_preserves_nullable_arguments()
    {
        started( "app" );
        tools( "app", loaded( "app:local_name" ) );
        sharedCatalog.refresh();
        final var arguments = new LinkedHashMap<String, @Nullable Object>();
        arguments.put( "value", null );
        final var key = DescriptorKey.from( "app:local_name" );
        when( executor.execute( key, arguments ) ).thenReturn( Map.of( "content", List.of() ) );

        final var binding = catalog.find( context, "app__local_uname" );
        assertThat( binding ).isNotNull();
        assertThat( call( binding, CallToolRequest.builder( binding.definition().name() ).arguments( arguments ).build() ).isError() )
            .isNotEqualTo( true );
        verify( executor ).execute( key, arguments );
    }

    @Test
    void normalizes_absent_arguments_through_adapter()
    {
        started( "app" );
        tools( "app", loaded( "app:t" ) );
        sharedCatalog.refresh();
        when( executor.execute( DescriptorKey.from( "app:t" ), Map.of() ) ).thenReturn( Map.of( "content", List.of() ) );
        final var binding = catalog.find( context, "app__t" );
        assertThat( call( binding, CallToolRequest.builder( "app__t" ).build() ).isError() ).isNotEqualTo( true );
        verify( executor ).execute( DescriptorKey.from( "app:t" ), Map.of() );
    }

    @Test
    void validates_arguments_through_adapter_before_execution()
    {
        started( "app" );
        tools( "app", loaded( "app", Tool.builder( "t", Map.of( "type", "object", "required", List.of( "value" ) ) )
                                                   .build() ) );
        sharedCatalog.refresh();
        final var binding = catalog.find( context, "app__t" );
        assertThat( call( binding, CallToolRequest.builder( "app__t" ).build() ).isError() ).isTrue();
        verifyNoInteractions( executor );
    }

    @Test
    void observes_app_lifecycle_and_reloaded_descriptors_after_refresh()
    {
        final var app = app( "app", true );
        when( applications.getInstalledApplications() ).thenReturn( Applications.from( app ) );
        tools( "app", loaded( "app:before" ) );
        sharedCatalog.refresh();
        assertThat( catalog.find( context, "app__before" ) ).isNotNull();
        tools( "app", loaded( "app:after" ) );
        sharedCatalog.refresh();
        assertThat( catalog.find( context, "app__before" ) ).isNull();
        assertThat( catalog.find( context, "app__after" ) ).isNotNull();
        when( app.isStarted() ).thenReturn( false );
        sharedCatalog.refresh();
        assertThat( catalog.find( context, "app__after" ) ).isNull();
        assertThat( catalog.list( context, null ).tools() ).isEmpty();
        when( applications.getInstalledApplications() ).thenReturn( Applications.empty() );
        sharedCatalog.refresh();
        assertThat( catalog.list( context, null ).tools() ).isEmpty();
    }

    @Test
    void rejects_cursor_and_returns_null_for_unknown_names()
    {
        assertThatThrownBy( () -> catalog.list( context, "unknown" ) ).isInstanceOf( McpException.class )
            .hasMessageContaining( "Unknown tools cursor" );
        verifyNoInteractions( applications, descriptors, executor );
        started( "app" );
        tools( "app", loaded( "app:t" ) );
        sharedCatalog.refresh();
        assertThat( catalog.find( context, "t" ) ).isNull();
        assertThat( catalog.find( context, "app__T" ) ).isNull();
        assertThat( catalog.find( context, "app__missing" ) ).isNull();
        assertThat( catalog.find( context, "app__t" ) ).isNotNull();
    }

    @Test
    void broken_tools_are_excluded_and_logged_with_actionable_cause_while_others_list_and_call()
    {
        final var installed = Applications.from( app( "app", true ), app( "other", true ) );
        when( applications.getInstalledApplications() ).thenReturn( installed );
        final var failure = new IllegalArgumentException( "Invalid MCP descriptor app:/mcp/tool/broken/broken.yaml: invalid inputSchema" );
        when( descriptors.getLoadedByApplication( ApplicationKey.from( "app" ) ) ).thenThrow( failure );
        tools( "other", loaded( "other:t" ) );
        when( executor.execute( DescriptorKey.from( "other:t" ), Map.of() ) ).thenReturn( Map.of( "content", List.of() ) );
        sharedCatalog.refresh();

        assertThat( catalog.list( context, null ).tools() ).extracting( Tool::name ).containsExactly( "other__t" );
        assertThat( catalog.find( context, "app__t" ) ).isNull();
        final var other = catalog.find( context, "other__t" );
        assertThat( call( other, CallToolRequest.builder( "other__t" ).build() ).isError() ).isNotEqualTo( true );
        assertThat( warned( "app" ) ).isSameAs( failure ).hasMessageContainingAll( "/mcp/tool/broken/broken.yaml", "invalid inputSchema" );
        verify( executor ).execute( DescriptorKey.from( "other:t" ), Map.of() );
    }

    @Test
    void unchanged_snapshot_reuses_binding_instances()
    {
        started( "app" );
        tools( "app", loaded( "app:t" ) );
        sharedCatalog.refresh();
        final var snapshot = sharedCatalog.snapshot();
        final var binding = catalog.find( context, "app__t" );
        final var changes = new ArrayList<ServerChange>();
        final var subscription = sharedCatalog.changes().changes().subscribe( changes::add );
        try
        {
            sharedCatalog.refresh();
            tools( "app", loaded( "app:t" ) );
            sharedCatalog.refresh();
            assertThat( sharedCatalog.snapshot() ).isSameAs( snapshot );
            assertThat( catalog.list( context, null ).tools() ).containsExactly( binding.definition() );
            assertThat( catalog.find( context, "app__t" ) ).isSameAs( binding );
            assertThat( changes ).isEmpty();
        }
        finally
        {
            subscription.dispose();
        }
    }

    @Test
    void list_find_and_call_read_the_last_refresh_without_scanning()
    {
        started( "app" );
        tools( "app", loaded( "app:t" ) );
        when( executor.execute( DescriptorKey.from( "app:t" ), Map.of() ) ).thenReturn( Map.of( "content", List.of() ) );
        sharedCatalog.refresh();
        clearInvocations( applications, descriptors );

        final var binding = catalog.find( context, "app__t" );
        assertThat( catalog.list( context, null ).tools() ).containsExactly( binding.definition() );
        assertThat( catalog.find( context, "app__t" ) ).isSameAs( binding );
        assertThat( call( binding, CallToolRequest.builder( "app__t" ).build() ).isError() ).isNotEqualTo( true );
        verify( executor ).execute( DescriptorKey.from( "app:t" ), Map.of() );
        verifyNoInteractions( applications, descriptors );

        tools( "app", loaded( "app:t" ), loaded( "app:added" ) );
        assertThat( catalog.list( context, null ).tools() ).extracting( Tool::name ).containsExactly( "app__t" );
        assertThat( catalog.find( context, "app__added" ) ).isNull();
        assertThat( catalog.find( context, "app__t" ) ).isSameAs( binding );
        assertThat( call( binding, CallToolRequest.builder( "app__t" ).build() ).isError() ).isNotEqualTo( true );
        verifyNoInteractions( applications, descriptors );

        sharedCatalog.refresh();
        assertThat( catalog.list( context, null ).tools() ).extracting( Tool::name ).containsExactly( "app__added", "app__t" );
        assertThat( catalog.find( context, "app__added" ) ).isNotNull();
        assertThat( catalog.find( context, "app__t" ) ).isNotSameAs( binding );
        verify( applications ).getInstalledApplications();
        verify( descriptors ).getLoadedByApplication( ApplicationKey.from( "app" ) );
        verifyNoMoreInteractions( applications, descriptors );
    }

    @Test
    void descriptor_update_rebuilds_binding_instances()
    {
        started( "app" );
        tools( "app", loaded( "app:t" ) );
        sharedCatalog.refresh();
        final var snapshot = sharedCatalog.snapshot();
        final var binding = catalog.find( context, "app__t" );

        tools( "app", loaded( "app", Tool.builder( "t", Map.of() ).description( "updated" ).build() ) );
        sharedCatalog.refresh();

        final var updated = catalog.find( context, "app__t" );
        assertThat( sharedCatalog.snapshot() ).isNotSameAs( snapshot );
        assertThat( updated ).isNotSameAs( binding );
        assertThat( updated.definition().description() ).isEqualTo( "updated" );
        assertThat( catalog.list( context, null ).tools() ).containsExactly( updated.definition() );
        assertThat( catalog.find( context, "app__t" ) ).isSameAs( updated );
    }

    @Test
    void broken_contribution_does_not_serve_cached_binding()
    {
        started( "app" );
        tools( "app", loaded( "app:t" ) );
        sharedCatalog.refresh();
        final var binding = catalog.find( context, "app__t" );
        final var failure = new IllegalArgumentException( "broken descriptor" );
        when( descriptors.getLoadedByApplication( ApplicationKey.from( "app" ) ) ).thenThrow( failure );
        sharedCatalog.refresh();

        assertThat( catalog.list( context, null ).tools() ).isEmpty();
        assertThat( catalog.find( context, "app__t" ) ).isNull();
        assertThatThrownBy( () -> call( binding, CallToolRequest.builder( "app__t" ).build() ) )
            .isInstanceOf( McpException.class ).hasMessageContaining( "no longer available" );
        verifyNoInteractions( executor );
    }

    @Test
    void first_discovery_notifies_an_already_connected_listener()
    {
        started( "app" );
        tools( "app", loaded( "app:t" ) );
        final var changes = new ArrayList<ServerChange>();
        final var subscription = sharedCatalog.changes().changes().subscribe( changes::add );
        try
        {
            sharedCatalog.refresh();
            sharedCatalog.refresh();
            assertThat( changes ).containsExactly( new ServerChange.ToolsListChanged() );
        }
        finally
        {
            subscription.dispose();
        }
    }

    @Test
    void observes_refresh_changes_and_publishes_state_before_notification()
    {
        started( "app" );
        tools( "app", loaded( "app:before" ) );
        sharedCatalog.refresh();
        final var observed = new ArrayList<List<String>>();
        final var subscription = sharedCatalog.changes().changes().subscribe( change -> {
            assertThat( change ).isEqualTo( new ServerChange.ToolsListChanged() );
            observed.add( catalog.list( context, null ).tools().stream().map( Tool::name ).toList() );
        } );
        try
        {
            tools( "app", loaded( "app:after" ) );
            sharedCatalog.refresh();
            tools( "app", loaded( "app:last" ), loaded( "app:first" ) );
            sharedCatalog.refresh();
            tools( "app", loaded( "app:first" ), loaded( "app:last" ) );
            sharedCatalog.refresh();
            when( applications.getInstalledApplications() ).thenReturn( Applications.empty() );
            sharedCatalog.refresh();
            sharedCatalog.refresh();
            assertThat( observed ).containsExactly( List.of( "app__after" ), List.of( "app__first", "app__last" ), List.of() );
        }
        finally
        {
            subscription.dispose();
        }
    }

    @Test
    void compares_every_tool_definition_field()
    {
        started( "app" );
        final var base = Tool.builder( "t", Map.of() ).build();
        final var variants = List.of(
            Tool.builder( "t", Map.of() ).title( "Title" ).build(),
            Tool.builder( "t", Map.of() ).description( "Description" ).build(),
            Tool.builder( "t", Map.of( "type", "object" ) ).build(),
            Tool.builder( "t", Map.of() ).outputSchema( Map.of( "type", "object" ) ).build(),
            Tool.builder( "t", Map.of() ).annotations( ToolAnnotations.builder().readOnlyHint( true ).build() ).build(),
            Tool.builder( "t", Map.of() ).meta( Map.of( "value", 42 ) ).build(),
            Tool.builder( "t", Map.of() ).icons( List.of( Icon.builder( "https://example.com/icon.svg" ).build() ) ).build() );
        tools( "app", loaded( "app", base ) );
        sharedCatalog.refresh();
        final var changes = new ArrayList<ServerChange>();
        final var subscription = sharedCatalog.changes().changes().subscribe( changes::add );
        try
        {
            for ( var variant : variants )
            {
                tools( "app", loaded( "app", variant ) );
                sharedCatalog.refresh();
                tools( "app", loaded( "app", base ) );
                sharedCatalog.refresh();
            }
            assertThat( changes ).hasSize( variants.size() * 2 ).containsOnly( new ServerChange.ToolsListChanged() );
        }
        finally
        {
            subscription.dispose();
        }
    }

    @Test
    void broken_application_does_not_hide_other_removals_and_recovery()
    {
        final var broken = app( "broken", true );
        final var removed = app( "removed", true );
        when( applications.getInstalledApplications() ).thenReturn( Applications.from( broken, removed ) );
        tools( "broken", loaded( "broken:t" ) );
        tools( "removed", loaded( "removed:t" ) );
        sharedCatalog.refresh();
        final var binding = catalog.find( context, "removed__t" );
        final var changes = new ArrayList<ServerChange>();
        final var subscription = sharedCatalog.changes().changes().subscribe( changes::add );
        try
        {
            when( descriptors.getLoadedByApplication( ApplicationKey.from( "broken" ) ) )
                .thenThrow( new IllegalArgumentException( "broken descriptor" ) );
            assertDoesNotThrow( sharedCatalog::refresh );
            assertThat( changes ).hasSize( 1 );
            assertThat( catalog.list( context, null ).tools() ).extracting( Tool::name ).containsExactly( "removed__t" );
            when( removed.isStarted() ).thenReturn( false );
            assertDoesNotThrow( sharedCatalog::refresh );
            assertThatThrownBy( () -> call( binding, CallToolRequest.builder( "removed__t" ).build() ) )
                .isInstanceOf( McpException.class ).hasMessageContaining( "no longer available" );
            assertThat( changes ).hasSize( 2 );
            assertThat( warned( "broken" ) ).hasMessage( "broken descriptor" );
            when( applications.getInstalledApplications() ).thenReturn( Applications.empty() );
            sharedCatalog.refresh();
            assertThat( catalog.list( context, null ).tools() ).isEmpty();
            tools( "broken", loaded( "broken:fixed" ) );
            when( applications.getInstalledApplications() ).thenReturn( Applications.from( broken ) );
            sharedCatalog.refresh();
            assertThat( changes ).hasSize( 3 );
            assertThat( catalog.find( context, "broken__fixed" ) ).isNotNull();
            verifyNoInteractions( executor );
        }
        finally
        {
            subscription.dispose();
        }
    }

    @Test
    void retained_bindings_reject_removed_and_changed_definitions()
    {
        started( "app" );
        tools( "app", loaded( "app:t" ) );
        sharedCatalog.refresh();
        final var binding = catalog.find( context, "app__t" );
        tools( "app", loaded( "app", Tool.builder( "t", Map.of() ).description( "changed" ).build() ) );
        sharedCatalog.refresh();
        assertThatThrownBy( () -> call( binding, CallToolRequest.builder( "app__t" ).build() ) )
            .isInstanceOf( McpException.class ).hasMessageContaining( "no longer available" );
        when( applications.getInstalledApplications() ).thenReturn( Applications.empty() );
        sharedCatalog.refresh();
        assertThatThrownBy( () -> call( binding, CallToolRequest.builder( "app__t" ).build() ) )
            .isInstanceOf( McpException.class ).hasMessageContaining( "no longer available" );
        verifyNoInteractions( executor );
    }

    @Test
    void scope_changes_refresh_the_inventory_and_invalidate_retained_bindings()
    {
        final var shared = new McpCatalog( descriptors, applications, XpScopes::all );
        final var repository = new McpToolCatalog( shared, executor );
        started( "app" );
        final var tool = loaded( "app:t" );
        assertThat( tool.scope() ).isEmpty();
        tools( "app", tool );
        shared.refresh();
        final var binding = repository.find( context, "app__t" );
        assertThat( binding ).isNotNull();
        final var baseline = shared.snapshot();
        final var scope = XpScopes.read( XpScopes.APP );

        tools( "app", new LoadedMcpTool( tool.descriptor(), tool.tool(), Optional.of( scope ) ) );
        shared.refresh();
        assertThat( shared.snapshot() ).isNotSameAs( baseline );
        assertThat( shared.scopes() ).containsExactly( scope );
        assertThat( repository.list( context, null ).tools() ).containsExactly( binding.definition() );
        assertThatThrownBy( () -> call( binding, CallToolRequest.builder( "app__t" ).build() ) )
            .isInstanceOf( McpException.class ).hasMessageContaining( "no longer available" );
        assertThatThrownBy( () -> repository.find( context, "app__t" ) )
            .isInstanceOfSatisfying( InsufficientScope.class, error -> {
                assertThat( error.error().code() ).isEqualTo( InsufficientScope.CODE );
                assertThat( error.scope() ).isEqualTo( scope );
                assertThat( error ).hasMessageContaining( scope );
            } );
        verifyNoInteractions( executor );
    }

    @Test
    void script_execution_does_not_hold_repository_lock()
    {
        started( "app" );
        tools( "app", loaded( "app:t" ) );
        sharedCatalog.refresh();
        final var binding = catalog.find( context, "app__t" );
        try ( var worker = Executors.newSingleThreadExecutor() )
        {
            when( executor.execute( DescriptorKey.from( "app:t" ), Map.of() ) ).thenAnswer( invocation -> {
                assertDoesNotThrow( () -> worker.submit( () -> {
                    sharedCatalog.refresh();
                    assertThat( catalog.list( context, null ).tools() ).hasSize( 1 );
                    assertThat( catalog.find( context, "app__t" ) ).isSameAs( binding );
                } ).get( 5, TimeUnit.SECONDS ) );
                return Map.of( "content", List.of() );
            } );
            assertThat( call( binding, CallToolRequest.builder( "app__t" ).build() ).isError() ).isNotEqualTo( true );
        }
    }

    private Throwable warned( final String application )
    {
        final var failure = ArgumentCaptor.forClass( Object.class );
        verify( log ).warn( anyString(), eq( ApplicationKey.from( application ) ), failure.capture() );
        return (Throwable) failure.getValue();
    }

    private void started( final String key )
    {
        final var installed = Applications.from( app( key, true ) );
        when( applications.getInstalledApplications() ).thenReturn( installed );
    }

    private void tools( final String app, final LoadedMcpTool... tools )
    {
        doReturn( List.of( tools ) ).when( descriptors ).getLoadedByApplication( ApplicationKey.from( app ) );
    }

    private static Application app( final String key, final boolean started )
    {
        final var app = mock( Application.class );
        when( app.getKey() ).thenReturn( ApplicationKey.from( key ) );
        when( app.isStarted() ).thenReturn( started );
        return app;
    }

    private CallToolResult call( final McpSyncTool binding, final CallToolRequest request )
    {
        final var response = binding.handler().call( context, request );
        assertThat( response ).isInstanceOf( McpSyncResponse.Result.class );
        return (CallToolResult) ( (McpSyncResponse.Result<CallToolOutcome>) response ).result();
    }
}
