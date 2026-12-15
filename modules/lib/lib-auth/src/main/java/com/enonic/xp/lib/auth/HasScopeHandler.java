package com.enonic.xp.lib.auth;

import java.util.function.Supplier;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.security.token.ScopeService;

@NullMarked
public final class HasScopeHandler
    implements ScriptBean
{
    private Supplier<ScopeService> scopeService;

    private ApplicationKey application;

    private String scope;

    public void setScope( final String scope )
    {
        this.scope = scope;
    }

    public boolean hasScope()
    {
        return this.scopeService.get().hasScope( this.application, this.scope );
    }

    public String insufficientScopeChallenge()
    {
        return this.scopeService.get().insufficientScopeChallenge( this.scope );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.scopeService = context.getService( ScopeService.class );
        this.application = context.getApplicationKey();
    }
}
