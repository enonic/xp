package com.enonic.xp.lib.node;

import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

public class MultiRepoNodeHandleFactory
    implements ScriptBean
{
    private BeanContext beanContext;

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }

    public MultiRepoNodeHandler create( final MultiRepoNodeHandleContext context )
    {
        return MultiRepoNodeHandler.create().
            context( ContextAccessor.current() ).
            searchTargets( context.getSearchTargets() ).
            beanContext( this.beanContext ).
            build();
    }
}
