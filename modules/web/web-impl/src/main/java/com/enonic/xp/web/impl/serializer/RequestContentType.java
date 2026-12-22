package com.enonic.xp.web.impl.serializer;

import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.UnsupportedCharsetException;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.google.common.net.HttpHeaders;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Reads the {@code Content-Type} of a servlet request as received, including a value that specifies an unsupported
 * charset.
 */
@NullMarked
final class RequestContentType
{
    private RequestContentType()
    {
    }

    static @Nullable String of( final HttpServletRequest request )
    {
        try
        {
            return request.getContentType();
        }
        catch ( IllegalCharsetNameException | UnsupportedCharsetException e )
        {
            return request.getHeader( HttpHeaders.CONTENT_TYPE );
        }
    }
}
