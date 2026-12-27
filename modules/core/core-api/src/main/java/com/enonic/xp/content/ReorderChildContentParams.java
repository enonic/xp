package com.enonic.xp.content;

import org.jspecify.annotations.Nullable;

import com.google.common.base.Preconditions;

import com.enonic.xp.index.ChildOrder;

import static java.util.Objects.requireNonNull;

/**
 * A child to reposition among its siblings. With {@link ChildOrder#orderKeyOrder() order-key sorting},
 * use {@code contentToMoveBefore} with the current first sibling, {@code contentToMoveAfter} with the current last
 * sibling, or both with adjacent siblings to move into their gap. Legacy numeric ordering uses
 * {@code contentToMoveBefore} or appends when no sibling is supplied.
 */
public final class ReorderChildContentParams
{
    private final ContentId contentToMove;

    private final @Nullable ContentId contentToMoveBefore;

    private final @Nullable ContentId contentToMoveAfter;

    private ReorderChildContentParams( final Builder builder )
    {
        contentToMove = builder.contentToMove;
        contentToMoveBefore = builder.contentToMoveBefore;
        contentToMoveAfter = builder.contentToMoveAfter;
    }

    /**
     * Returns the ID of the child to reposition.
     */
    public ContentId getContentToMove()
    {
        return contentToMove;
    }

    /**
     * Returns the ID of the sibling immediately after the new position, if supplied.
     */
    public @Nullable ContentId getContentToMoveBefore()
    {
        return contentToMoveBefore;
    }

    /**
     * Returns the ID of the sibling immediately before the new position, if supplied.
     */
    public @Nullable ContentId getContentToMoveAfter()
    {
        return contentToMoveAfter;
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
        private ContentId contentToMove;

        private @Nullable ContentId contentToMoveBefore;

        private @Nullable ContentId contentToMoveAfter;

        private Builder()
        {
        }

        /**
         * Sets the ID of the child to reposition.
         */
        public Builder contentToMove( ContentId contentToMove )
        {
            this.contentToMove = contentToMove;
            return this;
        }

        /**
         * Sets the ID of the sibling immediately after the new position.
         */
        public Builder contentToMoveBefore( @Nullable ContentId contentToMoveBefore )
        {
            this.contentToMoveBefore = contentToMoveBefore;
            return this;
        }

        /**
         * Sets the ID of the sibling immediately before the new position under
         * {@link ChildOrder#orderKeyOrder() order-key sorting}.
         */
        public Builder contentToMoveAfter( final @Nullable ContentId contentToMoveAfter )
        {
            this.contentToMoveAfter = contentToMoveAfter;
            return this;
        }

        /**
         * Returns the validated repositioning request.
         */
        public ReorderChildContentParams build()
        {
            requireNonNull( contentToMove, "contentToMove is required" );
            Preconditions.checkArgument( !contentToMove.equals( contentToMoveBefore ),
                                         "contentToMove and contentToMoveBefore must be different" );
            Preconditions.checkArgument( !contentToMove.equals( contentToMoveAfter ), "The sibling must differ from the moved content" );
            Preconditions.checkArgument( contentToMoveBefore == null || !contentToMoveBefore.equals( contentToMoveAfter ),
                                         "moveBefore and moveAfter must be different" );
            return new ReorderChildContentParams( this );
        }
    }
}
