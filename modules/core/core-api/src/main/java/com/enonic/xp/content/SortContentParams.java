package com.enonic.xp.content;

import java.util.List;

import com.google.common.collect.ImmutableList;

import com.enonic.xp.index.ChildOrder;


public final class SortContentParams
{
    private final ContentId contentId;

    private final ChildOrder childOrder;

    private final ChildOrder manualOrderSeed;

    private final ImmutableList<ReorderChildContentParams> reorderChildContents;

    private SortContentParams( Builder builder )
    {
        this.contentId = builder.contentId;
        this.childOrder = builder.childOrder;
        this.manualOrderSeed = builder.manualOrderSeed;
        this.reorderChildContents = builder.reorderChildContents.build();
    }

    public ContentId getContentId()
    {
        return contentId;
    }

    public ChildOrder getChildOrder()
    {
        return childOrder;
    }

    /**
     * @deprecated Under order keys, switching to manual order needs no seeding. Scheduled for removal.
     */
    @Deprecated
    public ChildOrder getManualOrderSeed()
    {
        return manualOrderSeed;
    }

    public List<ReorderChildContentParams> getReorderChildContents()
    {
        return reorderChildContents;
    }

    public static Builder create()
    {
        return new Builder();
    }

    public static final class Builder
    {
        private ContentId contentId;

        private ChildOrder childOrder;

        private ChildOrder manualOrderSeed;

        private final ImmutableList.Builder<ReorderChildContentParams> reorderChildContents = ImmutableList.builder();

        private Builder()
        {
        }

        public Builder contentId( final ContentId contentId )
        {
            this.contentId = contentId;
            return this;
        }

        public Builder childOrder( final ChildOrder childOrder )
        {
            this.childOrder = childOrder;
            return this;
        }

        /**
         * @deprecated Under order keys, switching to manual order needs no seeding. Scheduled for removal.
         */
        @Deprecated
        public Builder manualOrderSeed( final ChildOrder manualOrderSeed )
        {
            this.manualOrderSeed = manualOrderSeed;
            return this;
        }

        /**
         * Adds a repositioning to the sort. {@link ChildOrder#orderKeyOrder() Order-key sorting} uses the children's existing
         * keys, including when switching to it. Each repositioning requires at least one sibling ID, and those siblings
         * need keys from storage or from an earlier repositioning in the same request.
         */
        public Builder addManualOrder( final ReorderChildContentParams reorderChildParams )
        {
            this.reorderChildContents.add( reorderChildParams );
            return this;
        }

        public SortContentParams build()
        {
            return new SortContentParams( this );
        }
    }
}
