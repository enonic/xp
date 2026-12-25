package com.enonic.xp.lib.auth;

import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.PrincipalNotFoundException;
import com.enonic.xp.security.SecurityService;

public final class DeletePrincipalHandler
    implements ScriptBean
{
    private PrincipalKey principalKey;

    private BeanContext beanContext;

    public void setPrincipalKey( final String principalKey )
    {
        this.principalKey = PrincipalKey.from( principalKey );
    }

    public boolean deletePrincipal()
    {
        if ( PrincipalKey.ofAnonymous().equals( principalKey ) || PrincipalKey.ofSuperUser().equals( principalKey ) )
        {
            throw new IllegalArgumentException( "Not allowed to delete principal [" + principalKey + "]" );
        }

        try
        {
            return beanContext.withService( SecurityService.class, service -> {
                service.deletePrincipal( this.principalKey );
                return true;
            } );
        }
        catch ( PrincipalNotFoundException e )
        {
        }
        return false;
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
