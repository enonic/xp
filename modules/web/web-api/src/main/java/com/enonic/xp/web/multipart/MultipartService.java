package com.enonic.xp.web.multipart;

import java.io.UncheckedIOException;

import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebRequest;

/**
 * Parses the multipart form of a servlet request.
 *
 * @deprecated Use {@link WebRequest#getMultipartForm()}.
 */
@Deprecated
public interface MultipartService
{
    /**
     * Parses the {@code multipart/form-data} body of the given servlet request.
     *
     * @param req the servlet request
     * @return the parsed form; an empty form if the request has no {@code multipart/form-data} body
     * @throws WebException with status 400 (Bad Request) if the body cannot be parsed as a multipart form
     * @throws UncheckedIOException if an I/O error occurs while the body is read
     */
    MultipartForm parse( HttpServletRequest req );
}
