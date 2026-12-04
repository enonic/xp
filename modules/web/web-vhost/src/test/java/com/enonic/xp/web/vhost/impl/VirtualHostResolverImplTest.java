package com.enonic.xp.web.vhost.impl;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;
import com.enonic.xp.web.vhost.VirtualHostResolver;
import com.enonic.xp.web.vhost.VirtualHostService;
import com.enonic.xp.web.vhost.impl.mapping.VirtualHostIdProvidersMapping;
import com.enonic.xp.web.vhost.impl.mapping.VirtualHostMapping;

import static java.util.Objects.requireNonNullElse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VirtualHostResolverImplTest
{
    private VirtualHostMapping virtualHostMapping;

    private VirtualHostService virtualHostService;

    @BeforeEach
    void setUp()
    {
        this.virtualHostService = mock( VirtualHostService.class );
    }

    @Test
    void testMatches_wrongHost()
    {
        this.virtualHostMapping =
            new VirtualHostMapping( "mymapping", "foo.no", "/", "/a", VirtualHostIdProvidersMapping.create().build(), 0 );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( this.virtualHostMapping ) );

        VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );

        HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "localhost" );
        when( req.getPathInfo() ).thenReturn( "/a/b" );

        assertNull( virtualHostResolver.resolveVirtualHost( req ) );
    }

    @Test
    void testMatches_wrongSource()
    {
        this.virtualHostMapping =
            new VirtualHostMapping( "mymapping", "foo.no", "/b", "/a", VirtualHostIdProvidersMapping.create().build(), 0 );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( this.virtualHostMapping ) );

        VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );

        HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "foo.no" );
        when( req.getPathInfo() ).thenReturn( "/a" );

        assertNull( virtualHostResolver.resolveVirtualHost( req ) );
    }

    @Test
    void testMatches_host()
    {
        this.virtualHostMapping =
            new VirtualHostMapping( "mymapping", "foo.no", "/", "/a", VirtualHostIdProvidersMapping.create().build(), 0 );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( this.virtualHostMapping ) );

        VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );

        HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "foo.no" );
        when( req.getPathInfo() ).thenReturn( "/a/b" );

        assertNotNull( virtualHostResolver.resolveVirtualHost( req ) );
    }

    @Test
    void testResolve()
    {
        final List<VirtualHost> virtualHosts = new ArrayList<>();

        virtualHosts.add( createVirtualHostMapping( "a", "localhost", "/", "/other/a", 0 ) );
        virtualHosts.add( createVirtualHostMapping( "b", "enonic.com ~example\\.(?<cc>.+)", "/", "/other/d", 0 ) );

        when( virtualHostService.getVirtualHosts() ).thenReturn( virtualHosts );

        HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "eXampLe.com" );

        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );

        final VirtualHost mapping = virtualHostResolver.resolveVirtualHost( req );

        assertNotNull( mapping );
        assertEquals( "b", mapping.getName() );
    }

    @Test
    void testResolve_notFound()
    {
        final List<VirtualHost> virtualHosts = new ArrayList<>();

        virtualHosts.add( createVirtualHostMapping( "a", "localhost", "/", "/other/a", 0 ) );
        virtualHosts.add( createVirtualHostMapping( "b", "domain.com", "/", "/other/b", 0 ) );

        when( virtualHostService.getVirtualHosts() ).thenReturn( virtualHosts );

        HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "foo.no" );

        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );

        final VirtualHost mapping = virtualHostResolver.resolveVirtualHost( req );

        assertNull( mapping );
    }

    @Test
    void testResolve_multipleHosts()
    {
        final List<VirtualHost> virtualHosts = new ArrayList<>();
        virtualHosts.add( createVirtualHostMapping( "a", "subdomain.com", "/source", "/other/a", 1 ) );
        virtualHosts.add( createVirtualHostMapping( "c", "domain.com ~(?<sub>.+)\\.domain\\.com", "/", "/other/c/${sub}", 1 ) );
        virtualHosts.add( createVirtualHostMapping( "b", "domain.com", "/", "/other/b", 1 ) );
        virtualHosts.add( createVirtualHostMapping( "d", "no.domain.com", "/", "/other/d", 1 ) );
        virtualHosts.add( createVirtualHostMapping( "e", "~.+", "/", "/other/e", 2 ) );

        when( virtualHostService.getVirtualHosts() ).thenReturn( virtualHosts );

        HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "no.domain.com" );
        when( req.getPathInfo() ).thenReturn( URI.create( "https://no.domain.com" ).getPath() );

        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );
        VirtualHost mapping = virtualHostResolver.resolveVirtualHost( req );

        assertNotNull( mapping );
        assertEquals( "c", mapping.getName() );
        assertEquals( "/other/c/no", mapping.getTarget() );
        assertEquals( "no.domain.com", mapping.getHost() );

        when( req.getServerName() ).thenReturn( "foo.com" );
        when( req.getRequestURI() ).thenReturn( URI.create( "https://foo.com" ).getPath() );

        mapping = virtualHostResolver.resolveVirtualHost( req );

        assertNotNull( mapping );
        assertEquals( "e", mapping.getName() );
    }

    @Test
    void test_matchesVHostWithLongestSourceAndEqualHosts()
    {
        final List<VirtualHost> virtualHosts = new ArrayList<>();
        virtualHosts.add( createVirtualHostMapping( "a", "no.domain.com", "/source", "/other/a", 0 ) );
        virtualHosts.add( createVirtualHostMapping( "b", "~(?<sub>.+)\\.domain\\.com", "/source/path", "/other/b/${sub}", 0 ) );

        when( virtualHostService.getVirtualHosts() ).thenReturn( virtualHosts );

        HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "no.domain.com" );
        when( req.getPathInfo() ).thenReturn( URI.create( "https://no.domain.com/source/path/123" ).getPath() );

        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );
        VirtualHost mapping = virtualHostResolver.resolveVirtualHost( req );

        assertNotNull( mapping );
        assertEquals( "b", mapping.getName() );
        assertEquals( "/other/b/no", mapping.getTarget() );
        assertEquals( "no.domain.com", mapping.getHost() );
    }

    @Test
    void testResolve_multipleHosts_sortedBySource_reversed()
    {
        final List<VirtualHost> virtualHosts = new ArrayList<>();
        virtualHosts.add( createVirtualHostMapping( "a", "no.domain.com", "/source", "/other/a", 1 ) );
        virtualHosts.add( createVirtualHostMapping( "b", "domain.com ~(?<sub>.+)\\.domain\\.com", "/", "/other/b/${sub}", 1 ) );
        virtualHosts.add( createVirtualHostMapping( "c", "domain.com", "/", "/other/c", 1 ) );

        when( virtualHostService.getVirtualHosts() ).thenReturn( virtualHosts );

        HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "no.domain.com" );
        when( req.getPathInfo() ).thenReturn( URI.create( "https://no.domain.com" ).getPath() );

        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );
        VirtualHost mapping = virtualHostResolver.resolveVirtualHost( req );

        assertNotNull( mapping );
        assertEquals( "b", mapping.getName() );
        assertEquals( "/other/b/no", mapping.getTarget() );
        assertEquals( "/", mapping.getSource() );
    }

    @Test
    void testMatchesHostInLowerCase()
    {
        final List<VirtualHost> virtualHosts = new ArrayList<>();
        virtualHosts.add( createVirtualHostMapping( "a", "doMain.com", "/source", "/other/a", 1 ) );
        virtualHosts.add( createVirtualHostMapping( "b", "no.domain.com", "/", "/other/b", 1 ) );

        when( virtualHostService.getVirtualHosts() ).thenReturn( virtualHosts );

        HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "DoMaIn.com" );
        when( req.getPathInfo() ).thenReturn( URI.create( "https://domain.com/source" ).getPath() );

        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );
        VirtualHost mapping = virtualHostResolver.resolveVirtualHost( req );

        assertNotNull( mapping );
        assertEquals( "a", mapping.getName() );
        assertEquals( "/other/a", mapping.getTarget() );
    }

    @Test
    void testResolve_multipleHosts_sortedBySource_natural()
    {
        final List<VirtualHost> virtualHosts = new ArrayList<>();
        virtualHosts.add( createVirtualHostMapping( "a", "no.domain.com", "/", "/other/a", 1 ) );
        virtualHosts.add( createVirtualHostMapping( "b", "domain.com ~(?<sub>.+)\\.domain\\.com", "/source", "/other/b/${sub}", 1 ) );
        virtualHosts.add( createVirtualHostMapping( "c", "domain.com", "/", "/other/c", 1 ) );

        when( virtualHostService.getVirtualHosts() ).thenReturn( virtualHosts );

        HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "no.domain.com" );
        when( req.getPathInfo() ).thenReturn( URI.create( "https://no.domain.com" ).getPath() );

        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );
        VirtualHost mapping = virtualHostResolver.resolveVirtualHost( req );

        assertNotNull( mapping );
        assertEquals( "a", mapping.getName() );
        assertEquals( "/other/a", mapping.getTarget() );
        assertEquals( "/", mapping.getSource() );
    }

    @Test
    void testResolve_NotMatched()
    {
        final List<VirtualHost> virtualHosts = new ArrayList<>();
        virtualHosts.add( createVirtualHostMapping( "a", "domain.com", "/source", "/other/a", 1 ) );
        virtualHosts.add( createVirtualHostMapping( "b", "domain.com", "/", "/other/b", 1 ) );

        when( virtualHostService.getVirtualHosts() ).thenReturn( virtualHosts );

        HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "foo.com" );

        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );
        assertNull( virtualHostResolver.resolveVirtualHost( req ) );
    }

    @Test
    void testResolveVirtualHostWithContextConfig()
    {
        final List<VirtualHost> virtualHosts = new ArrayList<>();
        virtualHosts.add( createVirtualHostMapping( "a", "domain.com", "/source", "/other/a", 1, Map.of( "k1", "v1", "k2", "v2" ) ) );
        virtualHosts.add( createVirtualHostMapping( "b", "domain.com", "/", "/other/b", 1 ) );

        when( virtualHostService.getVirtualHosts() ).thenReturn( virtualHosts );

        HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "domain.com" );
        when( req.getPathInfo() ).thenReturn( "/source" );

        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );
        final VirtualHost virtualHost = virtualHostResolver.resolveVirtualHost( req );
        assertNotNull( virtualHost );

        final Map<String, String> contextConfig = virtualHost.getContext();
        assertNotNull( contextConfig );
        assertEquals( contextConfig.get( "k1" ), "v1" );
        assertEquals( contextConfig.get( "k2" ), "v2" );
    }

    @Test
    void testMatches_connector()
    {
        final VirtualHostMapping apiMapping =
            new VirtualHostMapping( "mgmt", "admin.enonic.com", "/", "/", VirtualHostIdProvidersMapping.create().build(), 0, Map.of(),
                                    DispatchConstants.MANAGEMENT_CONNECTOR );
        final VirtualHostMapping xpMapping = createVirtualHostMapping( "web", "admin.enonic.com", "/", "/", 1 );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( apiMapping, xpMapping ) );

        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );

        final HttpServletRequest apiReq = mock( HttpServletRequest.class );
        when( apiReq.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( apiReq.getServerName() ).thenReturn( "admin.enonic.com" );
        when( apiReq.getPathInfo() ).thenReturn( "/repo" );
        when( apiReq.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.MANAGEMENT_CONNECTOR );

        final VirtualHost resolvedForApi = virtualHostResolver.resolveVirtualHost( apiReq );
        assertNotNull( resolvedForApi );
        assertEquals( "mgmt", resolvedForApi.getName() );

        // no connector attribute means the xp connector, which the api-only mapping must not match
        final HttpServletRequest xpReq = mock( HttpServletRequest.class );
        when( xpReq.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( xpReq.getServerName() ).thenReturn( "admin.enonic.com" );
        when( xpReq.getPathInfo() ).thenReturn( "/repo" );

        final VirtualHost resolvedForXp = virtualHostResolver.resolveVirtualHost( xpReq );
        assertNotNull( resolvedForXp );
        assertEquals( "web", resolvedForXp.getName() );

        final HttpServletRequest statusReq = mock( HttpServletRequest.class );
        when( statusReq.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( statusReq.getServerName() ).thenReturn( "admin.enonic.com" );
        when( statusReq.getPathInfo() ).thenReturn( "/" );
        when( statusReq.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.STATISTICS_CONNECTOR );

        assertNull( virtualHostResolver.resolveVirtualHost( statusReq ) );
    }

    @Test
    void resolved_host_keeps_the_id_providers_settings()
    {
        final VirtualHostIdProvider settings = VirtualHostIdProvider.create().flows( Set.of( "login", "device" ) ).build();
        final VirtualHostIdProvidersMapping idProviders =
            VirtualHostIdProvidersMapping.create().addIdProviderWithSettings( IdProviderKey.system(), settings ).build();
        when( virtualHostService.getVirtualHosts() ).thenReturn(
            List.of( new VirtualHostMapping( "admin", "domain.com", "/admin", "/admin", idProviders, 1 ) ) );

        final HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "domain.com" );
        when( req.getPathInfo() ).thenReturn( "/admin" );

        final VirtualHost resolved = new VirtualHostResolverImpl( virtualHostService ).resolveVirtualHost( req );
        assertNotNull( resolved );
        assertEquals( settings, resolved.getIdProviders().get( IdProviderKey.system() ) );
    }

    @Test
    void resolved_host_keeps_the_default_id_provider()
    {
        final VirtualHostIdProvidersMapping idProviders = VirtualHostIdProvidersMapping.create()
            .addIdProviderKey( IdProviderKey.from( "a" ) )
            .setDefaultIdProvider( IdProviderKey.from( "b" ) )
            .build();

        final VirtualHost resolved = resolve( idProviders );

        assertEquals( IdProviderKey.from( "b" ), resolved.getDefaultIdProviderKey() );
        assertThat( resolved.getIdProviders().keySet() ).containsExactly( IdProviderKey.from( "b" ), IdProviderKey.from( "a" ) );
    }

    @Test
    void resolved_host_without_a_default_id_provider_has_none()
    {
        final VirtualHostIdProvidersMapping idProviders =
            VirtualHostIdProvidersMapping.create().addIdProviderKey( IdProviderKey.from( "a" ) ).build();

        final VirtualHost resolved = resolve( idProviders );

        assertNull( resolved.getDefaultIdProviderKey() );
        assertThat( resolved.getIdProviders().keySet() ).containsExactly( IdProviderKey.from( "a" ) );
    }

    private VirtualHost resolve( final VirtualHostIdProvidersMapping idProviders )
    {
        when( virtualHostService.getVirtualHosts() ).thenReturn(
            List.of( new VirtualHostMapping( "api", "~.*\\.domain\\.com", "/", "/", idProviders, 1 ) ) );

        final HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
        when( req.getServerName() ).thenReturn( "api.domain.com" );
        when( req.getPathInfo() ).thenReturn( "/" );

        final VirtualHost resolved = new VirtualHostResolverImpl( virtualHostService ).resolveVirtualHost( req );
        assertNotNull( resolved );
        return resolved;
    }

    private VirtualHostMapping createVirtualHostMapping( String name, String host, String source, String target, Integer order,
                                                         Map<String, String> contextConfig )
    {
        return new VirtualHostMapping( name, host, source, target, VirtualHostIdProvidersMapping.create().build(),
                                       requireNonNullElse( order, Integer.MAX_VALUE ), contextConfig );
    }

    private VirtualHostMapping createVirtualHostMapping( String name, String host, String source, String target, Integer order )
    {
        return createVirtualHostMapping( name, host, source, target, order, null );
    }


    @Test
    void mappingForRequestsThatWereNotForwarded()
    {
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( statisticsMapping( false ) ) );
        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );
        final HttpServletRequest req = statisticsRequest();

        final VirtualHost resolved = virtualHostResolver.resolveVirtualHost( req );
        assertNotNull( resolved );
        assertThat( resolved.getForwarded() ).contains( false );

        when( req.getAttribute( DispatchConstants.FORWARDED_ATTRIBUTE ) ).thenReturn( Boolean.TRUE );
        assertNull( virtualHostResolver.resolveVirtualHost( req ) );
    }

    @Test
    void mappingForForwardedRequests()
    {
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( statisticsMapping( true ) ) );
        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );
        final HttpServletRequest req = statisticsRequest();

        assertNull( virtualHostResolver.resolveVirtualHost( req ) );

        when( req.getAttribute( DispatchConstants.FORWARDED_ATTRIBUTE ) ).thenReturn( Boolean.TRUE );
        assertNotNull( virtualHostResolver.resolveVirtualHost( req ) );
    }

    @Test
    void mappingWithoutForwardedSettingServesBoth()
    {
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( statisticsMapping( null ) ) );
        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );
        final HttpServletRequest req = statisticsRequest();

        assertNotNull( virtualHostResolver.resolveVirtualHost( req ) );

        when( req.getAttribute( DispatchConstants.FORWARDED_ATTRIBUTE ) ).thenReturn( Boolean.TRUE );
        assertNotNull( virtualHostResolver.resolveVirtualHost( req ) );
    }

    private static VirtualHostMapping statisticsMapping( final Boolean forwarded )
    {
        return new VirtualHostMapping( "stats", "localhost", "/", "/", VirtualHostIdProvidersMapping.create().build(), 0, Map.of(),
                                       DispatchConstants.STATISTICS_CONNECTOR, null, Set.of(), forwarded );
    }

    private static HttpServletRequest statisticsRequest()
    {
        final HttpServletRequest req = mock( HttpServletRequest.class );
        when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.STATISTICS_CONNECTOR );
        when( req.getServerName() ).thenReturn( "localhost" );
        when( req.getPathInfo() ).thenReturn( "/metrics" );
        return req;
    }

    @Test
    void testMatches_keepsDeniedStatus()
    {
        final VirtualHostMapping plain =
            new VirtualHostMapping( "plain", "foo.no", "/", "/a", VirtualHostIdProvidersMapping.create().build(), 0, Map.of(), null, null,
                                    null, null, HttpStatus.NOT_FOUND, HttpStatus.PAYMENT_REQUIRED );
        final VirtualHostMapping pattern =
            new VirtualHostMapping( "pattern", "~bar\\.no", "/", "/b", VirtualHostIdProvidersMapping.create().build(), 0, Map.of(), null,
                                    null, null, null, HttpStatus.NOT_FOUND, HttpStatus.PAYMENT_REQUIRED );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of( plain, pattern ) );

        final VirtualHostResolver virtualHostResolver = new VirtualHostResolverImpl( virtualHostService );

        for ( final String serverName : List.of( "foo.no", "bar.no" ) )
        {
            final HttpServletRequest req = mock( HttpServletRequest.class );
            when( req.getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ).thenReturn( DispatchConstants.WEB_CONNECTOR );
            when( req.getServerName() ).thenReturn( serverName );
            when( req.getPathInfo() ).thenReturn( "/c" );

            final VirtualHost virtualHost = virtualHostResolver.resolveVirtualHost( req );
            assertEquals( HttpStatus.NOT_FOUND, virtualHost.getAnonymousDeniedStatus() );
            assertEquals( HttpStatus.PAYMENT_REQUIRED, virtualHost.getAuthenticatedDeniedStatus() );
        }
    }
}
