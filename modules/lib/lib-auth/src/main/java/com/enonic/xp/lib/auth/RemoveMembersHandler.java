package com.enonic.xp.lib.auth;

import java.util.Objects;
import java.util.stream.Stream;

import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.PrincipalRelationship;
import com.enonic.xp.security.SecurityService;

public final class RemoveMembersHandler
    implements ScriptBean
{
    private PrincipalKey principalKey;

    private BeanContext beanContext;

    private PrincipalKey[] members;

    public void setPrincipalKey( final String value )
    {
        this.principalKey = PrincipalKey.from( value );
    }

    public void setMembers( final String[] values )
    {
        this.members = Stream.of( values ).filter( Objects::nonNull ).map( PrincipalKey::from ).toArray( PrincipalKey[]::new );
    }

    public void removeMembers()
    {
        if ( this.members.length == 0 )
        {
            return;
        }
        beanContext.withService( SecurityService.class, service -> {
            for ( final PrincipalKey key : this.members )
            {
                service.removeRelationship( PrincipalRelationship.from( this.principalKey ).to( key ) );
            }
            return null;
        } );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
