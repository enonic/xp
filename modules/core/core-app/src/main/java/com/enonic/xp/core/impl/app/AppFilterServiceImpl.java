package com.enonic.xp.core.impl.app;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.core.impl.app.filter.AppFilter;

/**
 * The filter decides which global applications are started on this cluster node: the bundle of every application is installed
 * here, an application the filter excludes stays stopped and cannot be started here, stopping it is allowed. A local
 * application is deployed from the deploy directory of this node and a system application is provisioned by the launcher:
 * both start whatever the filter says. A change of the filter in the configuration reactivates the component and the
 * components referencing it: the application service uninstalls the global and local applications on the way down, and the
 * deployers install them again on the way up, the global ones under the new filter, the local ones from the deploy
 * directory, see {@link ApplicationServiceImpl#deactivate()}.
 */
@Component(configurationPid = "com.enonic.xp.app")
public class AppFilterServiceImpl
    implements AppFilterService
{
    private final AppFilter appFilter;

    @Activate
    public AppFilterServiceImpl( final AppConfig config )
    {
        this.appFilter = new AppFilter( config.filter() );
    }

    @Override
    public boolean accept( final ApplicationKey key )
    {
        return appFilter.accept( key );
    }
}
