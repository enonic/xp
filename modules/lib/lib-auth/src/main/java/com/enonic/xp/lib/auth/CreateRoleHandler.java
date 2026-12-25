package com.enonic.xp.lib.auth;

import com.enonic.xp.lib.common.PrincipalMapper;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.security.CreateRoleParams;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.Role;
import com.enonic.xp.security.SecurityService;

public final class CreateRoleHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private String name;

    private String displayName;

    private String description;

    public void setName( final String name )
    {
        this.name = name;
    }

    public void setDisplayName( final String displayName )
    {
        this.displayName = displayName;
    }

    public void setDescription( String description )
    {
        this.description = description;
    }

    public PrincipalMapper createRole()
    {
        final CreateRoleParams params = CreateRoleParams.create().
            roleKey( PrincipalKey.ofRole( name ) ).
            displayName( this.displayName != null ? this.displayName : this.name ).
            description( this.description ).
            build();
        final Role role = beanContext.withService( SecurityService.class, service -> service.createRole( params ) );
        return new PrincipalMapper( role );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
