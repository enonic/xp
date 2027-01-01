package com.enonic.xp.lib.node;

import java.util.function.Consumer;

import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.lib.node.mapper.NodeMapper;
import com.enonic.xp.lib.value.ScriptValueTranslator;
import com.enonic.xp.node.NodeEditor;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.script.ScriptValue;

final class NodeHandlerUtils
{
    private NodeHandlerUtils()
    {
    }

    static NodeEditor createEditor( final ScriptValue editorScript )
    {
        return edit -> {
            final ScriptValue editedNode = editorScript.call( new NodeMapper( edit.source, true ) );

            if ( editedNode == null )
            {
                throw new IllegalArgumentException( "Editor script did not return a value." );
            }

            edit.binaryAttachments.addAll( new BinaryAttachmentsParser().parse( editedNode ).getList() );

            final PropertyTree tree = new ScriptValueTranslator( false ).create( editedNode ).getPropertyTree();
            UpdateNodeExecutor.create().editableNode( edit ).propertyTree( tree ).build().execute();
        };
    }

    static void applyKey( final NodeKey key, final Consumer<NodeId> id, final Consumer<NodePath> path )
    {
        if ( key.isId() )
        {
            id.accept( key.getAsNodeId() );
        }
        else
        {
            path.accept( key.getAsPath() );
        }
    }
}
