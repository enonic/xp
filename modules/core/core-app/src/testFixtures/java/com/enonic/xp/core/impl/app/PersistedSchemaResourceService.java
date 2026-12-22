package com.enonic.xp.core.impl.app;

import java.util.regex.Pattern;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.core.impl.app.resolver.ApplicationUrlResolver;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.resource.MultiResourceProcessor;
import com.enonic.xp.resource.Resource;
import com.enonic.xp.resource.ResourceKey;
import com.enonic.xp.resource.ResourceKeys;
import com.enonic.xp.resource.ResourceProcessor;
import com.enonic.xp.resource.ResourceService;
import com.enonic.xp.resource.UrlResource;
import com.enonic.xp.vfs.VirtualFile;

/**
 * A resource service serving every application from its persisted schema nodes, the way the resource service serves a global
 * application: for tests of the schema service with a node service and no OSGi framework.
 */
public final class PersistedSchemaResourceService
    implements ResourceService
{
    private final NodeService nodeService;

    public PersistedSchemaResourceService( final NodeService nodeService )
    {
        this.nodeService = nodeService;
    }

    @Override
    public Resource getResource( final ResourceKey resourceKey )
    {
        final Resource resource = resolver( resourceKey.getApplicationKey() ).findResource( resourceKey.getPath() );
        return resource != null ? resource : new UrlResource( resourceKey, null );
    }

    @Override
    public ResourceKeys findFiles( final ApplicationKey key, final String pattern )
    {
        final Pattern compiled = Pattern.compile( pattern );
        return resolver( key ).findFiles()
            .stream()
            .map( path -> ResourceKey.from( key, path ) )
            .filter( resourceKey -> compiled.matcher( resourceKey.getPath() ).find() )
            .collect( ResourceKeys.collector() );
    }

    @Override
    public <K, V> V processResource( final ResourceProcessor<K, V> processor )
    {
        throw new UnsupportedOperationException();
    }

    @Override
    public <K, V> V processResources( final MultiResourceProcessor<K, V> processor )
    {
        throw new UnsupportedOperationException();
    }

    @Override
    public VirtualFile getVirtualFile( final ResourceKey resourceKey )
    {
        throw new UnsupportedOperationException();
    }

    private ApplicationUrlResolver resolver( final ApplicationKey applicationKey )
    {
        return ApplicationFactory.createPersistedSchemaResolver( applicationKey, nodeService );
    }
}
