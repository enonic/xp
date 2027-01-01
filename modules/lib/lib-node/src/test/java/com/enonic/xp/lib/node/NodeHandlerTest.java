package com.enonic.xp.lib.node;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.core.internal.cache.ScopedCache;
import com.enonic.xp.node.NodeCache;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeNotFoundException;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.script.ScriptValue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NodeHandlerTest
{
    @Test
    void node_to_change_is_read_uncached()
    {
        assertThat( isReadCached( handler -> handler.update( mock( ScriptValue.class ), "nodeid" ) ) ).isFalse();
        final PatchNodeHandlerParams patchParams = new PatchNodeHandlerParams();
        patchParams.setKey( "nodeid" );
        patchParams.setEditor( mock( ScriptValue.class ) );
        assertThat( isReadCached( handler -> handler.patch( patchParams ) ) ).isFalse();
    }

    private static boolean isReadCached( final Consumer<NodeHandler> operation )
    {
        final NodeService nodeService = mock( NodeService.class );
        final AtomicBoolean cached = new AtomicBoolean();
        when( nodeService.getById( any( NodeId.class ) ) ).thenAnswer( _ -> {
            ScopedCache.remember( "repo", "probe", true );
            cached.set( ScopedCache.find( "repo", "probe" ).isPresent() );
            throw new NodeNotFoundException( "missing" );
        } );
        final NodeHandler handler = new NodeHandler( ContextBuilder.create().build(), nodeService );

        NodeCache.cached( "repo", () -> {
            assertThatThrownBy( () -> operation.accept( handler ) ).isInstanceOf( NodeNotFoundException.class );
            return null;
        } );
        return cached.get();
    }
}
