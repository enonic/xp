package com.enonic.xp.core.impl.app;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.core.impl.app.filter.AppFilter;

/**
 * A change of the filter in the configuration is applied in place: the component stays, so do the components referencing it.
 * The filter decides which applications are installed on this cluster node, and whether one that is not installed here is
 * listed, started or stopped; what the changed filter says about an application this cluster node already serves, installed
 * here or served from its node, takes effect at the next start of the node.
 */
@Component(configurationPid = "com.enonic.xp.app")
public class AppFilterServiceImpl
    implements AppFilterService
{
    private volatile AppFilter appFilter;

    @Activate
    public AppFilterServiceImpl( final AppConfig config )
    {
        modified( config );
    }

    @Modified
    public void modified( final AppConfig config )
    {
        this.appFilter = new AppFilter( config.filter() );
    }

    @Override
    public boolean accept( final ApplicationKey key )
    {
        return appFilter.accept( key );
    }
}
