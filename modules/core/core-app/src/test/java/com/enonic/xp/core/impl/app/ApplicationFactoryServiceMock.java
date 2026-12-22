package com.enonic.xp.core.impl.app;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.osgi.framework.Bundle;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.node.NodeService;

import static org.mockito.Mockito.mock;

public class ApplicationFactoryServiceMock
    implements ApplicationFactoryService
{
    private final NodeService nodeService = mock( NodeService.class );

    private final ApplicationFactory factory;

    private final Map<Bundle, ApplicationAdaptor> map = new HashMap<>();

    public ApplicationFactoryServiceMock()
    {
        this( key -> true );
    }

    public ApplicationFactoryServiceMock( final AppFilterService appFilterService )
    {
        this.factory = new ApplicationFactory( nodeService, appFilterService );
    }

    /**
     * The node service the factory reads the application nodes from: a mock, stubbed by the test.
     */
    public NodeService nodeService()
    {
        return nodeService;
    }

    @Override
    public ApplicationAdaptor getApplication( final Bundle bundle )
    {
        return map.computeIfAbsent( bundle, factory::create );
    }

    @Override
    public Optional<ApplicationAdaptor> findActiveApplication( final ApplicationKey applicationKey )
    {
        return map.entrySet()
            .stream()
            .filter( e -> ApplicationHelper.getApplicationKey( e.getKey() ).equals( applicationKey ) )
            .map( Map.Entry::getValue )
            .findAny();
    }

    @Override
    public Optional<Bundle> findBundle( final ApplicationKey applicationKey )
    {
        return map.keySet().stream().filter( bundle -> ApplicationHelper.getApplicationKey( bundle ).equals( applicationKey ) ).findAny();
    }

    @Override
    public ResourceSource findResourceSource( final ApplicationKey applicationKey, final String resolverName )
    {
        return map.entrySet()
            .stream()
            .filter( e -> ApplicationHelper.getApplicationKey( e.getKey() ).equals( applicationKey ) )
            .findAny()
            .map( e -> new ResourceSource( e.getKey(), e.getValue().getUrlResolver() ) )
            .orElse( ResourceSource.NONE );
    }
}
