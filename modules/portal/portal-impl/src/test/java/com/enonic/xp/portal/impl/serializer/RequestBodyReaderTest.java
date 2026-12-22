package com.enonic.xp.portal.impl.serializer;

import java.io.ByteArrayInputStream;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;

import com.google.common.net.MediaType;

import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.impl.serializer.RequestBodyReader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestBodyReaderTest
{
    private static final long LIMIT = 1024;

    private HttpServletRequest req;

    @BeforeEach
    void setup()
    {
        this.req = Mockito.mock( HttpServletRequest.class );
        Mockito.when( this.req.getContentLengthLong() ).thenReturn( -1L );
    }

    @Test
    void isText()
    {
        assertTrue( RequestBodyReader.isText( MediaType.parse( "text/plain" ) ) );
        assertTrue( RequestBodyReader.isText( MediaType.parse( "text/xml;charset=UTF-8" ) ) );
        assertTrue( RequestBodyReader.isText( MediaType.parse( "application/json" ) ) );
        assertTrue( RequestBodyReader.isText( MediaType.parse( "application/json;charset=UTF-8" ) ) );

        assertFalse( RequestBodyReader.isText( MediaType.parse( "application/x-www-form-urlencoded" ) ) );
    }

    private void setText( final String type, final String text )
        throws Exception
    {
        Mockito.when( this.req.getContentType() ).thenReturn( type );
        setBytes( text.getBytes( StandardCharsets.ISO_8859_1 ) );
    }

    private void setText( final Charset charset, final String text )
        throws Exception
    {
        Mockito.when( this.req.getContentType() ).thenReturn( "text/plain;charset=" + charset.name() );
        Mockito.when( this.req.getCharacterEncoding() ).thenReturn( charset.name() );
        setBytes( text.getBytes( charset ) );
    }

    private void setBytes( final byte[] bytes )
        throws Exception
    {
        Mockito.when( this.req.getInputStream() )
            .thenReturn( Mockito.mock( ServletInputStream.class, AdditionalAnswers.delegatesTo( new ByteArrayInputStream( bytes ) ) ) );
    }

    private void assertTooLarge( final long limit )
    {
        assertThatThrownBy( () -> RequestBodyReader.readBody( this.req, limit ) ).isInstanceOfSatisfying( WebException.class, e -> assertThat(
            e.getStatus() ).isEqualTo( HttpStatus.PAYLOAD_TOO_LARGE ) );
    }

    @Test
    void readNonText()
        throws Exception
    {
        Mockito.when( this.req.getContentType() ).thenReturn( "application/octet-stream" );

        final Object result = RequestBodyReader.readBody( this.req, LIMIT );
        assertNull( result );
    }

    @Test
    void readMalformedContentType()
        throws Exception
    {
        Mockito.when( this.req.getContentType() ).thenReturn( "text" );

        assertNull( RequestBodyReader.readBody( this.req, LIMIT ) );
        Mockito.verify( this.req, Mockito.never() ).getInputStream();
    }

    @Test
    void readNonText_ignoresLimit()
        throws Exception
    {
        Mockito.when( this.req.getContentType() ).thenReturn( "application/octet-stream" );
        Mockito.when( this.req.getContentLengthLong() ).thenReturn( LIMIT * 100 );

        assertNull( RequestBodyReader.readBody( this.req, LIMIT ) );
        Mockito.verify( this.req, Mockito.never() ).getInputStream();
    }

    @Test
    void readText()
        throws Exception
    {
        setText( "text/plain", "Hello World" );

        final Object result = RequestBodyReader.readBody( this.req, LIMIT );
        assertNotNull( result );
        assertEquals( "Hello World", result );
    }

    @Test
    void readText_decodedWithTheEncodingOfTheRequest()
        throws Exception
    {
        setText( StandardCharsets.UTF_8, "\u00e9\u20ac\uD83D\uDE00" );

        assertEquals( "\u00e9\u20ac\uD83D\uDE00", RequestBodyReader.readBody( this.req, LIMIT ) );
    }

    @Test
    void readText_decodedAsLatin1WhenTheRequestHasNoEncoding()
        throws Exception
    {
        Mockito.when( this.req.getContentType() ).thenReturn( "text/plain" );
        setBytes( new byte[]{'H', (byte) 0xE9} );

        assertEquals( "H\u00e9", RequestBodyReader.readBody( this.req, LIMIT ) );
    }

    @Test
    void readText_unsupportedEncoding_unsupportedMediaTypeWithoutReading()
        throws Exception
    {
        Mockito.when( this.req.getContentType() ).thenReturn( "text/plain;charset=nope" );
        Mockito.when( this.req.getCharacterEncoding() ).thenReturn( "nope" );

        assertThatThrownBy( () -> RequestBodyReader.readBody( this.req, LIMIT ) ).isInstanceOfSatisfying( WebException.class, e -> {
            assertThat( e.getStatus() ).isEqualTo( HttpStatus.UNSUPPORTED_MEDIA_TYPE );
            assertThat( e ).hasMessage( "Request body charset is not supported" );
            assertThat( e.getCause() ).isInstanceOf( UnsupportedCharsetException.class ).hasMessage( "nope" );
        } );
        Mockito.verify( this.req, Mockito.never() ).getInputStream();
    }

    @Test
    void readText_illegalEncodingName_unsupportedMediaTypeWithoutReading()
        throws Exception
    {
        Mockito.when( this.req.getContentType() ).thenReturn( "text/plain;charset=!!" );
        Mockito.when( this.req.getCharacterEncoding() ).thenReturn( "!!" );

        assertThatThrownBy( () -> RequestBodyReader.readBody( this.req, LIMIT ) ).isInstanceOfSatisfying( WebException.class, e -> {
            assertThat( e.getStatus() ).isEqualTo( HttpStatus.UNSUPPORTED_MEDIA_TYPE );
            assertThat( e.getCause() ).isInstanceOf( IllegalCharsetNameException.class );
        } );
        Mockito.verify( this.req, Mockito.never() ).getInputStream();
    }

    @Test
    void readText_contentTypeThatTheRequestCanNotGive_unsupportedMediaTypeWithoutReading()
        throws Exception
    {
        Mockito.when( this.req.getContentType() ).thenThrow( new UnsupportedCharsetException( "nope" ) );
        Mockito.when( this.req.getHeader( "Content-Type" ) ).thenReturn( "application/json; charset=nope" );
        Mockito.when( this.req.getCharacterEncoding() ).thenReturn( "nope" );

        assertThatThrownBy( () -> RequestBodyReader.readBody( this.req, LIMIT ) ).isInstanceOfSatisfying( WebException.class, e -> assertThat(
            e.getStatus() ).isEqualTo( HttpStatus.UNSUPPORTED_MEDIA_TYPE ) );
        Mockito.verify( this.req, Mockito.never() ).getInputStream();
    }

    @Test
    void readText_exactlyAtLimit()
        throws Exception
    {
        setText( "text/plain", "Hello World" );

        assertEquals( "Hello World", RequestBodyReader.readBody( this.req, "Hello World".length() ) );
    }

    @Test
    void readText_declaredLengthOverLimit_rejectedWithoutReading()
        throws Exception
    {
        Mockito.when( this.req.getContentType() ).thenReturn( "application/json" );
        Mockito.when( this.req.getContentLengthLong() ).thenReturn( LIMIT + 1 );

        assertTooLarge( LIMIT );
        Mockito.verify( this.req, Mockito.never() ).getInputStream();
    }

    @Test
    void readText_limitCountsTheBytesOfASingleByteEncoding()
        throws Exception
    {
        final String fiveBytes = "\u00e9\u00e9\u00e9\u00e9\u00e9";

        setText( StandardCharsets.ISO_8859_1, fiveBytes );
        assertEquals( fiveBytes, RequestBodyReader.readBody( this.req, 5 ) );

        setText( StandardCharsets.ISO_8859_1, fiveBytes );
        assertTooLarge( 4 );
    }

    @Test
    void readText_limitCountsTheBytesOfATwoByteEncoding()
        throws Exception
    {
        final String tenBytes = "Hello";

        setText( StandardCharsets.UTF_16BE, tenBytes );
        assertEquals( tenBytes, RequestBodyReader.readBody( this.req, 10 ) );

        setText( StandardCharsets.UTF_16BE, tenBytes );
        assertTooLarge( 9 );
    }

    @Test
    void readText_limitCountsTheBytesOfUtf8()
        throws Exception
    {
        final String nineBytes = "\u00e9\u20ac\uD83D\uDE00";

        setText( StandardCharsets.UTF_8, nineBytes );
        assertEquals( nineBytes, RequestBodyReader.readBody( this.req, 9 ) );

        setText( StandardCharsets.UTF_8, nineBytes );
        assertTooLarge( 8 );
    }

    @Test
    void readText_limitCountsBytesThatCanNotBeDecoded()
        throws Exception
    {
        final byte[] threeBytes = {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF};
        Mockito.when( this.req.getContentType() ).thenReturn( "text/plain;charset=UTF-8" );
        Mockito.when( this.req.getCharacterEncoding() ).thenReturn( "UTF-8" );

        setBytes( threeBytes );
        assertEquals( "\uFFFD\uFFFD\uFFFD", RequestBodyReader.readBody( this.req, 3 ) );

        setBytes( threeBytes );
        assertTooLarge( 2 );
    }

    @Test
    void readText_limitCountsBytesThatDecodeToNoCharacters()
        throws Exception
    {
        final byte[] byteOrderMark = {(byte) 0xFE, (byte) 0xFF};
        Mockito.when( this.req.getContentType() ).thenReturn( "text/plain;charset=UTF-16" );
        Mockito.when( this.req.getCharacterEncoding() ).thenReturn( "UTF-16" );

        setBytes( byteOrderMark );
        assertEquals( "", RequestBodyReader.readBody( this.req, 2 ) );

        setBytes( byteOrderMark );
        assertTooLarge( 1 );
    }

    @Test
    void readText_limitCountsTheBytesOfABodyReadInSeveralRounds()
        throws Exception
    {
        final String body = "0123456789".repeat( 5000 );

        setText( "text/plain", body );
        assertEquals( body, RequestBodyReader.readBody( this.req, 50_000 ) );

        setText( "text/plain", body );
        assertTooLarge( 49_999 );
    }

    @Test
    void readText_streamedOverLimit_rejected()
        throws Exception
    {
        setText( "text/plain", "Hello World" );

        assertTooLarge( "Hello World".length() - 1 );
    }
}
