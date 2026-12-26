package com.enonic.xp.lib.node;

import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.lib.node.mapper.NodeMapper;
import com.enonic.xp.lib.value.ScriptValueTranslator;
import com.enonic.xp.lib.value.ScriptValueTranslatorResult;
import com.enonic.xp.node.BinaryAttachments;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeEditor;
import com.enonic.xp.script.ScriptValue;

final class NodeHandlerUtils
{
    private NodeHandlerUtils()
    {
    }

    static NodeEditorInput prepareEditorInput( final Node node, final ScriptValue editorScript, final boolean orderKeyEditable )
    {
        final ScriptValue appliedResult = applyEditor( node, editorScript );

        if ( appliedResult == null )
        {
            throw new IllegalArgumentException( "Editor script did not return a value." );
        }

        final BinaryAttachments attachments = new BinaryAttachmentsParser().parse( appliedResult );
        final NodeEditor nodeEditor = createEditor( appliedResult, orderKeyEditable, node );

        return new NodeEditorInput( nodeEditor, attachments );
    }

    private static ScriptValue applyEditor( final Node node, final ScriptValue editor )
    {
        final NodeMapper nodeMapper = new NodeMapper( node, true );
        return editor.call( nodeMapper );
    }

    private static NodeEditor createEditor( final ScriptValue updatedNode, final boolean orderKeyEditable, final Node editorInputNode )
    {
        return edit -> {
            if ( updatedNode != null )
            {
                final ScriptValueTranslatorResult result = new ScriptValueTranslator( false ).create( updatedNode );
                final PropertyTree tree = result.getPropertyTree();
                UpdateNodeExecutor.create()
                    .editableNode( edit )
                    .propertyTree( tree )
                    .orderKeyEditable( orderKeyEditable, editorInputNode )
                    .build()
                    .execute();
            }
        };
    }
}
