package com.enonic.xp.node;


import java.util.ArrayList;
import java.util.List;

import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.index.IndexConfigDocument;


/**
 * Mutable view of a node passed to a {@link NodeEditor}.
 */
public final class EditableNode
{
    public Node source;

    public PropertyTree data;

    public IndexConfigDocument indexConfigDocument;

    public Long manualOrderValue;

    public ChildOrder childOrder;

    public NodeType nodeType;

    /**
     * Binaries to attach to the node, in addition to the binaries given in the parameters of the operation.
     * Each binary must be referenced from {@link #data}.
     */
    public List<BinaryAttachment> binaryAttachments = new ArrayList<>();

    public EditableNode( final Node source )
    {
        this.source = source;
        this.data = source.data().copy();
        this.indexConfigDocument = source.getIndexConfigDocument();
        this.manualOrderValue = source.getManualOrderValue();
        this.childOrder = source.getChildOrder();
        this.nodeType = source.getNodeType();
    }

    public Node build()
    {
        return Node.create( source )
            .data( data )
            .indexConfigDocument( indexConfigDocument )
            .manualOrderValue( manualOrderValue )
            .childOrder( childOrder )
            .nodeType( nodeType )
            .build();
    }
}
