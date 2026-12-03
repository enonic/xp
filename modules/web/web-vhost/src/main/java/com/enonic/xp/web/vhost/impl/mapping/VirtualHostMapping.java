package com.enonic.xp.web.vhost.impl.mapping;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.IdProviderKeys;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostApiFilter;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;

import static java.util.Objects.requireNonNull;
import static java.util.Objects.requireNonNullElse;

public final class VirtualHostMapping
    implements VirtualHost
{
    private final String name;

    private final String host;

    private final String source;

    private final String target;

    private final int order;

    private final Map<String, String> context;

    private final VirtualHostIdProvidersMapping idProvidersMapping;

    private final String connector;

    private final PrincipalKeys allowedPrincipals;

    private final Set<String> audience;

    private final @Nullable VirtualHostApiFilter apiFilter;

    private final @Nullable Boolean forwarded;

    private final HttpStatus anonymousDeniedStatus;

    private final HttpStatus authenticatedDeniedStatus;

    public VirtualHostMapping( final String name, final String host, final String source, final String target,
                               final VirtualHostIdProvidersMapping idProvidersMapping, final int order )
    {
        this( name, host, source, target, idProvidersMapping, order, Map.of() );
    }

    public VirtualHostMapping( final String name, final String host, final String source, final String target,
                               final VirtualHostIdProvidersMapping idProvidersMapping, final int order, final Map<String, String> context )
    {
        this( name, host, source, target, idProvidersMapping, order, context, DispatchConstants.WEB_CONNECTOR );
    }

    public VirtualHostMapping( final String name, final String host, final String source, final String target,
                               final VirtualHostIdProvidersMapping idProvidersMapping, final int order, final Map<String, String> context,
                               final String connector )
    {
        this( name, host, source, target, idProvidersMapping, order, context, connector, PrincipalKeys.empty() );
    }

    public VirtualHostMapping( final String name, final String host, final String source, final String target,
                               final VirtualHostIdProvidersMapping idProvidersMapping, final int order,
                               @Nullable final Map<String, String> context, @Nullable final String connector,
                               @Nullable final PrincipalKeys allowedPrincipals )
    {
        this( name, host, source, target, idProvidersMapping, order, context, connector, allowedPrincipals, Set.of() );
    }

    public VirtualHostMapping( final String name, final String host, final String source, final String target,
                               final VirtualHostIdProvidersMapping idProvidersMapping, final int order,
                               @Nullable final Map<String, String> context, @Nullable final String connector,
                               @Nullable final PrincipalKeys allowedPrincipals, @Nullable final Set<String> audience )
    {
        this( name, host, source, target, idProvidersMapping, order, context, connector, allowedPrincipals, audience, null );
    }

    public VirtualHostMapping( final String name, final String host, final String source, final String target,
                               final VirtualHostIdProvidersMapping idProvidersMapping, final int order,
                               @Nullable final Map<String, String> context, @Nullable final String connector,
                               @Nullable final PrincipalKeys allowedPrincipals, @Nullable final Set<String> audience,
                               @Nullable final Boolean forwarded )
    {
        this( name, host, source, target, idProvidersMapping, order, context, connector, allowedPrincipals, audience, forwarded,
              HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN );
    }

    public VirtualHostMapping( final String name, final String host, final String source, final String target,
                               final VirtualHostIdProvidersMapping idProvidersMapping, final int order,
                               @Nullable final Map<String, String> context, @Nullable final String connector,
                               @Nullable final PrincipalKeys allowedPrincipals, @Nullable final Set<String> audience,
                               @Nullable final Boolean forwarded, final HttpStatus anonymousDeniedStatus,
                               final HttpStatus authenticatedDeniedStatus )
    {
        requireNonNull( name, "name must be set" );
        requireNonNull( host, "host must be set" );
        requireNonNull( source, "source must be set" );
        requireNonNull( target, "target must be set" );
        requireNonNull( idProvidersMapping, "idProvidersMapping must be set" );

        this.name = name;
        this.host = host;
        this.source = source;
        this.target = target;
        this.idProvidersMapping = idProvidersMapping;
        this.order = order;
        this.context = Collections.unmodifiableMap( requireNonNullElse( context, Map.of() ) );
        this.connector = requireNonNullElse( connector, DispatchConstants.WEB_CONNECTOR );
        this.allowedPrincipals = requireNonNullElse( allowedPrincipals, PrincipalKeys.empty() );
        this.audience = Set.copyOf( requireNonNullElse( audience, Set.of() ) );
        final String apiAllow = this.context.get( VirtualHostApiFilter.CONTEXT_KEY );
        this.apiFilter = apiAllow != null ? VirtualHostApiFilter.parse( apiAllow ) : null;
        this.forwarded = forwarded;
        this.anonymousDeniedStatus = requireNonNull( anonymousDeniedStatus );
        this.authenticatedDeniedStatus = requireNonNull( authenticatedDeniedStatus );
    }

    @Override
    public String getName()
    {
        return this.name;
    }

    @Override
    public String getHost()
    {
        return this.host;
    }

    @Override
    public String getSource()
    {
        return this.source;
    }

    @Override
    public String getTarget()
    {
        return this.target;
    }

    @Override
    public @Nullable IdProviderKey getDefaultIdProviderKey()
    {
        return idProvidersMapping.getDefaultIdProvider();
    }

    @Deprecated
    @Override
    public IdProviderKeys getIdProviderKeys()
    {
        return IdProviderKeys.from( idProvidersMapping.getIdProviders().keySet() );
    }

    @Override
    public Map<IdProviderKey, VirtualHostIdProvider> getIdProviders()
    {
        return idProvidersMapping.getIdProviders();
    }

    @Override
    public String getConnector()
    {
        return connector;
    }

    @Override
    public Set<String> getAudience()
    {
        return audience;
    }

    @Override
    public String identifier( final String scheme, final String host, final int port )
    {
        final boolean defaultPort = port <= 0 || ( "https".equals( scheme ) ? port == 443 : "http".equals( scheme ) && port == 80 );
        final String source = getSource();
        return scheme + "://" + host + ( defaultPort ? "" : ":" + port ) + ( "/".equals( source ) ? "" : source );
    }

    @Override
    public boolean matchesHost( final String serverName )
    {
        for ( final String host : getHost().split( " ", -1 ) )
        {
            final String candidate = host.trim();
            if ( candidate.startsWith( "~" )
                ? Pattern.compile( candidate.substring( 1 ), Pattern.CASE_INSENSITIVE ).matcher( serverName ).matches()
                : candidate.equalsIgnoreCase( serverName ) )
            {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean acceptsAudience( final Set<String> audience, final String self, final @Nullable String requestUrl )
    {
        final Set<String> served = getAudience();
        if ( served.isEmpty() ? audience.contains( self ) : audience.stream().anyMatch( served::contains ) )
        {
            return true;
        }
        if ( requestUrl == null )
        {
            return false;
        }
        final int pathStart = requestUrl.indexOf( '/', requestUrl.indexOf( "://" ) + 3 );
        final String origin = pathStart < 0 ? requestUrl : requestUrl.substring( 0, pathStart );
        final String identifier = origin + ( "/".equals( getSource() ) ? "" : getSource() );
        return audience.stream()
            .anyMatch( aud -> ( aud.equals( identifier ) || aud.startsWith( identifier + "/" ) ) &&
                ( requestUrl.equals( aud ) || requestUrl.startsWith( aud.endsWith( "/" ) ? aud : aud + "/" ) ) );
    }

    @Override
    public PrincipalKeys getAllowedPrincipals()
    {
        return allowedPrincipals;
    }

    @Override
    public Optional<Boolean> getForwarded()
    {
        return Optional.ofNullable( forwarded );
    }

    @Override
    public int getOrder()
    {
        return order;
    }

    @Override
    public Map<String, String> getContext()
    {
        return context;
    }

    @Override
    public Optional<VirtualHostApiFilter> getApiFilter()
    {
        return Optional.ofNullable( apiFilter );
    }

    @Override
    public HttpStatus getAnonymousDeniedStatus()
    {
        return anonymousDeniedStatus;
    }

    @Override
    public HttpStatus getAuthenticatedDeniedStatus()
    {
        return authenticatedDeniedStatus;
    }
}
