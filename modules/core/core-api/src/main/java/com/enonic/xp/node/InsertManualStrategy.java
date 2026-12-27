package com.enonic.xp.node;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.google.common.base.Preconditions;

import com.enonic.xp.index.ChildOrder;

import static java.util.Objects.requireNonNullElse;

/**
 * Controls where a node is inserted under {@link ChildOrder#orderKeyOrder() order-key sorting} or legacy numeric
 * manual ordering.
 */
public enum InsertManualStrategy
{
    /** Inserts before all siblings with order keys or at the beginning of a legacy numeric manual order. */
    FIRST,

    /** Inserts after all siblings with order keys or at the end of a legacy numeric manual order. */
    LAST,

    /**
     * Under order-key sorting, places the node before or after a supplied keyed sibling. When present, the closest
     * keyed sibling on that side sets the other bound for the new position.
     * Legacy numeric creation and import use a supplied numeric position.
     */
    MANUAL,

    /**
     * Assigns an order key without querying sibling positions. The position among siblings may vary.
     * Use {@link #FIRST}, {@link #LAST}, or {@link #MANUAL} with legacy numeric manual ordering.
     */
    AUTO;

    /**
     * Validates the supplied sibling placement against the selected strategy.
     */
    @NullMarked
    static void validateSiblingPlacement( final @Nullable InsertManualStrategy strategy, final @Nullable NodeId insertBefore,
                                          final @Nullable NodeId insertAfter )
    {
        Preconditions.checkArgument( insertBefore == null || insertAfter == null, "Specify only one of insertBefore and insertAfter" );
        Preconditions.checkArgument( strategy == null || strategy == MANUAL || ( insertBefore == null && insertAfter == null ),
                                     "insertBefore and insertAfter require MANUAL insertion" );
    }

    /**
     * Uses the selected strategy or defaults to manual placement with a sibling and first placement otherwise.
     */
    @NullMarked
    static InsertManualStrategy resolve( final @Nullable InsertManualStrategy strategy, final @Nullable NodeId insertBefore,
                                         final @Nullable NodeId insertAfter )
    {
        return requireNonNullElse( strategy, insertBefore != null || insertAfter != null ? MANUAL : FIRST );
    }
}
