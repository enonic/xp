package com.enonic.xp.web.vhost.impl.config;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.PrincipalKeys;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.vhost.IdProviderFlow;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostApiFilter;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.AssertionsForInterfaceTypes.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VirtualHostConfigMapTest
{
    private Map<String, String> map;

    @BeforeEach
    void setup()
    {
        map = new HashMap<>();
    }

    @Test
    void testEmptyMap()
    {
        final VirtualHostConfigMap virtualHostConfigMap = new VirtualHostConfigMap( map );

        assertFalse( virtualHostConfigMap.isEnabled() );
        assertEquals( 0, virtualHostConfigMap.buildMappings().size() );
    }

    @Test
    void testEnabled()
    {
        map.put( "enabled", "true" );
        assertTrue( new VirtualHostConfigMap( map ).isEnabled() );
    }

    @Test
    void testDisabled()
    {
        map.put( "enabled", "false" );
        assertFalse( new VirtualHostConfigMap( map ).isEnabled() );
    }


    @Test
    void testDefaultVirtualHostConfig()
    {
        map.put( "mapping.myapp.host", "" );

        final VirtualHostConfigMap virtualHostConfig = new VirtualHostConfigMap( map );
        final VirtualHost virtualHost = virtualHostConfig.buildMappings().get( 0 );

        assertEquals( "myapp", virtualHost.getName() );
        assertEquals( "localhost", virtualHost.getHost() );
        assertEquals( "/", virtualHost.getSource() );
        assertEquals( "/", virtualHost.getTarget() );
        assertNull( virtualHost.getDefaultIdProviderKey() );
        assertEquals( 0, virtualHost.getIdProviderKeys().getSize() );
    }

    @Test
    void testGetSource()
    {
        map.put( "mapping.myapp.source", "/" );
        VirtualHostConfigMap virtualHostConfig = new VirtualHostConfigMap( map );
        VirtualHost virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "/", virtualHost.getSource() );

        map.put( "mapping.myapp.source", "a/b" );
        virtualHostConfig = new VirtualHostConfigMap( map );
        virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "/a/b", virtualHost.getSource() );

        map.put( "mapping.myapp.source", "a/b/" );
        virtualHostConfig = new VirtualHostConfigMap( map );
        virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "/a/b", virtualHost.getSource() );

        map.put( "mapping.myapp.source", "/a/b/" );
        virtualHostConfig = new VirtualHostConfigMap( map );
        virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "/a/b", virtualHost.getSource() );

        map.put( "mapping.myapp.source", "/a/b//" );
        virtualHostConfig = new VirtualHostConfigMap( map );
        virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "/a/b/", virtualHost.getSource() );

        map.put( "mapping.myapp.source", "//a/b/" );
        virtualHostConfig = new VirtualHostConfigMap( map );
        virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "//a/b", virtualHost.getSource() );

    }

    @Test
    void testGetTarget()
    {
        map.put( "mapping.myapp.target", "/" );
        VirtualHostConfigMap virtualHostConfig = new VirtualHostConfigMap( map );
        VirtualHost virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "/", virtualHost.getTarget() );

        map.put( "mapping.myapp.target", "a/b" );
        virtualHostConfig = new VirtualHostConfigMap( map );
        virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "/a/b", virtualHost.getTarget() );

        map.put( "mapping.myapp.target", "a/b/" );
        virtualHostConfig = new VirtualHostConfigMap( map );
        virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "/a/b", virtualHost.getTarget() );

        map.put( "mapping.myapp.target", "/a/b/" );
        virtualHostConfig = new VirtualHostConfigMap( map );
        virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "/a/b", virtualHost.getTarget() );

        map.put( "mapping.myapp.target", "/a/b//" );
        virtualHostConfig = new VirtualHostConfigMap( map );
        virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "/a/b/", virtualHost.getTarget() );

        map.put( "mapping.myapp.target", "//a/b/" );
        virtualHostConfig = new VirtualHostConfigMap( map );
        virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "//a/b", virtualHost.getTarget() );
    }

    @Test
    void testHostOrder()
    {
        map.put( "mapping.myapp1.order", "3" );
        map.put( "mapping.myapp2.order", "1" );
        map.put( "mapping.myapp3.order", "2" );

        VirtualHostConfigMap virtualHostConfig = new VirtualHostConfigMap( map );

        final List<VirtualHost> virtualHosts = virtualHostConfig.buildMappings();
        assertThat( virtualHosts.stream().map( VirtualHost::getName ) ).containsExactly( "myapp2", "myapp3", "myapp1" );
    }

    @Test
    void testSourceOrder()
    {
        map.put( "mapping.myapp1.source", "/a" );
        map.put( "mapping.myapp2.source", "/a/b/c" );
        map.put( "mapping.myapp3.source", "/a/b" );

        VirtualHostConfigMap virtualHostConfig = new VirtualHostConfigMap( map );

        final List<VirtualHost> virtualHosts = virtualHostConfig.buildMappings();
        assertThat( virtualHosts.stream().map( VirtualHost::getName ) ).containsExactly( "myapp2", "myapp3", "myapp1" );
    }

    @Test
    void testDefaultIdProvider()
    {
        map.put( "mapping.myapp1.idProvider.system", "default" );
        map.put( "mapping.myapp1.idProvider.myProvider", "enabled" );

        VirtualHostConfigMap virtualHostConfig = new VirtualHostConfigMap( map );

        VirtualHost virtualHost = virtualHostConfig.buildMappings().get( 0 );
        assertEquals( "system", virtualHost.getDefaultIdProviderKey().toString() );
        assertEquals( 2, virtualHost.getIdProviderKeys().getSize() );
        assertTrue( virtualHost.getIdProviderKeys().contains( IdProviderKey.from( "myProvider" ) ) );
    }

    @Test
    void enabled_id_providers_without_a_default_have_no_default()
    {
        map.put( "mapping.myapp1.idProvider.system", "enabled" );
        map.put( "mapping.myapp1.idProvider.myProvider", "enabled" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertNull( virtualHost.getDefaultIdProviderKey() );
        assertEquals( Set.of( IdProviderKey.system(), IdProviderKey.from( "myProvider" ) ), virtualHost.getIdProviders().keySet() );
    }

    @Test
    void the_default_id_provider_comes_first()
    {
        map.put( "mapping.myapp1.idProvider.aProvider", "enabled" );
        map.put( "mapping.myapp1.idProvider.zProvider", "default" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( IdProviderKey.from( "zProvider" ), virtualHost.getDefaultIdProviderKey() );
        assertThat( virtualHost.getIdProviders().keySet() ).containsExactly( IdProviderKey.from( "zProvider" ),
                                                                           IdProviderKey.from( "aProvider" ) );
    }

    @Test
    void testIdProviderFlows_default()
    {
        map.put( "mapping.myapp1.idProvider.system", "default" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( Set.of( IdProviderKey.system() ), virtualHost.getIdProviders().keySet() );
        assertEquals( Set.of(), virtualHost.getIdProviders().get( IdProviderKey.system() ).getFlows() );
    }

    @Test
    void testIdProviderFlows_explicit()
    {
        map.put( "mapping.myapp1.idProvider.system", "default" );
        map.put( "mapping.myapp1.idProvider.system.flows", "autologin" );
        map.put( "mapping.myapp1.idProvider.myProvider", "enabled" );
        map.put( "mapping.myapp1.idProvider.myProvider.flows", "login" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( "system", virtualHost.getDefaultIdProviderKey().toString() );
        assertEquals( Set.of( IdProviderFlow.AUTOLOGIN ), virtualHost.getIdProviders().get( IdProviderKey.system() ).getFlows() );
        assertEquals( Set.of( IdProviderFlow.LOGIN ), virtualHost.getIdProviders().get( IdProviderKey.from( "myProvider" ) ).getFlows() );
    }

    @Test
    void testIdProviderFlows_additionalFlowsKept()
    {
        map.put( "mapping.myapp1.idProvider.system", "enabled" );
        map.put( "mapping.myapp1.idProvider.system.flows", "autologin,Device" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        // names beyond the XP-managed flows are kept, lower-cased, for the id provider app's additional flows
        assertEquals( Set.of( IdProviderFlow.AUTOLOGIN, "device" ), virtualHost.getIdProviders().get( IdProviderKey.system() ).getFlows() );
    }

    @Test
    void testIdProviderFlows_emptyListMeansNoRestriction()
    {
        map.put( "mapping.myapp1.idProvider.system", "enabled" );
        map.put( "mapping.myapp1.idProvider.system.flows", "" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( Set.of( IdProviderKey.system() ), virtualHost.getIdProviders().keySet() );
        assertEquals( Set.of(), virtualHost.getIdProviders().get( IdProviderKey.system() ).getFlows() );
    }

    @Test
    void testIdProvider_notEnabledIsLeftOut()
    {
        // settings alone do not enable an id provider
        map.put( "mapping.myapp1.idProvider.system.flows", "autologin" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( Set.of(), virtualHost.getIdProviders().keySet() );
    }

    @Test
    void testIdProvider_authorizationServer()
    {
        map.put( "mapping.mgmt.endpoint", "management" );
        map.put( "mapping.mgmt.idProvider.system", "default" );
        map.put( "mapping.mgmt.idProvider.system.authorizationServer", " https://admin.example.com/_/idprovider/system " );
        map.put( "mapping.mgmt.idProvider.other", "enabled" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( "https://admin.example.com/_/idprovider/system",
                      virtualHost.getIdProviders().get( IdProviderKey.system() ).getAuthorizationServer() );
        assertNull( virtualHost.getIdProviders().get( IdProviderKey.from( "other" ) ).getAuthorizationServer() );
    }

    @Test
    void testIdProvider_issuesFor()
    {
        map.put( "mapping.api.host", "api.example.com" );
        map.put( "mapping.api.audience", "api, https://api.example.com" );
        map.put( "mapping.site.host", "example.com" );
        map.put( "mapping.site.idProvider.system", "default" );
        map.put( "mapping.site.idProvider.system.issuesFor", " https://api.example.com , api " );
        map.put( "mapping.site.idProvider.other", "enabled" );

        final VirtualHost site = new VirtualHostConfigMap( map ).buildMappings()
            .stream()
            .filter( mapping -> "site".equals( mapping.getName() ) )
            .findFirst()
            .orElseThrow();

        assertEquals( Set.of( "api", "https://api.example.com" ), site.getIdProviders().get( IdProviderKey.system() ).getIssuesFor() );
        assertEquals( Set.of(), site.getIdProviders().get( IdProviderKey.from( "other" ) ).getIssuesFor() );
    }

    @Test
    void testIdProvider_issuesFor_unknownAudience()
    {
        map.put( "mapping.api.host", "api.example.com" );
        map.put( "mapping.api.audience", "api" );
        map.put( "mapping.site.host", "example.com" );
        map.put( "mapping.site.idProvider.system", "default" );
        map.put( "mapping.site.idProvider.system.issuesFor", "api, apii" );

        assertThatThrownBy( () -> new VirtualHostConfigMap( map ).buildMappings() ).isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "[apii]" )
            .hasMessageContaining( "[site]" );
    }

    @Test
    void testIdProvider_issuesFor_urlOfUnmappedManagementEndpoint()
    {
        map.put( "mapping.site.host", "example.com" );
        map.put( "mapping.site.idProvider.system", "default" );
        map.put( "mapping.site.idProvider.system.issuesFor", "http://localhost:4848" );
        map.put( "mapping.site.idProvider.other", "enabled" );

        assertEquals( Set.of( "http://localhost:4848" ),
                      new VirtualHostConfigMap( map ).buildMappings().get( 0 ).getIdProviders().get( IdProviderKey.system() ).getIssuesFor() );

        map.put( "mapping.site.idProvider.other.issuesFor", "http://localhost:4848" );
        assertThatThrownBy( () -> new VirtualHostConfigMap( map ).buildMappings() ).as( "only the system id provider" )
            .isInstanceOf( IllegalArgumentException.class );
        map.remove( "mapping.site.idProvider.other.issuesFor" );

        map.put( "mapping.mgmt.endpoint", "management" );
        assertThatThrownBy( () -> new VirtualHostConfigMap( map ).buildMappings() ).as( "the management endpoint has a mapping" )
            .isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "[http://localhost:4848]" );
    }

    @Test
    void testIdProvider_authorizationServer_keptAsWritten()
    {
        // an issuer is compared as a string, and some end with a slash
        map.put( "mapping.api.idProvider.auth0", "default" );
        map.put( "mapping.api.idProvider.auth0.authorizationServer", "https://tenant.auth0.com/" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( "https://tenant.auth0.com/", virtualHost.getIdProviders().get( IdProviderKey.from( "auth0" ) ).getAuthorizationServer() );
    }

    @Test
    void testIdProvider_authorizationServer_invalid()
    {
        for ( final String invalid : List.of( "admin.example.com", "/_/idprovider/system", "ftp://admin.example.com/idp",
                                              "https://admin.example.com/idp?x=1", "https://admin.example.com/idp#x", "https://", "" ) )
        {
            map.clear();
            map.put( "mapping.mgmt.idProvider.system", "default" );
            map.put( "mapping.mgmt.idProvider.system.authorizationServer", invalid );
            assertThrows( IllegalArgumentException.class, () -> new VirtualHostConfigMap( map ).buildMappings(), invalid );
        }
    }

    @Test
    void testIdProvider_invalidValues()
    {
        map.put( "mapping.myapp1.idProvider.system", "yes" );
        assertThrows( IllegalArgumentException.class, () -> new VirtualHostConfigMap( map ).buildMappings() );

        map.clear();
        map.put( "mapping.myapp1.idProvider.system.color", "red" );
        assertThrows( IllegalArgumentException.class, () -> new VirtualHostConfigMap( map ).buildMappings() );

        // a dotted id provider name reads as a name and a setting, and is reported as such
        map.clear();
        map.put( "mapping.myapp1.idProvider.my.provider", "default" );
        assertThrows( IllegalArgumentException.class, () -> new VirtualHostConfigMap( map ).buildMappings() );
    }

    @Test
    void testIdProvider_settingsOnlyNameIsValidated()
    {
        map.put( "mapping.myapp1.idProvider.roles.flows", "autologin" );
        assertThrows( IllegalArgumentException.class, () -> new VirtualHostConfigMap( map ).buildMappings() );

        map.clear();
        map.put( "mapping.myapp1.idProvider..flows", "autologin" );
        assertThrows( IllegalArgumentException.class, () -> new VirtualHostConfigMap( map ).buildMappings() );
    }

    @Test
    void testIdProvider_multipleDefaults()
    {
        map.put( "mapping.myapp1.idProvider.system", "default" );
        map.put( "mapping.myapp1.idProvider.other", "default" );

        assertThrows( IllegalArgumentException.class, () -> new VirtualHostConfigMap( map ).buildMappings() );
    }

    @Test
    void testForwarded()
    {
        map.put( "mapping.scrape.host", "localhost" );
        map.put( "mapping.scrape.forwarded", "false" );
        map.put( "mapping.stats.host", "stats.example.com" );
        map.put( "mapping.stats.forwarded", "true" );
        map.put( "mapping.any.host", "any.example.com" );

        final Map<String, Optional<Boolean>> forwarded = new VirtualHostConfigMap( map ).buildMappings()
            .stream()
            .collect( Collectors.toMap( VirtualHost::getName, VirtualHost::getForwarded ) );

        assertEquals( Map.of( "scrape", Optional.of( false ), "stats", Optional.of( true ), "any", Optional.empty() ), forwarded );
    }

    @Test
    void testForwarded_invalidFails()
    {
        map.put( "mapping.scrape.host", "localhost" );
        map.put( "mapping.scrape.forwarded", "no" );

        assertThatThrownBy( () -> new VirtualHostConfigMap( map ).buildMappings() ).isInstanceOf( IllegalArgumentException.class );
    }

    @Test
    void testAllow_default()
    {
        map.put( "mapping.myapp1.host", "example.com" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( PrincipalKeys.empty(), virtualHost.getAllowedPrincipals() );
    }

    @Test
    void testAllow_explicit()
    {
        map.put( "mapping.myapp1.host", "example.com" );
        map.put( "mapping.myapp1.allow", "role:system.admin, user:system:deployer" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( PrincipalKeys.from( "role:system.admin", "user:system:deployer" ), virtualHost.getAllowedPrincipals() );
    }

    @Test
    void testAllow_blankMeansNoRestriction()
    {
        map.put( "mapping.myapp1.host", "example.com" );
        map.put( "mapping.myapp1.allow", " " );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( PrincipalKeys.empty(), virtualHost.getAllowedPrincipals() );
    }

    @Test
    void testAllow_invalidFails()
    {
        map.put( "mapping.myapp1.host", "example.com" );
        map.put( "mapping.myapp1.allow", "bogus" );

        final VirtualHostConfigMap virtualHostConfigMap = new VirtualHostConfigMap( map );

        assertThrows( IllegalArgumentException.class, virtualHostConfigMap::buildMappings );
    }

    @Test
    void testAudience()
    {
        map.put( "mapping.myapp1.host", "example.com" );
        map.put( "mapping.myapp1.audience", " api, management ,, " );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( Set.of( "api", "management" ), virtualHost.getAudience() );
    }

    @Test
    void testAudience_absentMeansNone()
    {
        map.put( "mapping.myapp1.host", "example.com" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( Set.of(), virtualHost.getAudience() );
    }

    @Test
    void testEndpoint_default()
    {
        map.put( "mapping.myapp1.host", "example.com" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( "xp", virtualHost.getConnector() );
    }

    @Test
    void testEndpoint_explicit()
    {
        map.put( "mapping.myapp1.host", "example.com" );
        map.put( "mapping.myapp1.endpoint", "management" );

        map.put( "mapping.myapp2.host", "example.com" );
        map.put( "mapping.myapp2.endpoint", "statistics" );

        map.put( "mapping.myapp3.host", "example.com" );
        map.put( "mapping.myapp3.endpoint", "web" );

        final Map<String, String> connectorByName = new VirtualHostConfigMap( map ).buildMappings()
            .stream()
            .collect( Collectors.toMap( VirtualHost::getName, VirtualHost::getConnector ) );

        assertEquals( "api", connectorByName.get( "myapp1" ) );
        assertEquals( "status", connectorByName.get( "myapp2" ) );
        assertEquals( "xp", connectorByName.get( "myapp3" ) );
    }

    @Test
    void testEndpoint_unknownFails()
    {
        map.put( "mapping.myapp1.host", "example.com" );
        map.put( "mapping.myapp1.endpoint", "bogus" );

        final VirtualHostConfigMap virtualHostConfigMap = new VirtualHostConfigMap( map );

        assertThrows( IllegalArgumentException.class, virtualHostConfigMap::buildMappings );
    }

    @Test
    void test()
    {
        map.put( "mapping.myapp1.host", "example.com" );
        map.put( "mapping.myapp1.source", "/" );
        map.put( "mapping.myapp1.target", "/" );
        map.put( "mapping.myapp1.order", "1" );

        map.put( "mapping.myapp2.host", "example.com" );
        map.put( "mapping.myapp2.source", "/source" );
        map.put( "mapping.myapp2.target", "/target" );
        map.put( "mapping.myapp2.order", "1" );

        map.put( "mapping.myapp3.host", "example.com" );
        map.put( "mapping.myapp3.source", "/source" );
        map.put( "mapping.myapp3.target", "/target/path" );
        map.put( "mapping.myapp3.order", "5" );

        VirtualHostConfigMap virtualHostConfig = new VirtualHostConfigMap( map );

        final List<VirtualHost> virtualHosts = virtualHostConfig.buildMappings();

        assertEquals( "/source", virtualHosts.get( 0 ).getSource() );
        assertEquals( "/", virtualHosts.get( 1 ).getSource() );
    }

    @Test
    void testContextConfig()
    {
        map.put( "mapping.name.context.propertyName", "propertyValue" );

        VirtualHostConfigMap virtualHostConfig = new VirtualHostConfigMap( map );

        final List<VirtualHost> virtualHosts = virtualHostConfig.buildMappings();

        final Map<String, String> context = virtualHosts.get( 0 ).getContext();
        assertEquals( "propertyValue", context.get( "propertyName" ) );
    }

    @Test
    void testApiContextKeys()
    {
        map.put( "mapping.mgmt.host", "mgmt.example.com" );
        map.put( "mapping.mgmt.source", "/" );
        map.put( "mapping.mgmt.target", "/" );
        map.put( "mapping.mgmt.endpoint", "management" );
        map.put( "mapping.mgmt.context.api.rest.enabled", "false" );
        map.put( "mapping.mgmt.context.api.server:snapshot.verbs", "list, create" );
        map.put( "mapping.mgmt.context.api.com.enonic.app.ops:cluster.nodes", "a, b" );
        map.put( "mapping.mgmt.context.other.key", "kept" );

        final Map<String, String> context = new VirtualHostConfigMap( map ).buildMappings().get( 0 ).getContext();

        assertEquals( "false", context.get( "api.rest.enabled" ) );
        assertEquals( "list, create", context.get( "api.server:snapshot.verbs" ) );
        assertEquals( "a, b", context.get( "api.com.enonic.app.ops:cluster.nodes" ) );
        assertEquals( "kept", context.get( "other.key" ) );
    }

    @Test
    void testApiContextKeyWithoutApi()
    {
        // the colon was not escaped in the .cfg file, so the properties parser cut the key at it
        map.put( "mapping.mgmt.host", "mgmt.example.com" );
        map.put( "mapping.mgmt.context.api.server", "snapshot.verbs = list" );

        final IllegalArgumentException e = assertThrows( IllegalArgumentException.class, () -> new VirtualHostConfigMap( map ).buildMappings() );
        assertTrue( e.getMessage().contains( "mapping.mgmt.context.api.server" ) );
        assertTrue( e.getMessage().contains( "escaped" ) );
    }

    @Test
    void testApiContextKeyWithoutSetting()
    {
        map.put( "mapping.mgmt.host", "mgmt.example.com" );
        map.put( "mapping.mgmt.context.api.server:snapshot", "list" );

        assertThrows( IllegalArgumentException.class, () -> new VirtualHostConfigMap( map ).buildMappings() );
    }

    @Test
    void testApiContextKeyWithInvalidApplication()
    {
        map.put( "mapping.mgmt.host", "mgmt.example.com" );
        map.put( "mapping.mgmt.context.api.not an app:snapshot.verbs", "list" );

        assertThrows( IllegalArgumentException.class, () -> new VirtualHostConfigMap( map ).buildMappings() );
    }

    @Test
    void testApiFilter()
    {
        map.put( "mapping.site.host", "www.example.com" );
        map.put( "mapping.site.context.api.filter", "!com.example.app:internal, media:image, com.example.* ,admin:event" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );
        final VirtualHostApiFilter filter = virtualHost.getApiFilter().orElseThrow();

        assertTrue( filter.accept( DescriptorKey.from( "media:image" ) ) );
        assertTrue( filter.accept( DescriptorKey.from( "admin:event" ) ) );
        assertTrue( filter.accept( DescriptorKey.from( "com.example.app:public" ) ) );
        assertFalse( filter.accept( DescriptorKey.from( "com.example.app:internal" ) ) );
        assertFalse( filter.accept( DescriptorKey.from( "media:attachment" ) ) );
        assertEquals( "!com.example.app:internal, media:image, com.example.* ,admin:event", virtualHost.getContext().get( "api.filter" ) );
    }

    @Test
    void testNoApiFilter()
    {
        map.put( "mapping.site.host", "www.example.com" );

        assertTrue( new VirtualHostConfigMap( map ).buildMappings().get( 0 ).getApiFilter().isEmpty() );
    }

    @Test
    void testApiFilterWithInvalidPattern()
    {
        map.put( "mapping.site.host", "www.example.com" );
        map.put( "mapping.site.context.api.filter", "media:image, !notAnApi" );

        assertThatThrownBy( () -> new VirtualHostConfigMap( map ).buildMappings() ).isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "mapping.site.context.api.filter" );
    }

    @Test
    void testApiFilterEmpty()
    {
        map.put( "mapping.site.host", "www.example.com" );
        map.put( "mapping.site.context.api.filter", " , " );

        assertThatThrownBy( () -> new VirtualHostConfigMap( map ).buildMappings() ).isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "mapping.site.context.api.filter" );
    }

    @Test
    void testDeniedStatus()
    {
        map.put( "mapping.myapp1.host", "example.com" );
        map.put( "mapping.myapp1.deniedStatus.anonymous", "404" );
        map.put( "mapping.myapp1.deniedStatus.authenticated", "402" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( HttpStatus.NOT_FOUND, virtualHost.getAnonymousDeniedStatus() );
        assertEquals( HttpStatus.PAYMENT_REQUIRED, virtualHost.getAuthenticatedDeniedStatus() );
    }

    @Test
    void testDeniedStatus_defaults()
    {
        map.put( "mapping.myapp1.host", "example.com" );

        final VirtualHost virtualHost = new VirtualHostConfigMap( map ).buildMappings().get( 0 );

        assertEquals( HttpStatus.UNAUTHORIZED, virtualHost.getAnonymousDeniedStatus() );
        assertEquals( HttpStatus.FORBIDDEN, virtualHost.getAuthenticatedDeniedStatus() );
    }

    @Test
    void testDeniedStatus_invalid()
    {
        map.put( "mapping.myapp1.host", "example.com" );
        map.put( "mapping.myapp1.deniedStatus.anonymous", "500" );

        assertThatThrownBy( () -> new VirtualHostConfigMap( map ).buildMappings() ).isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "mapping.myapp1.deniedStatus.anonymous" );
    }

    @Test
    void testDeniedStatus_empty()
    {
        map.put( "mapping.myapp1.host", "example.com" );
        map.put( "mapping.myapp1.deniedStatus.anonymous", " " );

        assertThatThrownBy( () -> new VirtualHostConfigMap( map ).buildMappings() ).isInstanceOf( IllegalArgumentException.class )
            .hasMessageContaining( "mapping.myapp1.deniedStatus.anonymous" );
    }
}
