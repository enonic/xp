package com.enonic.xp.node;

import java.util.List;
import com.google.common.collect.ImmutableList;

import com.enonic.xp.index.ChildOrder;

import static java.util.Objects.requireNonNull;
import static java.util.Objects.requireNonNullElse;


public final class SortNodeParams
{
    private final NodeId nodeId;

    private final ChildOrder childOrder;

    private final ChildOrder manualOrderSeed;

    private final ImmutableList<ReorderChildNodeParams> reorderChildNodes;

    private final VersionAttributesResolver versionAttributesResolver;

    private final NodeDataProcessor processor;

    private final NodeDataProcessor childProcessor;

    private final RefreshMode refresh;

    private SortNodeParams( final Builder builder )
    {
        this.nodeId = builder.nodeId;
        this.childOrder = builder.childOrder;
        this.manualOrderSeed = builder.manualOrderSeed;
        this.reorderChildNodes = builder.reorderChildNodes.build();
        if ( childOrder.isOrderKeyOrder() )
        {
            if ( reorderChildNodes.stream().anyMatch( reorder -> reorder.getMoveBefore() == null && reorder.getMoveAfter() == null ) )
            {
                throw new IllegalArgumentException( "Reordering children by order key requires moveBefore or moveAfter" );
            }
        }
        else if ( !reorderChildNodes.isEmpty() )
        {
            if ( !childOrder.isManualOrder() )
            {
                throw new IllegalArgumentException( "Reordering children requires a manual child order" );
            }
            if ( reorderChildNodes.stream().anyMatch( reorder -> reorder.getMoveAfter() != null ) )
            {
                throw new IllegalArgumentException( "Moving after a sibling requires key-based manual ordering" );
            }
        }
        this.versionAttributesResolver = builder.versionAttributesResolver;
        this.processor = requireNonNullElse( builder.processor, ( n, p ) -> n );
        this.childProcessor = requireNonNullElse( builder.childProcessor, ( n, p ) -> n );
        this.refresh = builder.refresh;
    }

    public NodeId getNodeId()
    {
        return nodeId;
    }

    public ChildOrder getChildOrder()
    {
        return childOrder;
    }

    /**
     * @deprecated Under order keys, switching to manual order needs no seeding: the children already carry the keys that make the order. Scheduled for removal.
     */
    @Deprecated
    public ChildOrder getManualOrderSeed()
    {
        return manualOrderSeed;
    }

    public List<ReorderChildNodeParams> getReorderChildNodes()
    {
        return reorderChildNodes;
    }

    public VersionAttributesResolver getVersionAttributesResolver()
    {
        return versionAttributesResolver;
    }

    public NodeDataProcessor getProcessor()
    {
        return processor;
    }

    public NodeDataProcessor getChildProcessor()
    {
        return childProcessor;
    }

    public RefreshMode getRefresh()
    {
        return refresh;
    }

    public static Builder create()
    {
        return new Builder();
    }

    public static final class Builder
    {
        private NodeId nodeId;

        private ChildOrder childOrder;

        private ChildOrder manualOrderSeed;

        private final ImmutableList.Builder<ReorderChildNodeParams> reorderChildNodes = ImmutableList.builder();

        private VersionAttributesResolver versionAttributesResolver;

        private NodeDataProcessor processor;

        private NodeDataProcessor childProcessor;

        private RefreshMode refresh;

        private Builder()
        {
        }

        public Builder nodeId( final NodeId nodeId )
        {
            this.nodeId = nodeId;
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
         * Adds a repositioning to a manual sort. {@link ChildOrder#orderKeyOrder() Order-key sorting} uses the children's
         * existing keys, including when switching to it. Each repositioning requires at least one sibling ID, and those
         * siblings need keys from storage or from an earlier repositioning in the same request.
         */
        public Builder addManualOrder( final ReorderChildNodeParams reorderChildNodeParams )
        {
            this.reorderChildNodes.add( reorderChildNodeParams );
            return this;
        }

        public Builder versionAttributesResolver( final VersionAttributesResolver versionAttributesResolver )
        {
            this.versionAttributesResolver = versionAttributesResolver;
            return this;
        }

        public Builder processor( final NodeDataProcessor processor )
        {
            this.processor = processor;
            return this;
        }

        public Builder childProcessor( final NodeDataProcessor childProcessor )
        {
            this.childProcessor = childProcessor;
            return this;
        }

        public Builder refresh( final RefreshMode refresh )
        {
            this.refresh = refresh;
            return this;
        }

        public SortNodeParams build()
        {
            requireNonNull( nodeId, "nodeId is required" );
            requireNonNull( childOrder, "childOrder is required" );
            return new SortNodeParams( this );
        }
    }
}
