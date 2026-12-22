package com.enonic.xp.portal.impl.controller;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.google.common.collect.ImmutableListMultimap;

import com.enonic.xp.branch.Branch;
import com.enonic.xp.portal.PortalRequest;
import com.enonic.xp.portal.RenderMode;
import com.enonic.xp.repository.RepositoryId;
import com.enonic.xp.web.HttpMethod;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebRequestInput;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ControllerScriptImpl_requestTest
    extends AbstractControllerTest
{
    @Test
    void testSimple()
    {
        this.portalRequest.setMethod( HttpMethod.GET );
        this.portalRequest.setMode( RenderMode.LIVE );
        this.portalRequest.setPort( 80 );

        execute( "myapplication:/controller/request.js" );

        assertEquals( HttpStatus.OK, this.portalResponse.getStatus() );
        assertBodyJson( "simple.json" );
    }

    @Test
    void testAll()
    {
        this.portalRequest.setMethod( HttpMethod.GET );
        this.portalRequest.setScheme( "http" );
        this.portalRequest.setHost( "enonic.com" );
        this.portalRequest.setPort( 80 );
        this.portalRequest.setRawPath( "/my/page" );
        this.portalRequest.setPath( "/my/page" );
        this.portalRequest.setUrl( "http://enonic.com/my/page?debug=true" );
        this.portalRequest.setRepositoryId( RepositoryId.from( "com.enonic.cms.myproject" ) );
        this.portalRequest.setBranch( Branch.from( "master" ) );
        this.portalRequest.setMode( RenderMode.EDIT );
        this.portalRequest.getParams().put( "debug", "true" );
        this.portalRequest.getHeaders().put( "Language", "en" );
        this.portalRequest.getHeaders().put( "Cookies", "mycookie=123; other=abc;" );
        this.portalRequest.getCookies().put( "mycookie", "123" );
        this.portalRequest.getCookies().put( "other", "abc" );

        execute( "myapplication:/controller/request.js" );

        assertEquals( HttpStatus.OK, this.portalResponse.getStatus() );
        assertBodyJson( "all.json" );
    }

    @Test
    void testCookiesParsedFromResponse()
    {
        this.portalRequest.setMethod( HttpMethod.GET );
        this.portalRequest.setScheme( "http" );
        this.portalRequest.setHost( "enonic.com" );
        this.portalRequest.setPort( 80 );
        this.portalRequest.setPath( "/my/page" );
        this.portalRequest.setUrl( "http://enonic.com/my/page?debug=true" );
        this.portalRequest.setBranch( Branch.from( "master" ) );
        this.portalRequest.setMode( RenderMode.EDIT );
        this.portalRequest.getParams().put( "debug", "true" );
        this.portalRequest.getHeaders().put( "Language", "en" );

        execute( "myapplication:/controller/requestWithCookies.js" );

        assertEquals( HttpStatus.OK, this.portalResponse.getStatus() );
        assertNotNull( this.portalResponse.getCookies() );
        assertEquals( 4, this.portalResponse.getCookies().size() );
        assertEquals( "plain1", this.portalResponse.getCookies().get( 0 ).getName() );
        assertEquals( "value2", this.portalResponse.getCookies().get( 1 ).getValue() );
        assertEquals( 2000, this.portalResponse.getCookies().get( 2 ).getMaxAge() );
        assertEquals( "/valid/path", this.portalResponse.getCookies().get( 2 ).getPath() );
        assertEquals( "Strict", this.portalResponse.getCookies().get( 2 ).getAttribute( "SameSite" ) );
        assertTrue( this.portalResponse.getCookies().get( 3 ).getSecure() );
        assertTrue( this.portalResponse.getCookies().get( 3 ).isHttpOnly() );
        assertEquals( "enonic.com", this.portalResponse.getCookies().get( 3 ).getDomain() );
    }

    @Test
    void testHead()
    {
        this.portalRequest.setMethod( HttpMethod.HEAD );
        execute( "myapplication:/controller/request.js" );
        assertEquals( HttpStatus.OK, this.portalResponse.getStatus() );
    }

    @Test
    void testAllMethod()
    {
        this.portalRequest.setMethod( HttpMethod.GET );
        execute( "myapplication:/controller/allHandler.js" );
        assertEquals( HttpStatus.OK, this.portalResponse.getStatus() );
    }

    @Test
    void paramsAreLeftUnreadWhenTheScriptDoesNotReadThem()
    {
        final WebRequestInput input = requestWithInput( HttpMethod.GET, "multipart/form-data; boundary=x" );

        execute( "myapplication:/controller/requestParams.js" );

        assertEquals( "GET", this.portalResponse.getBody() );
        verify( input, never() ).params();
    }

    @Test
    void paramsAreReadWhenTheScriptReadsThem()
    {
        final WebRequestInput input = requestWithInput( HttpMethod.POST, null );

        execute( "myapplication:/controller/requestParams.js" );

        assertEquals( "{\"debug\":\"true\",\"list\":[\"1\",\"2\"]}", this.portalResponse.getBody() );
        verify( input ).params();
    }

    @Test
    void formParamsAreLeftUnreadWhenTheScriptDoesNotReadThem()
    {
        final WebRequestInput input = requestWithInput( HttpMethod.GET, "Application/X-WWW-Form-Urlencoded; charset=UTF-8" );

        execute( "myapplication:/controller/requestParams.js" );

        assertEquals( "GET", this.portalResponse.getBody() );
        verify( input, never() ).params();
    }

    @Test
    void bodyIsLeftUnreadWhenTheScriptDoesNotReadIt()
    {
        final WebRequestInput input = requestWithInput( HttpMethod.GET, "application/json" );
        when( input.hasBody() ).thenReturn( true );

        execute( "myapplication:/controller/requestBody.js" );

        assertEquals( "contentType,body", this.portalResponse.getBody() );
        verify( input, never() ).body();
        verify( input, never() ).body( anyLong() );
    }

    @Test
    void bodyIsReadOnceWhenTheScriptReadsIt()
    {
        final WebRequestInput input = requestWithInput( HttpMethod.POST, "text/plain" );
        when( input.hasBody() ).thenReturn( true );
        when( input.body() ).thenReturn( Optional.of( "text" ) );

        execute( "myapplication:/controller/requestBody.js" );

        assertEquals( "texttext", this.portalResponse.getBody() );
        verify( input ).body();
    }

    @Test
    void requestWithoutBodyHasNoBodyKey()
    {
        final WebRequestInput input = requestWithInput( HttpMethod.GET, "application/octet-stream" );

        execute( "myapplication:/controller/requestBody.js" );

        assertEquals( "contentType", this.portalResponse.getBody() );
        verify( input, never() ).body();
    }

    @Test
    void bodyThatIsGoneWhenTheScriptReadsItIsUndefined()
    {
        final WebRequestInput input = requestWithInput( HttpMethod.DELETE, "text/plain" );
        when( input.hasBody() ).thenReturn( true );

        execute( "myapplication:/controller/requestBody.js" );

        assertEquals( "undefined,true", this.portalResponse.getBody() );
    }

    @Test
    void bodyThatCanNotBeReadFailsTheScriptThatReadsIt()
    {
        final WebRequestInput input = requestWithInput( HttpMethod.POST, "text/plain" );
        final WebException tooLarge = new WebException( HttpStatus.PAYLOAD_TOO_LARGE, "Request body exceeds the maximum of 4 bytes" );
        when( input.hasBody() ).thenReturn( true );
        when( input.body() ).thenThrow( tooLarge );

        assertThatThrownBy( () -> execute( "myapplication:/controller/requestBody.js" ) ).isSameAs( tooLarge );
    }

    @Test
    void scriptCanCatchABodyThatCanNotBeRead()
    {
        final WebRequestInput input = requestWithInput( HttpMethod.PUT, "text/plain" );
        when( input.hasBody() ).thenReturn( true );
        when( input.body() ).thenThrow( new WebException( HttpStatus.PAYLOAD_TOO_LARGE, "Request body exceeds the maximum of 4 bytes" ) );

        execute( "myapplication:/controller/requestBody.js" );

        assertEquals( HttpStatus.UNPROCESSABLE_ENTITY, this.portalResponse.getStatus() );
        assertEquals( "rejected", this.portalResponse.getBody() );
    }

    private WebRequestInput requestWithInput( final HttpMethod method, final String contentType )
    {
        final WebRequestInput input = mock( WebRequestInput.class );
        when( input.params() ).thenReturn( ImmutableListMultimap.of( "debug", "true", "list", "1", "list", "2" ) );
        when( input.body() ).thenReturn( Optional.empty() );

        this.portalRequest = new PortalRequest( new WebRequest( input ) );
        this.portalRequest.setMode( RenderMode.LIVE );
        this.portalRequest.setMethod( method );
        this.portalRequest.setContentType( contentType );
        return input;
    }
}

