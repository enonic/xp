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
     * The request body.
     *
     * @return the body, or empty when the request has no body to offer
     */
    Optional<Object> body();

    /**
     * The multipart form of the request. The text fields of the form join {@link #params()}.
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
