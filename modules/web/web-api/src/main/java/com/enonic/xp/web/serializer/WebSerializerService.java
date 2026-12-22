package com.enonic.xp.web.serializer;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;

/**
 * Converts between servlet requests and responses and their web counterparts.
 */
public interface WebSerializerService
{
    /**
     * Creates a web request without a body and without a multipart form. Its parameters are the parameters of the
     * query string and the fields of an {@code application/x-www-form-urlencoded} body. Parameters that can not be read
     * are left out. Any other body of the servlet request is left unread.
     *
     * @param httpRequest the servlet request
     * @return the web request
     */
    WebRequest request( HttpServletRequest httpRequest );

    /**
     * Creates a web request that reads the body of the servlet request when it is asked for.
     * The fields of an {@code application/x-www-form-urlencoded} body are read when the parameters are first used,
     * a text or JSON body is read when the body is first requested, and a {@code multipart/form-data} body is parsed
     * when the multipart form is first requested; the text fields of the form join the parameters at that moment.
     * <p>
     * Call {@link WebRequest#discardUnreadBody()} before the servlet request completes.
     *
     * @param httpRequest the servlet request
     * @return the web request
     */
    WebRequest requestWithBody( HttpServletRequest httpRequest );

    /**
     * Writes a web response to a servlet response.
     *
     * @param webRequest the request the response answers
     * @param webResponse the response to write
     * @param httpResponse the servlet response to write to
     * @throws IOException if the response can not be written
     */
    void response( WebRequest webRequest, WebResponse webResponse, HttpServletResponse httpResponse )
        throws IOException;
}
