package com.enonic.xp.lib.repo;

import com.enonic.xp.lib.repo.mapper.RepositoryMapper;
import com.enonic.xp.repository.Repository;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.repository.RepositoryService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public class GetRepositoryHandler
    implements ScriptBean
{
    private RepositoryId repositoryId;

    private BeanContext beanContext;

    public void setRepositoryId( final String repositoryId )
    {
        this.repositoryId = RepositoryId.from( repositoryId );
    }

    public RepositoryMapper execute()
    {
        final Repository repository = beanContext.withService( RepositoryService.class, service -> service.get( repositoryId ) );

        return repository == null ? null : new RepositoryMapper( repository );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
