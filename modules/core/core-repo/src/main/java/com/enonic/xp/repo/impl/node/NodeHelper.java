package com.enonic.xp.repo.impl.node;

import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;

import org.elasticsearch.index.IndexNotFoundException;

import com.enonic.xp.branch.Branch;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.repo.impl.InternalContext;
import com.enonic.xp.repo.impl.storage.NodeStorageService;
import com.enonic.xp.repository.BranchNotFoundException;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.repository.RepositoryNotFoundException;

public class NodeHelper
{
    public static void runAsAdmin( final Runnable runnable )
    {
        ContextBuilder.from( ContextAccessor.current() ).
            authInfo( NodeConstants.NODE_SU_AUTH_INFO ).
            build().
            runWith( runnable );
    }

    public static <T> T runAsAdmin( final Callable<T> callable )
    {
        return ContextBuilder.from( ContextAccessor.current() ).
            authInfo( NodeConstants.NODE_SU_AUTH_INFO ).
            build().
            callWith( callable );
    }

    static void verifyBranchExists( final NodeStorageService nodeStorageService, final RepositoryId repositoryId, final Branch branch )
    {
        verifyBranchExists( () -> nodeStorageService.exists( NodeId.ROOT, createContext( repositoryId, branch ) ), repositoryId, branch );
    }

    static Runnable verifyBranchExistsAsync( final NodeStorageService nodeStorageService, final RepositoryId repositoryId,
                                             final Branch branch )
    {
        final BooleanSupplier rootExists = nodeStorageService.existsAsync( NodeId.ROOT, createContext( repositoryId, branch ) );
        return () -> verifyBranchExists( rootExists, repositoryId, branch );
    }

    private static void verifyBranchExists( final BooleanSupplier rootExists, final RepositoryId repositoryId, final Branch branch )
    {
        final boolean exists;
        try
        {
            exists = rootExists.getAsBoolean();
        }
        catch ( IndexNotFoundException e )
        {
            throw new RepositoryNotFoundException( repositoryId );
        }

        if ( !exists )
        {
            throw new BranchNotFoundException( branch );
        }
    }

    private static InternalContext createContext( final RepositoryId repositoryId, final Branch branch )
    {
        return InternalContext.create( ContextAccessor.current() ).repositoryId( repositoryId ).branch( branch ).build();
    }
}
