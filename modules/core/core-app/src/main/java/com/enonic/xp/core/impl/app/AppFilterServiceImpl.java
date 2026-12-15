package com.enonic.xp.core.impl.app;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.core.impl.app.filter.AppFilter;

/**
 * The filter is read at the start of the node. It decides which applications are installed on this cluster node, and whether one
 * that is not installed here is listed, started or stopped. A change of the filter in the configuration keeps the component, and
 * the components referencing it, in place and takes effect at the next start of the node.
 */
@Component(configurationPid = "com.enonic.xp.app")
public class AppFilterServiceImpl
    implements AppFilterService
{
    private static final Logger LOG = LoggerFactory.getLogger( AppFilterServiceImpl.class );

    private final AppFilter appFilter;

    @Activate
    public AppFilterServiceImpl( final AppConfig config )
    {
        this.appFilter = new AppFilter( config.filter() );
    }

    @Modified
    public void modified( final AppConfig config )
    {
        LOG.info( "Application filter [{}] takes effect at the next start of the node", config.filter() );
    }

    @Override
    public boolean accept( final ApplicationKey key )
    {
        return appFilter.accept( key );
    }
}
