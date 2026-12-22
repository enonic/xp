package com.enonic.xp.web.serializer;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;

/**
 * Converts servlet requests to {@link WebRequest} instances and writes {@link WebResponse} instances to servlet
 * responses.
 */
public interface WebSerializerService
{
    /**
     * Creates a web request without a body and without a multipart form.
     * <p>
     * The parameters consist of the query string parameters and the fields of an
     * {@code application/x-www-form-urlencoded} body. The form fields are read during this call. A request body of any
     * other content type is never read through the returned request. Parameters that cannot be parsed are omitted.
     *
     * @param httpRequest the servlet request
     * @return the web request
     */
    WebRequest request( HttpServletRequest httpRequest );

    /**
     * Creates a web request that reads the body of the servlet request lazily.
     * <ul>
     * <li>The query string is parsed and the fields of an {@code application/x-www-form-urlencoded} body are read on
     * first access to the multimap returned by {@link WebRequest#getParams()}.</li>
     * <li>A text or JSON body is read on the first invocation of {@link WebRequest#getBody()} or
     * {@link WebRequest#getBody(long)}.</li>
     * <li>A {@code multipart/form-data} body is parsed on the first invocation of
     * {@link WebRequest#getMultipartForm()}. Parsing does not load the parameters. The text fields of the parsed form
     * are included in the parameters from the next access to them.</li>
     * </ul>
     * A failed read throws a {@link WebException} from the accessing method, and from every subsequent access until
     * {@link WebRequest#discardUnreadBody()} is invoked:
     * <ul>
     * <li>status 400 (Bad Request) if the query string or the form fields cannot be parsed;</li>
     * <li>status 400 (Bad Request) if the body cannot be parsed as a multipart form;</li>
     * <li>status 413 (Payload Too Large) if a text or JSON body exceeds its size limit;</li>
     * <li>status 415 (Unsupported Media Type) if the {@code Content-Type} of the servlet request specifies an
     * unsupported charset for a text or JSON body.</li>
     * </ul>
     * The caller must invoke {@link WebRequest#discardUnreadBody()} before the servlet request completes.
     *
     * @param httpRequest the servlet request
     * @return the web request
     */
    WebRequest requestWithBody( HttpServletRequest httpRequest );

    /**
     * Writes a web response to a servlet response.
     *
     * @param webRequest the request being answered
     * @param webResponse the response to write
     * @param httpResponse the servlet response to write to
     * @throws IOException if an I/O error occurs while the response is written
     */
    void response( WebRequest webRequest, WebResponse webResponse, HttpServletResponse httpResponse )
        throws IOException;
}
