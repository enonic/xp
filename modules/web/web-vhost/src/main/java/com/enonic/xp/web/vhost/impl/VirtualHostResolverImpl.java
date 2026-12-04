package com.enonic.xp.web.vhost.impl;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostResolver;
import com.enonic.xp.web.vhost.VirtualHostService;
import com.enonic.xp.web.vhost.impl.mapping.VirtualHostIdProvidersMapping;
import com.enonic.xp.web.vhost.impl.mapping.VirtualHostMapping;

@Component(immediate = true)
public class VirtualHostResolverImpl
    implements VirtualHostResolver
{
    private final List<VirtualHostMatcher> virtualHostMappings;

    @Activate
    public VirtualHostResolverImpl( @Reference final VirtualHostService virtualHostService )
    {
        this.virtualHostMappings = virtualHostService.getVirtualHosts()
            .stream()
            .sorted( Comparator.comparing( VirtualHost::getOrder )
                         .thenComparing( VirtualHost::getSource, Comparator.comparing( String::length ).reversed() )
                         .thenComparing( VirtualHost::getSource ) )
            .flatMap( virtualHost -> Stream.of( virtualHost.getHost().split( " ", -1 ) )
                .map( String::trim )
                .map( host -> new VirtualHostMatcher( host, virtualHost ) ) )
            .collect( Collectors.toList() );
    }

    @Override
    public VirtualHost resolveVirtualHost( final HttpServletRequest req )
    {
        final String serverName = req.getServerName();
        final String connector = (String) req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE );
        final boolean forwarded = Boolean.TRUE.equals( req.getAttribute( DispatchConstants.FORWARDED_ATTRIBUTE ) );
        return virtualHostMappings.stream()
            .map( virtualHost -> virtualHost.matches( serverName, req.getPathInfo(), connector, forwarded ) )
            .filter( Objects::nonNull )
            .findFirst()
            .orElse( null );
    }

    private static final class VirtualHostMatcher
    {
        private final VirtualHost virtualHost;

        private final String originalHost;

        private final Pattern pattern;

        VirtualHostMatcher( String originalHost, VirtualHost virtualHost )
        {
            this.originalHost = originalHost;
            this.virtualHost = virtualHost;
            this.pattern = originalHost.startsWith( "~" ) ? Pattern.compile( originalHost.substring( 1 ), Pattern.CASE_INSENSITIVE ) : null;
        }

        @Nullable
        VirtualHostMapping matches( String serverName, @Nullable String pathInfo, String connector, boolean forwarded )
        {
            if ( !virtualHost.getConnector().equals( connector ) || virtualHost.getForwarded().filter( only -> only != forwarded ).isPresent() )
            {
                return null;
            }
            if ( pattern != null )
            {
                Matcher matcher = pattern.matcher( serverName );
                if ( matcher.matches() && matchesSource( pathInfo ) )
                {
                    return new VirtualHostMapping( virtualHost.getName(), serverName, virtualHost.getSource(),
                                                   matcher.replaceAll( virtualHost.getTarget() ), createIdProvidersMapping(),
                                                   virtualHost.getOrder(), virtualHost.getContext(), virtualHost.getConnector(),
                                                   virtualHost.getAllowedPrincipals(), virtualHost.getAudience(),
                                                   virtualHost.getForwarded().orElse( null ),
                                                   virtualHost.getAnonymousDeniedStatus(),
                                                   virtualHost.getAuthenticatedDeniedStatus() );
                }
            }
            else if ( originalHost.equalsIgnoreCase( serverName ) && matchesSource( pathInfo ) )
            {
                return new VirtualHostMapping( virtualHost.getName(), serverName, virtualHost.getSource(), virtualHost.getTarget(),
                                               createIdProvidersMapping(), virtualHost.getOrder(), virtualHost.getContext(),
                                               virtualHost.getConnector(), virtualHost.getAllowedPrincipals(), virtualHost.getAudience(),
                                               virtualHost.getForwarded().orElse( null ),
                                               virtualHost.getAnonymousDeniedStatus(), virtualHost.getAuthenticatedDeniedStatus() );
            }
            return null;
        }

        boolean matchesSource( String pathInfo )
        {
            return "/".equals( virtualHost.getSource() ) || pathInfo.equals( virtualHost.getSource() ) ||
                pathInfo.startsWith( virtualHost.getSource() + "/" );
        }

        VirtualHostIdProvidersMapping createIdProvidersMapping()
        {
            final VirtualHostIdProvidersMapping.Builder idProvidersMapping = VirtualHostIdProvidersMapping.create();
            virtualHost.getIdProviders().forEach( idProvidersMapping::addIdProviderWithSettings );
            final IdProviderKey defaultIdProvider = virtualHost.getDefaultIdProviderKey();
            if ( defaultIdProvider != null )
            {
                idProvidersMapping.setDefaultIdProvider( defaultIdProvider );
            }
            return idProvidersMapping.build();
        }

    }
}
