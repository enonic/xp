package com.enonic.xp.lib.repo;

import java.util.List;
import java.util.stream.Collectors;

import com.enonic.xp.lib.repo.mapper.RepositoryMapper;
import com.enonic.xp.repository.RepositoryService;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public class ListRepositoriesHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    public List<RepositoryMapper> execute()
    {
        return beanContext.withService( RepositoryService.class, RepositoryService::list ).
            stream().
            map( RepositoryMapper::new ).
            collect( Collectors.toList() );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
