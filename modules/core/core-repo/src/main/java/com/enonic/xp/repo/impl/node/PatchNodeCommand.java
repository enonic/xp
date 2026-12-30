package com.enonic.xp.repo.impl.node;

import java.util.Map;
import java.util.function.Supplier;

import org.elasticsearch.index.IndexNotFoundException;
import org.jspecify.annotations.Nullable;

import com.google.common.base.Preconditions;

import com.enonic.xp.branch.Branch;
import com.enonic.xp.branch.Branches;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.core.internal.Millis;
import com.enonic.xp.node.AttachedBinaries;
import com.enonic.xp.node.Attributes;
import com.enonic.xp.node.EditableNode;
import com.enonic.xp.node.GetActiveNodeVersionsResult;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeIds;
import com.enonic.xp.node.NodeNotFoundException;
import com.enonic.xp.node.NodeVersion;
import com.enonic.xp.node.NodeVersionId;
import com.enonic.xp.node.PatchNodeParams;
import com.enonic.xp.node.PatchNodeResult;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.NodeStoreVersion;
import com.enonic.xp.repo.impl.NodeBranchEntries;
import com.enonic.xp.repo.impl.binary.BinaryService;
import com.enonic.xp.repo.impl.branch.storage.NodeFactory;
import com.enonic.xp.repo.impl.storage.NodeVersionData;
import com.enonic.xp.repo.impl.storage.StoreNodeParams;
import com.enonic.xp.repository.BranchNotFoundException;
import com.enonic.xp.repository.RepositoryNotFoundException;
import com.enonic.xp.security.acl.Permission;

import static java.util.Objects.requireNonNull;
import static java.util.Objects.requireNonNullElse;

public final class PatchNodeCommand
    extends AbstractNodeCommand
{
    private final PatchNodeParams params;

    private final BinaryService binaryService;

    private final boolean verifyBranch;

    private final Branches branches;

    private final PatchNodeResult.Builder results;

    private final NodePatchCache<Node> patchedVersionsCache = new NodePatchCache<>();

    private PatchNodeCommand( final Builder builder )
    {
        super( builder );
        this.params = builder.params;
        this.binaryService = builder.binaryService;
        this.verifyBranch = builder.verifyBranch;
        this.results = PatchNodeResult.create();
        this.branches = params.getBranches().isEmpty() ? Branches.from( ContextAccessor.current().getBranch() ) : params.getBranches();
    }

    public static Builder create()
    {
        return new Builder();
    }

    public PatchNodeResult execute()
    {
        final Supplier<@Nullable Node> nodeSupplier = verifyBranch ? verifyBranchAndResolveNode() : this::resolveNode;

        final Branch contextBranch = ContextAccessor.current().getBranch();
        Preconditions.checkState( this.branches.contains( contextBranch ),
                                  "Current (source) branch '%s' is not in the list of branches for patch: %s", contextBranch,
                                  this.branches );

        final Node persistedNode = nodeSupplier.get();
        if ( persistedNode == null )
        {
            throw new NodeNotFoundException( "Node not found: " + requireNonNullElse( params.getId(), params.getPath() ) );
        }

        this.results.nodeId( persistedNode.id() );
        NodePermissionsResolver.requireContextUserPermissionOrAdmin( Permission.MODIFY, persistedNode );
        if ( this.branches.getSize() > 1 )
        {
            NodePermissionsResolver.requireContextUserPermissionOrAdmin( Permission.PUBLISH, persistedNode );
        }

        final InternalContext internalContext = InternalContext.create( ContextAccessor.current() ).build();

        doPatchNode( persistedNode, internalContext );

        final PatchNodeResult result = results.build();

        refresh( resolveRefreshMode( result ) );

        return result;
    }

    private Supplier<@Nullable Node> verifyBranchAndResolveNode()
    {
        final InternalContext context = InternalContext.from( ContextAccessor.current() );

        if ( params.getId() == null )
        {
            NodeHelper.verifyBranchExists( this.nodeStorageService, context.getRepositoryId(), context.getBranch() );
            return this::resolveNode;
        }

        final NodeBranchEntries entries;
        try
        {
            entries = this.nodeStorageService.getNodeBranchEntries( NodeIds.from( NodeId.ROOT, params.getId() ), context );
        }
        catch ( IndexNotFoundException e )
        {
            throw new RepositoryNotFoundException( context.getRepositoryId() );
        }

        if ( entries.get( NodeId.ROOT ) == null )
        {
            throw new BranchNotFoundException( context.getBranch() );
        }

        final NodeBranchEntry entry = entries.get( params.getId() );
        return () -> entry == null ? null : this.nodeStorageService.get( entry, context );
    }

    private @Nullable Node resolveNode()
    {
        return params.getId() != null ? doGetById( params.getId() ) : doGetByPath( params.getPath() );
    }

    private RefreshMode resolveRefreshMode( final PatchNodeResult result )
    {
        final RefreshMode requested = params.getRefresh();

        if ( requested == RefreshMode.ALL || !pushedToOtherBranches( result ) )
        {
            return requested;
        }

        // A patch that propagates the context branch version to other branches is effectively a push (publish),
        // so the search index must be refreshed before push events are published.
        return requested == RefreshMode.STORAGE ? RefreshMode.ALL : RefreshMode.SEARCH;
    }

    private boolean pushedToOtherBranches( final PatchNodeResult result )
    {
        final Branch contextBranch = ContextAccessor.current().getBranch();
        final Node contextNode = result.getResult( contextBranch );

        return contextNode != null && result.getResults()
            .stream()
            .anyMatch( branchResult -> branchResult.node() != null && !contextBranch.equals( branchResult.branch() ) &&
                contextNode.getNodeVersionId().equals( branchResult.node().getNodeVersionId() ) );
    }

    private void doPatchNode( final Node persistedNode, final InternalContext internalContext )
    {
        final Map<Branch, NodeVersion> activeNodeMap = getActiveNodes( persistedNode, internalContext );

        for ( Map.Entry<Branch, NodeVersion> versionEntry : activeNodeMap.entrySet() )
        {
            patchInBranch( versionEntry.getValue(), InternalContext.create( internalContext ).branch( versionEntry.getKey() ).build() );
        }
    }

    private void patchInBranch( final NodeVersion activeNodeVersion, final InternalContext internalContext )
    {
        final NodeVersionId nodeVersionId = activeNodeVersion.getNodeVersionId();
        final NodeStoreVersion nodeStoreVersion =
            this.nodeStorageService.getNodeVersion( activeNodeVersion.getNodeVersionKey(), internalContext );

        final Node originalNode = NodeFactory.create( nodeStoreVersion, activeNodeVersion );
        if ( !NodePermissionsResolver.hasPermission( internalContext.getPrincipalKeys(), Permission.MODIFY,
                                                     originalNode.getPermissions() ) )
        {
            return;
        }

        final NodePatchCache.Entry<Node> cachedNewVersion = patchedVersionsCache.get( nodeVersionId );

        if ( cachedNewVersion != null )
        {
            this.nodeStorageService.push( NodeBranchEntry.fromNodeVersion( cachedNewVersion.version() ), internalContext );
            results.addResult( internalContext.getBranch(), Node.create( cachedNewVersion.data() ).build() );
        }
        else
        {
            final EditableNode editableNode = new EditableNode( originalNode );
            params.getEditor().edit( editableNode );

            final AttachedBinaries updatedBinaries = UpdatedAttachedBinariesResolver.create()
                .editableNode( editableNode )
                .persistedNode( originalNode )
                .binaryAttachments( this.params.getBinaryAttachments() )
                .binaryService( this.binaryService )
                .build()
                .resolve();

            final Node editedNode = editableNode.build();

            if ( editedNode.equals( originalNode ) && updatedBinaries.equals( originalNode.getAttachedBinaries() ) )
            {
                final NodeVersion existingVersion = this.nodeStorageService.getVersion( originalNode.getNodeVersionId(), internalContext );
                results.addResult( internalContext.getBranch(), originalNode );
                patchedVersionsCache.put( nodeVersionId, internalContext.getBranch(), existingVersion, originalNode );
            }
            else
            {
                final Node updatedNode = Node.create( editedNode ).timestamp( Millis.now() ).attachedBinaries( updatedBinaries ).build();
                final Attributes resolvedAttributes =
                    resolveVersionAttributes( params.getVersionAttributesResolver(), originalNode, updatedNode, internalContext.getBranch(),
                                              activeNodeVersion.getAttributes() );
                final NodeVersionData storedData =
                    this.nodeStorageService.store( StoreNodeParams.newVersion( updatedNode, resolvedAttributes ), internalContext );
                results.addResult( internalContext.getBranch(), storedData.node() );
                patchedVersionsCache.put( nodeVersionId, internalContext.getBranch(), storedData.version(), storedData.node() );
            }
        }
    }

    private Map<Branch, NodeVersion> getActiveNodes( final Node persistedNode, final InternalContext internalContext )
    {
        if ( this.branches.getSize() == 1 )
        {
            return GetActiveNodeVersionsResult.create()
                .add( internalContext.getBranch(),
                      this.nodeStorageService.getVersion( persistedNode.getNodeVersionId(), internalContext ) )
                .build()
                .getNodeVersions();
        }

        return GetActiveNodeVersionsCommand.create()
            .nodeId( persistedNode.id() )
            .branches( this.branches )
            .indexServiceInternal( this.indexServiceInternal )
            .storageService( this.nodeStorageService )
            .searchService( this.nodeSearchService )
            .build()
            .execute()
            .getNodeVersions();
    }

    public static class Builder
        extends AbstractNodeCommand.Builder<Builder>
    {
        private PatchNodeParams params;

        private BinaryService binaryService;

        private boolean verifyBranch;

        private Builder()
        {
            super();
        }

        public Builder params( final PatchNodeParams params )
        {
            this.params = params;
            return this;
        }

        public Builder binaryService( final BinaryService binaryService )
        {
            this.binaryService = binaryService;
            return this;
        }

        @Override
        void validate()
        {
            super.validate();
            requireNonNull( params, "params cannot be null" );
        }

        public Builder verifyBranch()
        {
            this.verifyBranch = true;
            return this;
        }

        public PatchNodeCommand build()
        {
            this.validate();
            return new PatchNodeCommand( this );
        }
    }

}
