package com.enonic.xp.portal.impl.handler.api;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;

import com.google.common.net.MediaType;

import com.enonic.xp.api.ApiDescriptor;
import com.enonic.xp.api.ApiDescriptorService;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.portal.impl.api.ApiConfig;
import com.enonic.xp.portal.impl.api.ApiIndexMode;
import com.enonic.xp.portal.impl.api.DynamicUniversalApiHandlerRegistry;
import com.enonic.xp.portal.impl.handler.PathMatchers;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.server.RunMode;
import com.enonic.xp.web.HttpMethod;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.handler.BaseWebHandler;
import com.enonic.xp.web.handler.WebHandler;
import com.enonic.xp.web.handler.WebHandlerChain;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostApiFilter;
import com.enonic.xp.web.vhost.VirtualHostHelper;

import static java.util.Objects.requireNonNullElse;

@Component(immediate = true, service = WebHandler.class, configurationPid = "com.enonic.xp.api")
public class ApiIndexHandler
    extends BaseWebHandler
{
    private final ApplicationService applicationService;

    private final ApiDescriptorService apiDescriptorService;

    private final DynamicUniversalApiHandlerRegistry universalApiHandlerRegistry;

    private volatile ApiIndexMode apiIndexMode;

    @Activate
    public ApiIndexHandler( @Reference final ApplicationService applicationService,
                            @Reference final ApiDescriptorService apiDescriptorService,
                            @Reference final DynamicUniversalApiHandlerRegistry universalApiHandlerRegistry )
    {
        super( -49, EnumSet.of( HttpMethod.GET, HttpMethod.OPTIONS ) );
        this.applicationService = applicationService;
        this.apiDescriptorService = apiDescriptorService;
        this.universalApiHandlerRegistry = universalApiHandlerRegistry;
    }

    @Activate
    @Modified
    public void activate( final ApiConfig config )
    {
        this.apiIndexMode = ApiIndexMode.from( config.api_index_enabled() );
    }

    @Override
    protected boolean canHandle( final WebRequest webRequest )
    {
        final boolean isIndexEnabled = apiIndexMode == ApiIndexMode.ON || ( apiIndexMode == ApiIndexMode.AUTO && RunMode.isDev() );
        final String basePath = webRequest.getBasePath();
        return isIndexEnabled && ( PathMatchers.API_BASE.equals( basePath ) || PathMatchers.API_PREFIX.equals( basePath ) );
    }

    @Override
    protected WebResponse doHandle( final WebRequest webRequest, final WebResponse webResponse, final WebHandlerChain webHandlerChain )
        throws Exception
    {
        return WebResponse.create().contentType( MediaType.JSON_UTF_8 ).body( Map.of( "resources", getApiResources( webRequest ) ) ).build();
    }

    private List<Map<String, Object>> getApiResources( final WebRequest webRequest )
    {
        final String connector = webRequest.getRawRequest() != null
            ? (String) webRequest.getRawRequest().getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE )
            : null;

        final String mountFilter = DispatchConstants.MANAGEMENT_CONNECTOR.equals( connector ) ? "management" : "web";

        final VirtualHost virtualHost =
            webRequest.getRawRequest() != null ? VirtualHostHelper.getVirtualHost( webRequest.getRawRequest() ) : null;
        final Optional<VirtualHostApiFilter> apiFilter =
            virtualHost != null ? virtualHost.getApiFilter() : Optional.empty();

        final Predicate<ApiDescriptor> listed = apiDescriptor -> apiDescriptor.getMount().contains( mountFilter ) &&
            apiFilter.map( filter -> filter.accept( apiDescriptor.getKey() ) ).orElse( true );

        return Stream.concat( universalApiHandlerRegistry.getAllApiHandlers()
                                  .stream()
                                  .filter( handler -> listed.test( handler.getApiDescriptor() ) )
                                  .map( handler -> map( handler.getApiDescriptor(), handler.getSupportedScopes() ) ),
                              applicationService.getInstalledApplications()
                                  .stream()
                                  .flatMap( application -> apiDescriptorService.getByApplication( application.getKey() ).stream() )
                                  .filter( listed )
                                  .map( apiDescriptor -> map( apiDescriptor, apiDescriptor.getSupportedScopes() ) ) ).toList();
    }

    private Map<String, Object> map( final ApiDescriptor apiDescriptor, final Set<String> supportedScopes )
    {
        final DescriptorKey descriptorKey = apiDescriptor.getKey();

        final Map<String, Object> result = new LinkedHashMap<>();

        result.put( "descriptor", descriptorKey.toString() );
        result.put( "application", descriptorKey.getApplicationKey().toString() );
        result.put( "name", descriptorKey.getName() );
        result.put( "allowedPrincipals", requireNonNullElse( apiDescriptor.getAllowedPrincipals(), PrincipalKeys.empty() )
            .stream()
            .map( PrincipalKey::toString )
            .toList() );
        result.put( "title", apiDescriptor.getTitle() );
        result.put( "description", apiDescriptor.getDescription() );
        result.put( "documentationUrl", apiDescriptor.getDocumentationUrl() );
        result.put( "mount", apiDescriptor.getMount() );
        result.put( "supportedScopes", supportedScopes.stream().sorted().toList() );

        return result;
    }
}
