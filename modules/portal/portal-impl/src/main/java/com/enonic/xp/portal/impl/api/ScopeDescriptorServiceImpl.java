package com.enonic.xp.portal.impl.api;

import org.jspecify.annotations.NullMarked;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.resource.Resource;
import com.enonic.xp.resource.ResourceKey;
import com.enonic.xp.resource.ResourceProcessor;
import com.enonic.xp.resource.ResourceService;
import com.enonic.xp.security.token.Scopes;

@Component(immediate = true)
@NullMarked
public final class ScopeDescriptorServiceImpl
    implements ScopeDescriptorService
{
    private static final Logger LOG = LoggerFactory.getLogger( ScopeDescriptorServiceImpl.class );

    private static final String PATH = "/apis/scopes.";

    private final ResourceService resourceService;

    @Activate
    public ScopeDescriptorServiceImpl( @Reference final ResourceService resourceService )
    {
        this.resourceService = resourceService;
    }

    @Override
    public Scopes getByApplication( final ApplicationKey application )
    {
        final Scopes scopes = resourceService.processResource(
            new ResourceProcessor.Builder<ApplicationKey, Scopes>().key( application )
                .segment( "scopesDescriptor" )
                .keyTranslator( this::descriptorKey )
                .processor( resource -> load( application, resource ) )
                .build() );
        return scopes == null ? Scopes.empty() : scopes;
    }

    private ResourceKey descriptorKey( final ApplicationKey application )
    {
        final ResourceKey yaml = ResourceKey.from( application, PATH + "yaml" );
        return resourceService.getResource( yaml ).exists() ? yaml : ResourceKey.from( application, PATH + "yml" );
    }

    /**
     * Parses a scopes descriptor. An invalid descriptor is logged and results in an empty list. The result is cached
     * until the application changes, therefore the warning is logged once.
     */
    private static Scopes load( final ApplicationKey application, final Resource resource )
    {
        try
        {
            return YmlScopesDescriptorParser.parse( resource.readString(), application );
        }
        catch ( RuntimeException e )
        {
            LOG.warn( "The scopes descriptor of application [{}] is not valid, so it defines no scopes: {}", application,
                      e.getMessage() );
            return Scopes.empty();
        }
    }
}
