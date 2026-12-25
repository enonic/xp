package com.enonic.xp.lib.auth;

import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.SecurityService;

public class ChangePasswordHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private String userKey;

    private String password;

    public void changePassword()
    {
        final PrincipalKey principalKey = PrincipalKey.from( userKey );

        beanContext.withService( SecurityService.class, service -> {
            service.setPassword( principalKey, normalize( password ) );
            return null;
        } );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }

    public void setUserKey( final String userKey )
    {
        this.userKey = userKey;
    }

    public void setPassword( final String password )
    {
        this.password = password;
    }

    private String normalize( final String value )
    {
        if ( value == null )
        {
            return null;
        }
        return value.replaceAll( "\\s", "" );
    }
}
