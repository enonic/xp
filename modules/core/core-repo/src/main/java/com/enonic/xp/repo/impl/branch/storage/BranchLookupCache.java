package com.enonic.xp.repo.impl.branch.storage;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.branch.Branch;
import com.enonic.xp.core.internal.cache.ScopedCache;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repo.impl.SearchPreference;
import com.enonic.xp.repository.RepositoryId;

@NullMarked
final class BranchLookupCache
{
    private static final int MAX_MISSING = 10_000;

    private BranchLookupCache()
    {
    }

    static Optional<NodeBranchEntry> find( final NodeId nodeId, final InternalContext context )
    {
        return find( new EntryKey( context.getRepositoryId(), context.getBranch(), nodeId ), context ).map( NodeBranchEntry.class::cast );
    }

    static NodeBranchEntry remember( final NodeBranchEntry entry, final InternalContext context )
    {
        remember( new EntryKey( context.getRepositoryId(), context.getBranch(), entry.getNodeId() ), entry, context );
        return entry;
    }

    static boolean isBranchFound( final InternalContext context )
    {
        return find( new BranchKey( context.getRepositoryId(), context.getBranch() ), context ).isPresent();
    }

    static void rememberBranch( final InternalContext context )
    {
        remember( new BranchKey( context.getRepositoryId(), context.getBranch() ), true, context );
    }

    static boolean isMissing( final NodeId nodeId, final InternalContext context )
    {
        return findMissing( context ).contains( nodeId );
    }

    static boolean isMissing( final NodePath nodePath, final InternalContext context )
    {
        return findMissing( context ).contains( nodePath.toString() );
    }

    static void rememberMissing( final NodeId nodeId, final InternalContext context )
    {
        if ( !NodeId.ROOT.equals( nodeId ) )
        {
            addMissing( nodeId, context );
        }
    }

    static void rememberMissing( final NodePath nodePath, final InternalContext context )
    {
        addMissing( nodePath.toString(), context );
    }

    static void forgetStored( final NodeId nodeId, final RepositoryId repositoryId, final Branch branch )
    {
        ScopedCache.forget( new EntryKey( repositoryId, branch, nodeId ) );
        ScopedCache.forget( new MissingKey( repositoryId, branch ) );
    }

    static void forgetDeleted( final NodeId nodeId, final RepositoryId repositoryId, final Branch branch )
    {
        ScopedCache.forget( new EntryKey( repositoryId, branch, nodeId ) );
        if ( NodeId.ROOT.equals( nodeId ) )
        {
            ScopedCache.forget( new BranchKey( repositoryId, branch ) );
        }
    }

    static void forgetAll()
    {
        ScopedCache.forgetAll();
    }

    private static Set<Object> findMissing( final InternalContext context )
    {
        return find( new MissingKey( context.getRepositoryId(), context.getBranch() ), context ).map( MissingNodes.class::cast )
            .map( MissingNodes::idsAndPaths )
            .orElse( Set.of() );
    }

    private static void addMissing( final Object idOrPath, final InternalContext context )
    {
        final Set<Object> missing = findMissing( context );
        if ( missing.isEmpty() )
        {
            remember( new MissingKey( context.getRepositoryId(), context.getBranch() ), new MissingNodes( new HashSet<>( Set.of( idOrPath ) ) ),
                      context );
        }
        else if ( missing.size() < MAX_MISSING )
        {
            missing.add( idOrPath );
        }
    }

    private static Optional<Object> find( final Object key, final InternalContext context )
    {
        return isCurrentDataRequired( context ) ? Optional.empty() : ScopedCache.find( context.getRepositoryId().toString(), key );
    }

    private static void remember( final Object key, final Object value, final InternalContext context )
    {
        if ( !isCurrentDataRequired( context ) )
        {
            ScopedCache.remember( context.getRepositoryId().toString(), key, value );
        }
    }

    private static boolean isCurrentDataRequired( final InternalContext context )
    {
        return context.getSearchPreference() == SearchPreference.PRIMARY;
    }

    private record EntryKey(RepositoryId repositoryId, Branch branch, NodeId nodeId)
    {
    }

    private record BranchKey(RepositoryId repositoryId, Branch branch)
    {
    }

    private record MissingKey(RepositoryId repositoryId, Branch branch)
    {
    }

    private record MissingNodes(Set<Object> idsAndPaths)
    {
    }
}
