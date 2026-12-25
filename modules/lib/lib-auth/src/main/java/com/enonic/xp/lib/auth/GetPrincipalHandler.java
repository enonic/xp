package com.enonic.xp.lib.auth;

import java.util.Optional;

import com.enonic.xp.lib.common.PrincipalMapper;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.security.Principal;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.SecurityService;

public final class GetPrincipalHandler
    implements ScriptBean
{
    private PrincipalKey principalKey;

    private BeanContext beanContext;

    public void setPrincipalKey( final String principalKey )
    {
        this.principalKey = PrincipalKey.from( principalKey );
    }

    public PrincipalMapper getPrincipal()
    {
        final Optional<? extends Principal> principal =
            beanContext.withService( SecurityService.class, service -> service.getPrincipal( this.principalKey ) );
        if ( principal.isPresent() )
        {
            return new PrincipalMapper( principal.get() );
        }
        return null;
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
