package com.enonic.xp.repo.impl.node;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.google.common.collect.Lists;

import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.core.internal.Millis;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.node.Attributes;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeCompareStatus;
import com.enonic.xp.node.NodeComparison;
import com.enonic.xp.node.NodeComparisons;
import com.enonic.xp.node.NodeIds;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodePaths;
import com.enonic.xp.node.PushNodeParams;
import com.enonic.xp.node.PushNodeResult;
import com.enonic.xp.node.PushNodesListener;
import com.enonic.xp.node.PushNodesResult;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntries;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.NodeStoreVersion;
import com.enonic.xp.repo.impl.SearchPreference;
import com.enonic.xp.repo.impl.branch.storage.NodeFactory;
import com.enonic.xp.repo.impl.storage.NodeVersionData;
import com.enonic.xp.repo.impl.storage.StoreNodeParams;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.acl.AccessControlList;
import com.enonic.xp.security.acl.Permission;
import com.enonic.xp.security.auth.AuthenticationInfo;

import static java.util.Objects.requireNonNull;
import static java.util.Objects.requireNonNullElse;

public class PushNodesCommand
    extends AbstractNodeCommand
{
    private static final int BATCH_SIZE = 20;

    private final PushNodeParams params;

    private final PushNodesListener pushListener;

    private PushNodesCommand( final Builder builder )
    {
        super( builder );
        this.params = builder.params;
        this.pushListener = requireNonNullElse( params.getPushListener(), _ -> {
        } );
    }

    public static Builder create()
    {
        return new Builder();
    }

    public PushNodesResult execute()
    {
        refresh( RefreshMode.STORAGE );

        final InternalContext internalContext =
            InternalContext.create( ContextAccessor.current() ).searchPreference( SearchPreference.PRIMARY ).build();

        NodeIds.Builder allIdsBuilder = NodeIds.create().addAll( params.getIds() );

        final NodeComparisons comparisons = getNodeComparisons( params.getIds() );

        for ( NodeComparison comparison : comparisons )
        {
            if ( comparison.getCompareStatus() == NodeCompareStatus.MOVED )
            {
                final NodeIds childrenIds = targetContext().callWith( () -> FindNodeBranchEntriesByParentCommand.create( this )
                    .parentPath( comparison.getTargetPath() )
                    .refreshStorage( false )
                    .build()
                    .execute()
                    .stream()
                    .map( NodeBranchEntry::getNodeId )
                    .collect( NodeIds.collector() ) );
                allIdsBuilder.addAll( childrenIds );
            }
        }

        final NodeIds allIds = allIdsBuilder.build();
        final NodeComparisons allComparisons =
            allIds.getSize() == params.getIds().getSize() ? comparisons : getNodeComparisons( allIds );

        final NodeBranchEntries nodeBranchEntries = this.nodeStorageService.getNodeBranchEntries( allIds, internalContext );

        final PushNodesResult.Builder builder = PushNodesResult.create();
        List<SuccessfulPush> toPushEntries = new ArrayList<>();

        final List<NodeBranchEntry> list =
            nodeBranchEntries.stream().sorted( Comparator.comparing( NodeBranchEntry::getNodePath ) ).collect( Collectors.toList() );

        pushListener.resolved( list.size() );

        final Map<NodePath, NodeBranchEntry> targetEntries = findTargetEntries( list, allComparisons );

        final Set<NodePath> alreadyAdded = new HashSet<>();
        final AuthenticationInfo authInfo = ContextAccessor.current().getAuthInfo();
        for ( final NodeBranchEntry branchEntry : list )
        {
            final NodeComparison comparison = allComparisons.get( branchEntry.getNodeId() );

            if ( !authInfo.hasRole( RoleKeys.ADMIN ) )
            {
                final AccessControlList nodePermissions =
                    this.nodeStorageService.getNodePermissions( branchEntry.getNodeVersionKey(), internalContext );
                if ( !NodePermissionsResolver.userHasPermission( authInfo, Permission.PUBLISH, nodePermissions ) )
                {
                    builder.add(
                        PushNodeResult.failure( branchEntry.getNodeId(), branchEntry.getNodePath(), PushNodeResult.Reason.ACCESS_DENIED ) );
                    pushListener.nodesPushed( 1 );
                    continue;
                }
            }

            final NodeCompareStatus compareStatus = comparison.getCompareStatus();

            if ( compareStatus == NodeCompareStatus.EQUAL )
            {
                final NodeBranchEntry processed = processBeforePush( branchEntry, internalContext );
                toPushEntries.add( new SuccessfulPush( processed, comparison.getTargetPath() ) );
                alreadyAdded.add( branchEntry.getNodePath() );
                builder.add( PushNodeResult.success( processed.getNodeId(), processed.getVersionId(), processed.getNodePath(),
                                                     comparison.getTargetPath() ) );

                pushListener.nodesPushed( 1 );
                continue;
            }

            if ( ( NodeCompareStatus.NEW == compareStatus || NodeCompareStatus.MOVED == compareStatus ) &&
                targetAlreadyExists( targetEntries.get( branchEntry.getNodePath() ), comparisons ) )
            {
                builder.add(
                    PushNodeResult.failure( branchEntry.getNodeId(), branchEntry.getNodePath(), PushNodeResult.Reason.ALREADY_EXIST ) );
                pushListener.nodesPushed( 1 );
                continue;
            }

            final NodePath parentPath = branchEntry.getNodePath().getParentPath();
            if ( !isRootOrChildOfRoot( branchEntry.getNodePath() ) && !alreadyAdded.contains( parentPath ) &&
                !targetEntries.containsKey( parentPath ) )
            {
                builder.add(
                    PushNodeResult.failure( branchEntry.getNodeId(), branchEntry.getNodePath(), PushNodeResult.Reason.PARENT_NOT_FOUND ) );

                pushListener.nodesPushed( 1 );
                continue;
            }

            final NodeBranchEntry processed = processBeforePush( branchEntry, internalContext );
            toPushEntries.add( new SuccessfulPush( processed, comparison.getTargetPath() ) );
            alreadyAdded.add( branchEntry.getNodePath() );
            builder.add( PushNodeResult.success( processed.getNodeId(), processed.getVersionId(), processed.getNodePath(),
                                                 comparison.getTargetPath() ) );
        }

        final PushNodesResult result = builder.build();

        final InternalContext targetContext = InternalContext.create( internalContext ).branch( params.getTarget() ).build();

        for ( final List<SuccessfulPush> batch : Lists.partition( toPushEntries, BATCH_SIZE ) )
        {
            this.nodeStorageService.pushAll( batch.stream().map( SuccessfulPush::entry ).toList(), targetContext );
            for ( final SuccessfulPush pushed : batch )
            {
                if ( pushed.originalPath != null && !pushed.originalPath.equals( pushed.entry.getNodePath() ) )
                {
                    this.nodeStorageService.invalidatePath( pushed.originalPath, targetContext );
                }
                pushListener.nodesPushed( 1 );
            }
        }
        refresh( RefreshMode.ALL );

        return result;
    }

    private NodeComparisons getNodeComparisons( final NodeIds nodeIds )
    {
        return CompareNodesCommand.create()
            .nodeIds( nodeIds )
            .storageService( this.nodeStorageService )
            .target( params.getTarget() )
            .build()
            .execute();
    }

    private NodeBranchEntry processBeforePush( NodeBranchEntry nbe, InternalContext internalContext )
    {
        if ( params.getProcessor() == null )
        {
            return nbe;
        }
        final NodeStoreVersion version = this.nodeStorageService.getNodeVersion( nbe.getNodeVersionKey(), internalContext );

        final PropertyTree processedData = params.getProcessor().process( version.data(), nbe.getNodePath() );
        if ( processedData.equals( version.data() ) )
        {
            return nbe;
        }

        final Node originalNode = NodeFactory.create( version, nbe.getVersionId(), nbe.getNodePath(), nbe.getTimestamp() );

        final Node changedNode = NodeFactory.create( version )
            .name( nbe.getNodePath().getName() )
            .parentPath( nbe.getNodePath().getParentPath() )
            .data( processedData )
            .timestamp( Millis.now() )
            .build();

        final Attributes resolvedAttributes =
            resolveVersionAttributes( params.getVersionAttributesResolver(), originalNode, changedNode, internalContext.getBranch(),
                                      this.nodeStorageService.getVersion( nbe.getVersionId(), internalContext ).getAttributes() );

        final NodeVersionData stored =
            this.nodeStorageService.store( StoreNodeParams.newVersion( changedNode, resolvedAttributes ), internalContext );

        return NodeBranchEntry.fromNodeVersion( stored.version() );
    }

    private Map<NodePath, NodeBranchEntry> findTargetEntries( final List<NodeBranchEntry> entries, final NodeComparisons comparisons )
    {
        final NodePaths.Builder paths = NodePaths.create();
        for ( final NodeBranchEntry entry : entries )
        {
            final NodeCompareStatus status = comparisons.get( entry.getNodeId() ).getCompareStatus();
            if ( status == NodeCompareStatus.EQUAL )
            {
                continue;
            }

            if ( status == NodeCompareStatus.NEW || status == NodeCompareStatus.MOVED )
            {
                paths.addNodePath( entry.getNodePath() );
            }
            if ( !isRootOrChildOfRoot( entry.getNodePath() ) )
            {
                paths.addNodePath( entry.getNodePath().getParentPath() );
            }
        }

        return targetContext().callWith(
                () -> this.nodeStorageService.getNodeBranchEntriesByPaths( paths.build(), InternalContext.from( ContextAccessor.current() ) ) )
            .stream()
            .collect( Collectors.toMap( NodeBranchEntry::getNodePath, Function.identity(), ( first, _ ) -> first ) );
    }

    private static boolean targetAlreadyExists( final @Nullable NodeBranchEntry existing, final NodeComparisons comparisons )
    {
        if ( existing == null )
        {
            return false;
        }

        final NodeComparison nodeComparison = comparisons.get( existing.getNodeId() );
        return nodeComparison == null || NodeCompareStatus.MOVED != nodeComparison.getCompareStatus();
    }

    private static boolean isRootOrChildOfRoot( final NodePath nodePath )
    {
        return nodePath.isRoot() || nodePath.getParentPath().isRoot();
    }

    private Context targetContext()
    {
        final Context context = ContextAccessor.current();
        return ContextBuilder.from( context )
            .branch( params.getTarget() )
            .authInfo( AuthenticationInfo.copyOf( context.getAuthInfo() ).principals( RoleKeys.ADMIN ).build() )
            .build();
    }

    private record SuccessfulPush(NodeBranchEntry entry, NodePath originalPath)
    {
    }

    public static class Builder
        extends AbstractNodeCommand.Builder<Builder>
    {
        private PushNodeParams params;

        Builder()
        {
            super();
        }

        public Builder params( final PushNodeParams params )
        {
            this.params = params;
            return this;
        }

        public PushNodesCommand build()
        {
            validate();
            return new PushNodesCommand( this );
        }

        @Override
        void validate()
        {
            super.validate();
            requireNonNull( params, "params cannon be null" );
        }
    }
}
