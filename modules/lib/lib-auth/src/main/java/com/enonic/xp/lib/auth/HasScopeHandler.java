package com.enonic.xp.lib.auth;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.security.token.ScopeService;

@NullMarked
public final class HasScopeHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    private ApplicationKey application;

    private String scope;

    public void setScope( final String scope )
    {
        this.scope = scope;
    }

    public boolean hasScope()
    {
        return beanContext.withService( ScopeService.class, service -> service.hasScope( this.application, this.scope ) );
    }

    public String insufficientScopeChallenge()
    {
        return beanContext.withService( ScopeService.class, service -> service.insufficientScopeChallenge( this.scope ) );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
        this.application = context.getApplicationKey();
    }
}
