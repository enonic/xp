package com.enonic.xp.lib.repo;

import com.enonic.xp.repository.DeleteRepositoryParams;
import com.enonic.xp.repository.RepositoryExeption;
import com.enonic.xp.repository.RepositoryNotFoundException;
import com.enonic.xp.repository.RepositoryService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.security.SystemConstants;

@SuppressWarnings("unused")
public class DeleteRepositoryHandler
    implements ScriptBean
{
    private String repositoryId;

    private BeanContext beanContext;

    public void setRepositoryId( final String repositoryId )
    {
        this.repositoryId = repositoryId;
    }

    public boolean execute()
    {
        if ( SystemConstants.SYSTEM_REPO_ID.toString().equals( repositoryId ) )
        {
            throw new RepositoryExeption( "No allowed to delete repository [" + repositoryId + "]" );
        }

        try
        {
            final DeleteRepositoryParams params = DeleteRepositoryParams.from( repositoryId );
            return beanContext.withService( RepositoryService.class, service -> service.deleteRepository( params ) != null );
        }
        catch ( RepositoryNotFoundException e )
        {
            return false;
        }
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
