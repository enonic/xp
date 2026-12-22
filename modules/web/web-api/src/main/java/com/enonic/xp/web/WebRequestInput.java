package com.enonic.xp.web;

import java.util.Optional;

import org.jspecify.annotations.NullMarked;

import com.google.common.collect.Multimap;

import com.enonic.xp.web.multipart.MultipartForm;

/**
 * The source of the parameters, the body and the multipart form of a {@link WebRequest}. An input may produce each of
 * them as late as the first time it is asked for. A web request and its copies share one input.
 */
@NullMarked
public interface WebRequestInput
{
    /**
     * The request parameters. Every call returns the same multimap, and changes made to it are kept.
     *
     * @return the parameters of the request
     */
    Multimap<String, String> params();

    /**
     * The request body. A body that is still unread is read within the default size limit of the input.
     *
     * @return the body, or empty when the request has no body to offer
     */
    Optional<Object> body();

    /**
     * The request body. {@code maxSize} is the size limit for the call that reads the body: a body that is still unread
     * is read within it, and a body that is already read is returned whatever its size.
     *
     * @param maxSize the largest size in bytes of a body that this call reads
     * @return the body, or empty when the request has no body to offer
     * @throws WebException with status 413 if the body is read by this call and is larger than {@code maxSize}
     */
    Optional<Object> body( long maxSize );

    /**
     * Tells if the request has a body to offer. Asking leaves an unread body unread.
     *
     * @return true if {@link #body()} returns a body
     */
    boolean hasBody();

    /**
     * The multipart form of the request. Asking for it leaves {@link #params()} unread. The text fields of a parsed
     * form are among the parameters from their next use.
     *
     * @return the form, empty when the request has no multipart form to offer
     */
    MultipartForm multipartForm();

    /**
     * Ends reading of the request body. Parameters, body and multipart form that are already read stay available.
     * The part of the body that is still unread is never read.
     */
    void discardUnreadBody();
}
