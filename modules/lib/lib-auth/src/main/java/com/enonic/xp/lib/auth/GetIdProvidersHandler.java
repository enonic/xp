package com.enonic.xp.lib.auth;

import java.util.List;
import java.util.stream.Collectors;

import com.enonic.xp.lib.common.IdProviderMapper;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.security.SecurityService;

public final class GetIdProvidersHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    public List<IdProviderMapper> getIdProviders()
    {
        return beanContext.withService( SecurityService.class, SecurityService::getIdProviders )
            .stream()
            .map( IdProviderMapper::new )
            .collect( Collectors.toList() );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
