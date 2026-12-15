package com.enonic.xp.portal.impl.idprovider;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.security.token.AccessTokenService;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;
import com.enonic.xp.web.vhost.VirtualHostService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TokenReachTest
{
    private static final String SELF = "https://xp.example.com";

    private final VirtualHostService virtualHostService = mock( VirtualHostService.class );

    private final AccessTokenService accessTokenService = mock( AccessTokenService.class );

    private final TokenReach tokenReach = new TokenReach( virtualHostService, accessTokenService );

    @BeforeEach
    void setUp()
    {
        when( accessTokenService.getIssuer() ).thenReturn( SELF );
        when( virtualHostService.getVirtualHosts() ).thenReturn( List.of() );
    }

    private static VirtualHost defaultMapping( final String connector )
    {
        final VirtualHost mapping = mock( VirtualHost.class );
        when( mapping.getConnector() ).thenReturn( connector );
        when( mapping.getTarget() ).thenReturn( "/" );
        when( mapping.getAudience() ).thenReturn( Set.of() );
        when( mapping.getIdProviders() ).thenReturn( Map.of( IdProviderKey.system(), VirtualHostIdProvider.create().allFlows().build() ) );
        return mapping;
    }

    private List<String> connectors( final VirtualHost current, final String... audience )
    {
        return tokenReach.of( IdProviderKey.system(), Set.of( audience ), current, "http", 4848 )
            .mappings()
            .stream()
            .map( VirtualHost::getConnector )
            .toList();
    }

    @Test
    void without_virtual_hosts_a_token_for_this_xp_reaches_the_web_endpoint_from_another_endpoint()
    {
        when( virtualHostService.isEnabled() ).thenReturn( false );
        final VirtualHost management = defaultMapping( DispatchConstants.MANAGEMENT_CONNECTOR );

        final TokenReach.Reach reach = tokenReach.of( IdProviderKey.system(), Set.of( SELF ), management, "http", 4848 );

        assertThat( reach.mappings().stream().map( VirtualHost::getConnector ) ).containsExactly( DispatchConstants.MANAGEMENT_CONNECTOR,
                                                                                                  DispatchConstants.WEB_CONNECTOR );
        assertThat( reach.mappings().getLast().getTarget() ).isEqualTo( "/" );
        assertThat( reach.managementByDefault() ).isTrue();
        assertThat( tokenReach.of( IdProviderKey.system(), Set.of( SELF ), management, "http", 4848 ).mappings().getLast() ).as(
            "the same mapping each time" ).isSameAs( reach.mappings().getLast() );
    }

    @Test
    void the_web_endpoint_is_not_added_where_it_is_not_reached_by_default()
    {
        when( virtualHostService.isEnabled() ).thenReturn( false );
        final VirtualHost management = defaultMapping( DispatchConstants.MANAGEMENT_CONNECTOR );
        final VirtualHost web = defaultMapping( DispatchConstants.WEB_CONNECTOR );

        assertThat( connectors( web, SELF ) ).as( "the current request is on it" ).containsExactly( DispatchConstants.WEB_CONNECTOR );
        assertThat( connectors( management, "https://other.example.com" ) ).as( "another audience" ).isEmpty();
        assertThat( tokenReach.of( IdProviderKey.from( "okta" ), Set.of( SELF ), management, "http", 4848 ).mappings() ).as(
            "another id provider" ).isEmpty();

        when( virtualHostService.isEnabled() ).thenReturn( true );
        assertThat( connectors( management, SELF ) ).as( "virtual hosts enabled" ).containsExactly( DispatchConstants.MANAGEMENT_CONNECTOR );
    }
}
