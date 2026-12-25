package com.enonic.xp.lib.grid;

import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;
import com.enonic.xp.shared.SharedMap;
import com.enonic.xp.shared.SharedMapService;

public class SharedMapHandler
    implements ScriptBean
{
    private BeanContext beanContext;

    @Override
    public void initialize( final BeanContext context )
    {
        this.beanContext = context;
    }

    public <K, V> SharedMap<K, V> getMap( String mapId )
    {
        return beanContext.withService( SharedMapService.class, service -> service.getSharedMap( mapId ) );
    }
}
