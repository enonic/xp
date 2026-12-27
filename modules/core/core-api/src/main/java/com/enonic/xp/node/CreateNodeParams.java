package com.enonic.xp.node;

import java.util.Optional;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.google.common.io.ByteSource;

import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.index.IndexConfigDocument;
import com.enonic.xp.security.acl.AccessControlList;
import com.enonic.xp.util.BinaryReference;

import static java.util.Objects.requireNonNull;
import static java.util.Objects.requireNonNullElse;


public final class CreateNodeParams
{
    private final NodePath parent;

    private final NodeName name;

    private final PropertyTree data;

    private final IndexConfigDocument indexConfigDocument;

    private final ChildOrder childOrder;

    private final NodeId nodeId;

    private final AccessControlList permissions;

    private final boolean inheritPermissions;

    private final Long manualOrderValue;

    private final @Nullable InsertManualStrategy insertManualStrategy;

    private final @Nullable NodeId insertBefore;

    private final @Nullable NodeId insertAfter;

    private final NodeType nodeType;

    private final BinaryAttachments binaryAttachments;

    private final VersionAttributesResolver versionAttributesResolver;

    private final RefreshMode refresh;

    private CreateNodeParams( Builder builder )
    {
        this.parent = builder.parent;
        this.name = builder.name;
        this.data = builder.data;
        this.indexConfigDocument = builder.indexConfigDocument;
        this.childOrder = builder.childOrder;
        this.nodeId = builder.nodeId;
        this.permissions = requireNonNullElse( builder.permissions, AccessControlList.empty() );
        this.inheritPermissions = builder.inheritPermissions;
        this.insertManualStrategy = builder.insertManualStrategy;
        this.insertBefore = builder.insertBefore;
        this.insertAfter = builder.insertAfter;
        this.manualOrderValue = builder.manualOrderValue;
        this.nodeType = builder.nodeType;
        this.binaryAttachments = builder.binaryAttachments.build();
        this.versionAttributesResolver = builder.versionAttributesResolver;
        this.refresh = builder.refresh;
    }

    public static Builder create()
    {
        return new Builder();
    }

    public static Builder create( final CreateNodeParams source )
    {
        return new Builder( source );
    }

    public static Builder from( final Node node )
    {
        return new Builder().parent( node.parentPath() )
            .name( node.name() )
            .data( node.data() )
            .indexConfigDocument( node.getIndexConfigDocument() )
            .childOrder( node.getChildOrder() )
            .permissions( node.getPermissions() )
            .nodeType( node.getNodeType() );
    }

    public NodeName getName()
    {
        return name;
    }

    public NodePath getParent()
    {
        return parent;
    }

    public PropertyTree getData()
    {
        return data;
    }

    public IndexConfigDocument getIndexConfigDocument()
    {
        return indexConfigDocument;
    }

    public ChildOrder getChildOrder()
    {
        return childOrder;
    }

    public NodeId getNodeId()
    {
        return nodeId;
    }

    public boolean isInheritPermissions()
    {
        return inheritPermissions;
    }

    /**
     * Returns the numeric value supplied for legacy manual ordering.
     *
     * @deprecated Use {@link NodeService#sort(SortNodeParams)} to reposition children under order-key sorting.
     * Scheduled for removal.
     */
    @Deprecated
    public Long getManualOrderValue()
    {
        return manualOrderValue;
    }

    /**
     * Returns the strategy for placing the new child under manual ordering. By default, a supplied sibling selects
     * {@link InsertManualStrategy#MANUAL}. A request without a sibling defaults to {@link InsertManualStrategy#FIRST}.
     */
    @NullMarked
    public InsertManualStrategy getInsertManualStrategy()
    {
        return InsertManualStrategy.resolve( insertManualStrategy, insertBefore, insertAfter );
    }

    /**
     * Returns the sibling immediately after the new child's position, if supplied.
     */
    @NullMarked
    public Optional<NodeId> getInsertBefore()
    {
        return Optional.ofNullable( insertBefore );
    }

    /**
     * Returns the sibling immediately before the new child's position, if supplied.
     */
    @NullMarked
    public Optional<NodeId> getInsertAfter()
    {
        return Optional.ofNullable( insertAfter );
    }

    public AccessControlList getPermissions()
    {
        return permissions;
    }

    public NodeType getNodeType()
    {
        return nodeType;
    }

    public BinaryAttachments getBinaryAttachments()
    {
        return binaryAttachments;
    }

    public VersionAttributesResolver getVersionAttributesResolver()
    {
        return versionAttributesResolver;
    }

    public RefreshMode getRefresh()
    {
        return refresh;
    }

    public static final class Builder
    {
        private NodePath parent;

        private NodeName name;

        private PropertyTree data = new PropertyTree();

        private IndexConfigDocument indexConfigDocument;

        private ChildOrder childOrder;

        private NodeId nodeId;

        private AccessControlList permissions;

        private boolean inheritPermissions;

        private @Nullable InsertManualStrategy insertManualStrategy;

        private @Nullable NodeId insertBefore;

        private @Nullable NodeId insertAfter;

        private Long manualOrderValue;

        private NodeType nodeType;

        private BinaryAttachments.Builder binaryAttachments = BinaryAttachments.create();

        private VersionAttributesResolver versionAttributesResolver;

        private RefreshMode refresh;

        private Builder()
        {
        }

        private Builder( final CreateNodeParams createNodeParams )
        {
            this.parent = createNodeParams.parent;
            this.name = createNodeParams.name;
            this.data = createNodeParams.data;
            this.indexConfigDocument = createNodeParams.indexConfigDocument;
            this.childOrder = createNodeParams.childOrder;
            this.nodeId = createNodeParams.nodeId;
            this.permissions = createNodeParams.permissions;
            this.inheritPermissions = createNodeParams.inheritPermissions;
            this.insertManualStrategy = createNodeParams.insertManualStrategy;
            this.insertBefore = createNodeParams.insertBefore;
            this.insertAfter = createNodeParams.insertAfter;
            this.manualOrderValue = createNodeParams.manualOrderValue;
            this.nodeType = createNodeParams.nodeType;
            this.binaryAttachments.addAll( createNodeParams.binaryAttachments );
            this.versionAttributesResolver = createNodeParams.versionAttributesResolver;
            this.refresh = createNodeParams.refresh;
        }

        public Builder setNodeId( final NodeId nodeId )
        {
            this.nodeId = nodeId;
            return this;
        }

        public Builder parent( final NodePath parent )
        {
            this.parent = parent;
            return this;
        }

        public Builder name( final String name )
        {
            this.name = NodeName.from( name );
            return this;
        }

        public Builder name( final NodeName name )
        {
            this.name = name;
            return this;
        }

        public Builder data( final PropertyTree data )
        {
            this.data = data;
            return this;
        }

        public Builder indexConfigDocument( final IndexConfigDocument indexConfigDocument )
        {
            this.indexConfigDocument = indexConfigDocument;
            return this;
        }

        public Builder childOrder( final ChildOrder childOrder )
        {
            this.childOrder = childOrder;
            return this;
        }

        public Builder permissions( final AccessControlList permissions )
        {
            this.permissions = permissions;
            return this;
        }

        public Builder inheritPermissions( final boolean inheritPermissions )
        {
            this.inheritPermissions = inheritPermissions;
            return this;
        }

        /**
         * Sets the strategy for placing the new child under manual ordering. A {@code null} value uses the default
         * strategy for the request.
         */
        @NullMarked
        public Builder insertManualStrategy( final @Nullable InsertManualStrategy insertManualStrategy )
        {
            this.insertManualStrategy = insertManualStrategy;
            return this;
        }

        /**
         * Places the new child immediately before the specified keyed sibling under order-key sorting.
         * Supplying a sibling selects {@link InsertManualStrategy#MANUAL}.
         */
        @NullMarked
        public Builder insertBefore( final NodeId siblingId )
        {
            this.insertBefore = requireNonNull( siblingId, "siblingId is required" );
            return this;
        }

        /**
         * Places the new child immediately after the specified keyed sibling under order-key sorting.
         * Supplying a sibling selects {@link InsertManualStrategy#MANUAL}.
         */
        @NullMarked
        public Builder insertAfter( final NodeId siblingId )
        {
            this.insertAfter = requireNonNull( siblingId, "siblingId is required" );
            return this;
        }

        /**
         * Sets the position for legacy numeric manual ordering.
         *
         * @deprecated Use {@link NodeService#sort(SortNodeParams)} to reposition children under order-key sorting.
         * Scheduled for removal.
         */
        @Deprecated
        public Builder manualOrderValue( final Long manualOrderValue )
        {
            this.manualOrderValue = manualOrderValue;
            return this;
        }

        public Builder nodeType( final NodeType nodeType )
        {
            this.nodeType = nodeType;
            return this;
        }

        public Builder attachBinary( final BinaryReference binaryReference, final ByteSource byteSource )
        {
            this.binaryAttachments.add( new BinaryAttachment( binaryReference, byteSource ) );
            return this;
        }

        public Builder setBinaryAttachments( final BinaryAttachments binaryAttachments )
        {
            this.binaryAttachments = BinaryAttachments.create();
            if ( binaryAttachments != null )
            {
                this.binaryAttachments.addAll( binaryAttachments );
            }
            return this;
        }

        public Builder versionAttributesResolver( final VersionAttributesResolver versionAttributesResolver )
        {
            this.versionAttributesResolver = versionAttributesResolver;
            return this;
        }

        public Builder refresh( final RefreshMode refresh )
        {
            this.refresh = refresh;
            return this;
        }

        /**
         * Builds a creation request. Supply at most one sibling for manual placement.
         */
        public CreateNodeParams build()
        {
            requireNonNull( parent, "parent is required" );
            InsertManualStrategy.validateSiblingPlacement( insertManualStrategy, insertBefore, insertAfter );

            return new CreateNodeParams( this );
        }
    }
}
