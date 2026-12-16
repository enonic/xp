package com.enonic.xp.mcp.impl;

import java.util.List;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AccessTokenInfo;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.server.ServerInfo;
import com.enonic.xp.server.internal.WhoAmI;

import io.modelcontextprotocol.modern.McpSchema.CallToolOutcome;
import io.modelcontextprotocol.modern.McpSchema.CallToolRequest;
import io.modelcontextprotocol.modern.McpSchema.CallToolResult;
import io.modelcontextprotocol.modern.McpSchema.TextContent;
import io.modelcontextprotocol.modern.server.McpRequestContext;
import io.modelcontextprotocol.modern.server.McpSyncResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@NullMarked
class McpWhoAmIToolTest
{
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final AuthenticationInfo FULL = AuthenticationInfo.create()
        .user( User.create().key( PrincipalKey.from( "user:system:alice" ) ).login( "alice" ).displayName( "Alice" )
                   .email( "alice@example.com" ).build() )
        .principals( RoleKeys.AUTHENTICATED, RoleKeys.ADMIN )
        .actor( PrincipalKey.from( "user:system:ci" ) )
        .accessToken( AccessTokenInfo.create().issuer( "xp" ).clientId( "claude" ).scope( List.of( "read:content" ) )
                          .audience( List.of( "https://example.com/api/system:mcp" ) ).build() )
        .build();

    @Test
    void definition_is_a_read_only_tool_without_arguments_that_clients_load_upfront()
    {
        final var tool = McpWhoAmITool.BINDING.definition();

        assertThat( tool.name() ).isEqualTo( "server_whoami" );
        assertThat( tool.inputSchema() ).containsEntry( "additionalProperties", false ).doesNotContainKey( "properties" );
        assertThat( tool.annotations().readOnlyHint() ).isTrue();
        assertThat( tool.annotations().destructiveHint() ).isFalse();
        assertThat( tool.annotations().idempotentHint() ).isTrue();
        assertThat( tool.annotations().openWorldHint() ).isFalse();
        assertThat( tool.meta() ).containsEntry( "anthropic/alwaysLoad", true );
        assertThat( tool.outputSchema() ).containsEntry( "required", List.of( "user", "roles", "server" ) )
            .doesNotContainKey( "additionalProperties" );
    }

    @Test
    void returns_what_the_whoami_api_returns_for_the_caller()
        throws Exception
    {
        final var result = callAs( FULL );

        final JsonNode expected = MAPPER.valueToTree( WhoAmI.describe( FULL, ServerInfo.get() ) );
        assertThat( result.isError() ).isNotEqualTo( true );
        assertThat( MAPPER.<JsonNode>valueToTree( result.structuredContent() ) ).isEqualTo( expected );
        assertThat( MAPPER.readTree( ( (TextContent) result.content().getFirst() ).text() ) ).isEqualTo( expected );
    }

    @Test
    void returns_a_caller_without_email_actor_or_access_token()
    {
        final var minimal = AuthenticationInfo.create()
            .user( User.create().key( PrincipalKey.from( "user:myidp:bob" ) ).login( "bob" ).build() )
            .principals( RoleKeys.AUTHENTICATED )
            .build();

        final var result = callAs( minimal );

        assertThat( result.isError() ).isNotEqualTo( true );
        assertThat( MAPPER.<JsonNode>valueToTree( result.structuredContent() ) )
            .isEqualTo( MAPPER.valueToTree( WhoAmI.describe( minimal, ServerInfo.get() ) ) );
    }

    @Test
    void fails_without_a_signed_in_user()
    {
        final var result = callAs( AuthenticationInfo.unAuthenticated() );

        assertThat( result.isError() ).isTrue();
        assertThat( result.content() ).singleElement()
            .isInstanceOfSatisfying( TextContent.class, text -> assertThat( text.text() ).startsWith( "MCP tool execution failed" ) );
    }

    private CallToolResult callAs( final AuthenticationInfo authInfo )
    {
        final var context = mock( McpRequestContext.class );
        return ContextBuilder.create().authInfo( authInfo ).build().callWith( () -> {
            final var response = McpWhoAmITool.BINDING.handler().call( context, CallToolRequest.builder( McpWhoAmITool.NAME ).build() );
            assertThat( response ).isInstanceOf( McpSyncResponse.Result.class );
            return (CallToolResult) ( (McpSyncResponse.Result<CallToolOutcome>) response ).result();
        } );
    }
}
