package com.enonic.xp.node;

import org.jspecify.annotations.Nullable;

import com.google.common.base.Preconditions;

import com.enonic.xp.index.ChildOrder;

import static java.util.Objects.requireNonNull;

/**
 * A child to reposition among its siblings. With {@link ChildOrder#orderKeyOrder() order-key sorting},
 * use {@code moveBefore} with the current first sibling, {@code moveAfter} with the current last sibling, or both
 * with adjacent siblings to move into their gap. Legacy numeric ordering uses {@code moveBefore} or appends
 * when no sibling is supplied.
 */
public final class ReorderChildNodeParams
{
    private final NodeId nodeId;

    private final @Nullable NodeId moveBefore;

    private final @Nullable NodeId moveAfter;

    private ReorderChildNodeParams( Builder builder )
    {
        nodeId = builder.nodeId;
        moveBefore = builder.moveBefore;
        moveAfter = builder.moveAfter;
    }

    /**
     * Returns the ID of the child to reposition.
     */
    public NodeId getNodeId()
    {
        return nodeId;
    }

    /**
     * Returns the ID of the sibling immediately after the new position, if supplied.
     */
    public @Nullable NodeId getMoveBefore()
    {
        return moveBefore;
    }

    /**
     * Returns the ID of the sibling immediately before the new position, if supplied.
     */
    public @Nullable NodeId getMoveAfter()
    {
        return moveAfter;
    }

    /**
     * Creates a builder for a child repositioning request.
     */
    public static Builder create()
    {
        return new Builder();
    }

    /**
     * Builds a request to reposition one child.
     */
    public static final class Builder
    {
        private NodeId nodeId;

        private @Nullable NodeId moveBefore;

        private @Nullable NodeId moveAfter;

        private Builder()
        {
        }

        /**
         * Sets the ID of the child to reposition.
         */
        public Builder nodeId( NodeId nodeId )
        {
            this.nodeId = nodeId;
            return this;
        }

        /**
         * Sets the ID of the sibling immediately after the new position.
         */
        public Builder moveBefore( @Nullable NodeId moveBefore )
        {
            this.moveBefore = moveBefore;
            return this;
        }

        /**
         * Sets the ID of the sibling immediately before the new position under
         * {@link ChildOrder#orderKeyOrder() order-key sorting}.
         */
        public Builder moveAfter( final @Nullable NodeId moveAfter )
        {
            this.moveAfter = moveAfter;
            return this;
        }

        /**
         * Returns the validated repositioning request.
         */
        public ReorderChildNodeParams build()
        {
            requireNonNull( nodeId, "nodeId is required" );
            Preconditions.checkArgument( !nodeId.equals( moveBefore ), "nodeId and moveBefore must be different" );
            Preconditions.checkArgument( !nodeId.equals( moveAfter ), "The sibling must differ from the moved node" );
            Preconditions.checkArgument( moveBefore == null || !moveBefore.equals( moveAfter ),
                                         "moveBefore and moveAfter must be different" );
            return new ReorderChildNodeParams( this );
        }
    }
}
