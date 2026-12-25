package com.enonic.xp.lib.auth;

import java.util.List;
import java.util.stream.Collectors;

import com.enonic.xp.lib.common.PrincipalMapper;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.security.PrincipalRelationship;
import com.enonic.xp.security.PrincipalRelationships;
import com.enonic.xp.security.Principals;
import com.enonic.xp.security.SecurityService;

public final class GetMembersHandler
    implements ScriptBean
{
    private PrincipalKey principalKey;

    private BeanContext beanContext;

    public void setPrincipalKey( final String value )
    {
        this.principalKey = PrincipalKey.from( value );
    }

    public List<PrincipalMapper> getMembers()
    {
        final Principals principals = beanContext.withService( SecurityService.class, service -> {
            final PrincipalRelationships relationships = service.getRelationships( this.principalKey );
            final PrincipalKeys principalKeys = relationships.stream().
                map( PrincipalRelationship::getTo ).
                collect( PrincipalKeys.collector() );
            return service.getPrincipals( principalKeys );
        } );
        return principals.stream().map( PrincipalMapper::new ).collect( Collectors.toList() );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }
}
