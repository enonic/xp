package com.enonic.xp.web.impl.serializer;

import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.UnsupportedCharsetException;

import org.junit.jupiter.api.Test;

import jakarta.servlet.http.HttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RequestContentTypeTest
{
    private final HttpServletRequest request = mock( HttpServletRequest.class );

    @Test
    void contentTypeOfTheRequest()
    {
        when( this.request.getContentType() ).thenReturn( "text/plain; charset=UTF-8" );

        assertThat( RequestContentType.of( this.request ) ).isEqualTo( "text/plain; charset=UTF-8" );
    }

    @Test
    void requestWithoutAContentTypeHasNone()
    {
        assertThat( RequestContentType.of( this.request ) ).isNull();
    }

    @Test
    void contentTypeThatNamesAnUnsupportedCharsetIsTheHeaderAsSent()
    {
        when( this.request.getContentType() ).thenThrow( new UnsupportedCharsetException( "nope" ) );
        when( this.request.getHeader( "Content-Type" ) ).thenReturn( "text/plain; charset=nope" );

        assertThat( RequestContentType.of( this.request ) ).isEqualTo( "text/plain; charset=nope" );
    }

    @Test
    void contentTypeThatNamesAnIllegalCharsetIsTheHeaderAsSent()
    {
        when( this.request.getContentType() ).thenThrow( new IllegalCharsetNameException( "!!" ) );
        when( this.request.getHeader( "Content-Type" ) ).thenReturn( "text/plain; charset=!!" );

        assertThat( RequestContentType.of( this.request ) ).isEqualTo( "text/plain; charset=!!" );
    }

    @Test
    void otherFailureOfTheRequestIsKept()
    {
        final IllegalStateException failure = new IllegalStateException( "recycled" );
        when( this.request.getContentType() ).thenThrow( failure );

        assertThatThrownBy( () -> RequestContentType.of( this.request ) ).isSameAs( failure );
    }
}
