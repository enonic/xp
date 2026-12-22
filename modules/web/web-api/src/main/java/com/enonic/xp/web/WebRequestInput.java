package com.enonic.xp.web;

import java.io.UncheckedIOException;
import java.util.Optional;

import org.jspecify.annotations.NullMarked;

import com.google.common.collect.Multimap;

import com.enonic.xp.web.multipart.MultipartForm;

/**
 * Supplies the parameters, the body and the multipart form of a {@link WebRequest}.
 * <p>
 * An implementation may read each of them lazily, on first access. A web request and all its copies share one
 * input, so data read through one of them is available to all.
 */
@NullMarked
public interface WebRequestInput
{
    /**
     * Returns the request parameters.
     * <p>
     * Every invocation returns the same mutable multimap. Its content may be loaded lazily, on first access to the
     * multimap. A failed load makes every access to the multimap throw a {@link WebException} with status 400
     * (Bad Request) until {@link #discardUnreadBody()} is invoked.
     *
     * @return the request parameters
     */
    Multimap<String, String> params();

    /**
     * Returns the request body, applying the default size limit of this input.
     * <p>
     * The read and caching semantics are specified by {@link #body(long)}.
     *
     * @return the body, or an empty {@code Optional} if the request has no body
     * @throws WebException with status 413 (Payload Too Large) if the body exceeds the size limit in effect,
     * or with status 415 (Unsupported Media Type) if the charset of the body is not supported
     * @throws UncheckedIOException if an I/O error occurs while the body is read
     */
    Optional<Object> body();

    /**
     * Returns the request body, applying the given size limit.
     * <p>
     * The body is read lazily and at most once. The size limit is fixed by the first invocation of {@link #body()}
     * or {@code body(long)}.
     * <ul>
     * <li>A body within the limit is read and cached. Every subsequent invocation returns the cached body,
     * regardless of its own limit.</li>
     * <li>A body exceeding the limit makes that invocation and every subsequent invocation throw a
     * {@link WebException} with status 413 (Payload Too Large), regardless of their own limit.</li>
     * <li>A body in an unsupported charset is not read. Every invocation throws a {@link WebException} with
     * status 415 (Unsupported Media Type).</li>
     * </ul>
     * A failure persists until {@link #discardUnreadBody()} is invoked.
     *
     * @param maxSize the maximum body size in bytes; effective only if this invocation is the first to read the body
     * @return the body, or an empty {@code Optional} if the request has no body
     * @throws WebException with status 413 (Payload Too Large) if the body exceeds the size limit in effect,
     * or with status 415 (Unsupported Media Type) if the charset of the body is not supported
     * @throws UncheckedIOException if an I/O error occurs while the body is read
     */
    Optional<Object> body( long maxSize );

    /**
     * Returns whether the request has a body. Does not read the body.
     *
     * @return {@code true} if the request has a body that is already read or still unread; {@code false} if it has no
     * body or its unread body has been discarded
     */
    boolean hasBody();

    /**
     * Returns the multipart form of the request.
     * <p>
     * An implementation may parse the form lazily, on first invocation, and cache it. Parsing does not load
     * {@link #params()}. The text fields of a parsed form are included in the parameters from the next access to
     * them. A failure persists until {@link #discardUnreadBody()} is invoked.
     *
     * @return the form; an empty form if the request has no multipart form
     * @throws WebException with status 400 (Bad Request) if the body cannot be parsed as a multipart form
     * @throws UncheckedIOException if an I/O error occurs while the body is read
     */
    MultipartForm multipartForm();

    /**
     * Stops reading the request body.
     * <p>
     * Parameters, body and multipart form that are already read remain available. Unread parts of the body are
     * discarded and never read, and failures of earlier reads are cleared. This method is idempotent.
     */
    void discardUnreadBody();
}
