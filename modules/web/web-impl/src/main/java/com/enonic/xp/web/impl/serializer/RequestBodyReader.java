package com.enonic.xp.web.impl.serializer;

import java.io.IOException;
import java.io.Reader;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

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

        final StringBuilder body = new StringBuilder();
        final char[] buffer = new char[BUFFER_SIZE];
        final Reader reader = req.getReader();
        long total = 0;
        int read;
        while ( ( read = reader.read( buffer ) ) != -1 )
        {
            total += utf8Length( buffer, read );
            if ( total > maxBytes )
            {
                throw tooLarge( maxBytes );
            }
            body.append( buffer, 0, read );
        }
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

    static void requireDeclaredSize( final HttpServletRequest req, final long maxBytes )
    {
        if ( req.getContentLengthLong() > maxBytes )
        {
            throw tooLarge( maxBytes );
        }
    }

    static void requireSize( final String body, final long maxBytes )
    {
        long bytes = 0;
        for ( int i = 0; i < body.length(); i++ )
        {
            bytes += utf8Length( body.charAt( i ) );
            if ( bytes > maxBytes )
            {
                throw tooLarge( maxBytes );
            }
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

    private static long utf8Length( final char[] chars, final int length )
    {
        long bytes = 0;
        for ( int i = 0; i < length; i++ )
        {
            bytes += utf8Length( chars[i] );
        }
        return bytes;
    }

    private static int utf8Length( final char c )
    {
        if ( c < 0x80 )
        {
            return 1;
        }
        return c < 0x800 || Character.isSurrogate( c ) ? 2 : 3;
    }

    private static WebException tooLarge( final long maxBytes )
    {
        return new WebException( HttpStatus.PAYLOAD_TOO_LARGE, "Request body exceeds the maximum of " + maxBytes + " bytes" );
    }
}
