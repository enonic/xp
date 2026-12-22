package com.enonic.xp.web.serializer;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.enonic.xp.web.WebException;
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
     * when the multipart form is first requested. Parsing the form leaves the parameters unread, and the text fields
     * of a parsed form are among the parameters from the next use of the parameters.
     * <p>
     * A query string or form fields that can not be read fail the use of the parameters with a {@link WebException}
     * of status 400. A multipart form that can not be parsed fails the request for the form with status 400.
     * A text or JSON body fails the request for the body with status 413 when it is larger than its size limit, and
     * with status 415 when the content type of the servlet request names a charset that is not supported.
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
