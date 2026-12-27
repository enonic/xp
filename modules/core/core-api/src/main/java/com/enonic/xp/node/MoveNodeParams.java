package com.enonic.xp.node;

import java.util.Optional;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.google.common.base.Preconditions;

import static java.util.Objects.requireNonNull;
import static java.util.Objects.requireNonNullElse;


public final class MoveNodeParams
{
    private final NodeId nodeId;

    private final NodeName newName;

    private final NodePath newParentPath;

    private final InsertManualStrategy insertManualStrategy;

    private final @Nullable NodeId insertBefore;

    private final @Nullable NodeId insertAfter;

    private final VersionAttributesResolver versionAttributesResolver;

    private final MoveNodeListener moveListener;

    private final NodeDataProcessor processor;

    private final RefreshMode refresh;

    private MoveNodeParams( final Builder builder )
    {
        this.nodeId = requireNonNull( builder.nodeId, "nodeId is required" );
        this.newName = builder.newName;
        this.newParentPath = builder.newParentPath;
        this.insertBefore = builder.insertBefore;
        this.insertAfter = builder.insertAfter;
        this.insertManualStrategy = InsertManualStrategy.resolve( builder.insertManualStrategy, this.insertBefore, this.insertAfter );
        this.versionAttributesResolver = builder.versionAttributesResolver;
        this.moveListener = builder.moveListener;
        this.processor = requireNonNullElse( builder.processor, ( n, p ) -> n );
        this.refresh = builder.refresh;
    }

    public static Builder create()
    {
        return new Builder();
    }

    public NodeId getNodeId()
    {
        return nodeId;
    }

    public NodeName getNewNodeName()
    {
        return newName;
    }

    public NodePath getNewParentPath()
    {
        return newParentPath;
    }

    /**
     * Returns the strategy for placing the node under manual ordering when it moves to a different parent.
     * By default, a supplied sibling selects {@link InsertManualStrategy#MANUAL}. A request without a sibling
     * defaults to {@link InsertManualStrategy#FIRST}.
     */
    @NullMarked
    public InsertManualStrategy getInsertManualStrategy()
    {
        return insertManualStrategy;
    }

    /**
     * Returns the sibling immediately after the new position in the destination, if supplied.
     */
    @NullMarked
    public Optional<NodeId> getInsertBefore()
    {
        return Optional.ofNullable( insertBefore );
    }

    /**
     * Returns the sibling immediately before the new position in the destination, if supplied.
     */
    @NullMarked
    public Optional<NodeId> getInsertAfter()
    {
        return Optional.ofNullable( insertAfter );
    }

    public VersionAttributesResolver getVersionAttributesResolver()
    {
        return versionAttributesResolver;
    }

    public MoveNodeListener getMoveListener()
    {
        return moveListener;
    }

    public NodeDataProcessor getProcessor()
    {
        return processor;
    }

    public RefreshMode getRefresh()
    {
        return refresh;
    }

    public static final class Builder
    {
        private NodeId nodeId;

        private NodeName newName;

        private NodePath newParentPath;

        private @Nullable InsertManualStrategy insertManualStrategy;

        private @Nullable NodeId insertBefore;

        private @Nullable NodeId insertAfter;

        private VersionAttributesResolver versionAttributesResolver;

        private MoveNodeListener moveListener;

        private NodeDataProcessor processor;

        private RefreshMode refresh;

        private Builder()
        {
        }

        public Builder nodeId( final NodeId nodeId )
        {
            this.nodeId = nodeId;
            return this;
        }

        public Builder newName( final NodeName nodeName )
        {
            this.newName = nodeName;
            return this;
        }

        public Builder newParentPath( final NodePath parentPath )
        {
            this.newParentPath = parentPath;
            return this;
        }

        /**
         * Sets the strategy for placing the node under manual ordering when it moves to a different parent.
         * {@link InsertManualStrategy#MANUAL} requires a sibling in the destination.
         */
        @NullMarked
        public Builder insertManualStrategy( final InsertManualStrategy insertManualStrategy )
        {
            this.insertManualStrategy = requireNonNull( insertManualStrategy, "insertManualStrategy is required" );
            return this;
        }

        /**
         * Places the moved node immediately before the specified keyed sibling in the destination parent under
         * order-key sorting. Supplying a sibling selects {@link InsertManualStrategy#MANUAL}.
         */
        @NullMarked
        public Builder insertBefore( final NodeId siblingId )
        {
            this.insertBefore = requireNonNull( siblingId, "siblingId is required" );
            return this;
        }

        /**
         * Places the moved node immediately after the specified keyed sibling in the destination parent under
         * order-key sorting. Supplying a sibling selects {@link InsertManualStrategy#MANUAL}.
         */
        @NullMarked
        public Builder insertAfter( final NodeId siblingId )
        {
            this.insertAfter = requireNonNull( siblingId, "siblingId is required" );
            return this;
        }

        public Builder versionAttributesResolver( final VersionAttributesResolver versionAttributesResolver )
        {
            this.versionAttributesResolver = versionAttributesResolver;
            return this;
        }

        public Builder moveListener( final MoveNodeListener moveListener )
        {
            this.moveListener = moveListener;
            return this;
        }

        public Builder processor( final NodeDataProcessor processor )
        {
            this.processor = processor;
            return this;
        }

        public Builder refresh( final RefreshMode refresh )
        {
            this.refresh = refresh;
            return this;
        }

        /**
         * Builds a move request with at least a new name or a new parent path. Manual placement requires exactly
         * one sibling in the destination.
         */
        public MoveNodeParams build()
        {
            Preconditions.checkArgument( this.newName != null || this.newParentPath != null, "nodeName or parentPath is required" );
            InsertManualStrategy.validateSiblingPlacement( insertManualStrategy, insertBefore, insertAfter );
            Preconditions.checkArgument( insertManualStrategy != InsertManualStrategy.MANUAL || insertBefore != null || insertAfter != null,
                                         "MANUAL insertion requires insertBefore or insertAfter" );
            return new MoveNodeParams( this );
        }
    }
}
