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
     * The request body, asked for within the default size limit of the input. {@link #body(long)} tells how the first
     * call for the body decides for the calls that follow.
     *
     * @return the body, or empty when the request has no body to offer
     * @throws WebException with status 413 if the body is larger than the size limit of the first call for it,
     * or with status 415 if the request names a charset for the body that is not supported
     */
    Optional<Object> body();

    /**
     * The request body. The first call for the body decides for every later call, and its size limit applies.
     * A body within that limit is read, and every later call returns it whatever limit the later call gives. A larger
     * body fails the first call and every later call, whatever limit the later call gives, until
     * {@link #discardUnreadBody()} ends reading. A body in a charset that is not supported is left unread and fails
     * every call until {@link #discardUnreadBody()} ends reading.
     *
     * @param maxSize the largest size in bytes of the body, applied when this call is the first for the body
     * @return the body, or empty when the request has no body to offer
     * @throws WebException with status 413 if the body is larger than the size limit of the first call for it,
     * or with status 415 if the request names a charset for the body that is not supported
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
