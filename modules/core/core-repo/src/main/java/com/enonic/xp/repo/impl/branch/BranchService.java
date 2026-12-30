package com.enonic.xp.repo.impl.branch;

import java.util.Collection;

import com.enonic.xp.branch.Branches;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodePaths;
import com.enonic.xp.node.NodeVersion;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.NodeBranchEntries;
import com.enonic.xp.repo.impl.NodeBranchEntry;
import com.enonic.xp.repository.RepositoryId;

public interface BranchService
{
    void storeWithVersion( NodeVersion nodeVersion, InternalContext context );

    void delete( Collection<NodeBranchEntry> nodeBranchEntries, InternalContext context );

    void push( NodeBranchEntry nodeBranchEntry, InternalContext context );

    void pushAll( Collection<NodeBranchEntry> nodeBranchEntries, InternalContext context );

    NodeBranchEntry get( NodeId nodeId, InternalContext context );

    boolean exists( NodeId nodeId, InternalContext context );

    NodeBranchEntries get( Iterable<NodeId> nodeIds, InternalContext context );

    NodeBranchEntry get( NodePath nodePath, InternalContext context );

    NodeBranchEntries getByPaths( NodePaths nodePaths, InternalContext context );

    void evictPath( NodePath nodePath, InternalContext context );

    void evictAllPaths();

    Branches getBranches( NodeId nodeId, RepositoryId repositoryId );
}
