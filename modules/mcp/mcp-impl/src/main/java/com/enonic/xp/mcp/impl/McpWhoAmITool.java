package com.enonic.xp.mcp.impl;

import java.util.List;
import java.util.Map;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.databind.ObjectMapper;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.server.ServerInfo;
import com.enonic.xp.server.internal.WhoAmI;

import io.modelcontextprotocol.modern.McpSchema.Tool;
import io.modelcontextprotocol.modern.McpSchema.ToolAnnotations;
import io.modelcontextprotocol.modern.server.feature.McpSyncTool;

@NullMarked
final class McpWhoAmITool
{
    static final String NAME = "server_whoami";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Map<String, Object> STRING = Map.of( "type", "string" );

    private static final Map<String, Object> STRINGS = Map.of( "type", "array", "items", STRING );

    private static final Tool DEFINITION = Tool.builder( NAME, Map.of( "type", "object", "additionalProperties", false ) )
        .title( "Who am I" )
        .description( "Tells who you are signed in as on this Enonic XP server: your user, the roles your request holds, the " +
                          "access token you came with (its issuer, client, scopes and audience), the actor when someone acts on " +
                          "your behalf, and this server's name and version." )
        .outputSchema( object( Map.of( "user", object( Map.of( "key", STRING, "login", STRING, "displayName", STRING, "email", STRING,
                                                               "idProvider", STRING ), List.of( "key", "login", "idProvider" ) ),
                                       "roles", STRINGS, "actor", STRING,
                                       "accessToken", object( Map.of( "issuer", STRING, "clientId", STRING, "scope", STRINGS,
                                                                      "audience", STRINGS ), List.of( "issuer", "scope", "audience" ) ),
                                       "server", object( Map.of( "version", STRING, "name", STRING ), List.of( "version", "name" ) ) ),
                               List.of( "user", "roles", "server" ) ) )
        .annotations( ToolAnnotations.builder().readOnlyHint( true ).destructiveHint( false ).idempotentHint( true )
                          .openWorldHint( false ).build() )
        .meta( Map.of( "anthropic/alwaysLoad", true ) )
        .build();

    static final McpSyncTool BINDING = McpToolAdapter.bind( DEFINITION, ( name, arguments ) -> result() );

    private McpWhoAmITool()
    {
    }

    private static Map<String, @Nullable Object> result()
    {
        final var whoAmI = WhoAmI.describe( ContextAccessor.current().getAuthInfo(), ServerInfo.get() );
        return Map.of( "content", List.of( Map.of( "type", "text", "text", MAPPER.valueToTree( whoAmI ).toString() ) ),
                       "structuredContent", whoAmI );
    }

    private static Map<String, Object> object( final Map<String, Object> properties, final List<String> required )
    {
        return Map.of( "type", "object", "properties", properties, "required", required );
    }
}
