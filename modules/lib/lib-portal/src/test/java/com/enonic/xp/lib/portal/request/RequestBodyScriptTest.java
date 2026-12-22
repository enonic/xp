package com.enonic.xp.lib.portal.request;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.enonic.xp.portal.PortalRequest;
import com.enonic.xp.resource.ResourceProblemException;
import com.enonic.xp.testing.ScriptTestSupport;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebRequestInput;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RequestBodyScriptTest
    extends ScriptTestSupport
{
    @Test
    void testExample()
    {
        final WebRequestInput input = requestWithInput();
        when( input.body( 50L * 1024 * 1024 ) ).thenReturn( Optional.of( "{\"key\":\"value\"}" ) );

        runScript( "/lib/xp/examples/portal/getBody.js" );

        verify( input, never() ).body();
    }

    @Test
    void bodyIsReadWithinTheDefaultLimit()
    {
        final WebRequestInput input = requestWithInput();
        when( input.body() ).thenReturn( Optional.of( "text" ) );

        runFunction( "/test/requestBody-test.js", "getBody" );

        verify( input, never() ).body( anyLong() );
    }

    @Test
    void bodyIsReadWithinTheLimitOfTheCall()
    {
        final WebRequestInput input = requestWithInput();
        when( input.body( 2048 ) ).thenReturn( Optional.of( "text" ) );

        runFunction( "/test/requestBody-test.js", "getBodyWithMaxSize" );

        verify( input, never() ).body();
    }

    @Test
    void requestWithoutBodyGivesNull()
    {
        final WebRequestInput input = requestWithInput();
        when( input.body() ).thenReturn( Optional.empty() );
        when( input.body( 2048 ) ).thenReturn( Optional.empty() );

        runFunction( "/test/requestBody-test.js", "getBody_none" );
    }

    @Test
    void bodySetOnTheRequestIsReturned()
    {
        this.portalRequest.setBody( "set" );

        runFunction( "/test/requestBody-test.js", "getBody_set" );
    }

    @Test
    void bodyOverTheLimitFailsTheCall()
    {
        final WebRequestInput input = requestWithInput();
        final WebException tooLarge = new WebException( HttpStatus.PAYLOAD_TOO_LARGE, "Request body exceeds the maximum of 2048 bytes" );
        when( input.body( 2048 ) ).thenThrow( tooLarge );

        assertThatThrownBy( () -> runFunction( "/test/requestBody-test.js", "getBodyWithMaxSize" ) ).isSameAs( tooLarge );
    }

    @Test
    void negativeLimitFailsTheCall()
    {
        final WebRequestInput input = requestWithInput();

        assertThatThrownBy( () -> runFunction( "/test/requestBody-test.js", "getBody_negativeMaxSize" ) ).isInstanceOfSatisfying(
            ResourceProblemException.class, e -> assertThat( e ).hasRootCauseInstanceOf( IllegalArgumentException.class ) );
        verify( input, never() ).body( anyLong() );
    }

    private WebRequestInput requestWithInput()
    {
        final WebRequestInput input = mock( WebRequestInput.class );
        this.portalRequest = new PortalRequest( new WebRequest( input ) );
        return input;
    }
}
