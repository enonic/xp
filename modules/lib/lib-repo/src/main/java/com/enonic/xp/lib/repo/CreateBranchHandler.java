package com.enonic.xp.lib.repo;

import com.enonic.xp.branch.Branch;
import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.lib.repo.mapper.BranchMapper;
import com.enonic.xp.repository.CreateBranchParams;
import com.enonic.xp.repository.RepositoryService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public class CreateBranchHandler
    implements ScriptBean
{
    private String branchId;

    private String repoId;

    private BeanContext beanContext;

    public void setRepoId( final String repoId )
    {
        this.repoId = repoId;
    }

    public void setBranchId( final String branchId )
    {
        this.branchId = branchId;
    }

    public BranchMapper execute()
    {
        return createContext().callWith( this::doCreateBranch );
    }

    private BranchMapper doCreateBranch()
    {
        final CreateBranchParams createBranchParams = CreateBranchParams.from( branchId );
        final Branch createdBranch =
            beanContext.withService( RepositoryService.class, service -> service.createBranch( createBranchParams ) );

        return new BranchMapper( createdBranch );
    }


    private Context createContext()
    {
        final ContextBuilder builder = ContextBuilder.from( ContextAccessor.current() );

        if ( this.repoId != null )
        {
            builder.repositoryId( repoId );
        }

        return builder.build();
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
