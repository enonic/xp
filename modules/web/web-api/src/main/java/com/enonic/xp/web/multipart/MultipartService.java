package com.enonic.xp.web.multipart;

import jakarta.servlet.http.HttpServletRequest;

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
     * Parses the {@code multipart/form-data} body of the request.
     *
     * @param req the servlet request
     * @return the form, empty if the request has no {@code multipart/form-data} body
     */
    MultipartForm parse( HttpServletRequest req );
}
