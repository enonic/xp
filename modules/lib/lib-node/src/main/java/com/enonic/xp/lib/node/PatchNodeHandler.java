package com.enonic.xp.lib.node;

import com.enonic.xp.branch.Branches;
import com.enonic.xp.lib.node.mapper.PatchNodeResultMapper;
import com.enonic.xp.node.PatchNodeParams;
import com.enonic.xp.script.ScriptValue;

@SuppressWarnings("unused")
public final class PatchNodeHandler
    extends AbstractNodeHandler
{
    private final NodeKey nodeKey;

    private final Branches branches;

    private final ScriptValue editor;

    private PatchNodeHandler( final Builder builder )
    {
        super( builder );
        this.nodeKey = builder.key;
        this.branches = builder.branches;
        this.editor = builder.editor;
    }

    public static Builder create()
    {
        return new Builder();
    }

    @Override
    public Object execute()
    {
        final PatchNodeParams.Builder params =
            PatchNodeParams.create().branches( this.branches ).editor( NodeHandlerUtils.createEditor( this.editor ) );
        NodeHandlerUtils.applyKey( this.nodeKey, params::id, params::path );

        return new PatchNodeResultMapper( this.nodeService.patch( params.build() ) );
    }

    public static final class Builder
        extends AbstractNodeHandler.Builder<Builder>
    {
        private NodeKey key;

        private Branches branches;

        private ScriptValue editor;

        private Builder()
        {
        }

        public Builder key( final NodeKey key )
        {
            this.key = key;
            return this;
        }

        public Builder branches( final Branches branches )
        {
            this.branches = branches;
            return this;
        }

        public Builder editor( final ScriptValue editor )
        {
            this.editor = editor;
            return this;
        }

        public PatchNodeHandler build()
        {
            return new PatchNodeHandler( this );
        }
    }
}
