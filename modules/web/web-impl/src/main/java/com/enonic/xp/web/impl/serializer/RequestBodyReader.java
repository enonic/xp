package com.enonic.xp.web.impl.serializer;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UnsupportedEncodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import com.google.common.io.CountingInputStream;
import com.google.common.net.MediaType;

import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;

public final class RequestBodyReader
{
    private static final List<MediaType> TEXT_CONTENT_TYPES =
        List.of( MediaType.ANY_TEXT_TYPE, MediaType.JSON_UTF_8.withoutParameters() );

    private static final int BUFFER_SIZE = 8192;

    private RequestBodyReader()
    {
    }

    public static String readBody( final HttpServletRequest req, final long maxBytes )
        throws IOException
    {
        if ( !isText( req.getContentType() ) )
        {
            return null;
        }

        requireDeclaredSize( req, maxBytes );

        final Charset charset = charset( req );
        final CountingInputStream bytes = new CountingInputStream( req.getInputStream() );
        final Reader reader = new InputStreamReader( bytes, charset );
        final StringBuilder body = new StringBuilder();
        final char[] buffer = new char[BUFFER_SIZE];
        int read;
        do
        {
            read = reader.read( buffer );
            if ( bytes.getCount() > maxBytes )
            {
                throw tooLarge( maxBytes );
            }
            if ( read > 0 )
            {
                body.append( buffer, 0, read );
            }
        }
        while ( read != -1 );
        return body.toString();
    }

    public static boolean isText( final MediaType type )
    {
        return TEXT_CONTENT_TYPES.stream().anyMatch( type::is );
    }

    static boolean isText( final String contentType )
    {
        final MediaType type = parseOrNull( contentType );
        return type != null && isText( type );
    }

    private static void requireDeclaredSize( final HttpServletRequest req, final long maxBytes )
    {
        if ( req.getContentLengthLong() > maxBytes )
        {
            throw tooLarge( maxBytes );
        }
    }

    private static MediaType parseOrNull( final String contentType )
    {
        if ( contentType == null )
        {
            return null;
        }
        try
        {
            return MediaType.parse( contentType );
        }
        catch ( IllegalArgumentException e )
        {
            return null;
        }
    }

    private static Charset charset( final HttpServletRequest req )
        throws UnsupportedEncodingException
    {
        final String encoding = req.getCharacterEncoding();
        if ( encoding == null )
        {
            return StandardCharsets.ISO_8859_1;
        }
        try
        {
            return Charset.forName( encoding );
        }
        catch ( IllegalArgumentException e )
        {
            final UnsupportedEncodingException unsupported = new UnsupportedEncodingException( encoding );
            unsupported.initCause( e );
            throw unsupported;
        }
    }

    private static WebException tooLarge( final long maxBytes )
    {
        return new WebException( HttpStatus.PAYLOAD_TOO_LARGE, "Request body exceeds the maximum of " + maxBytes + " bytes" );
    }
}
