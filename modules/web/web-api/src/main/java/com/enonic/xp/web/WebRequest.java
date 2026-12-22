package com.enonic.xp.web;

import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.google.common.collect.ListMultimap;
import com.google.common.collect.Multimap;
import com.google.common.collect.MultimapBuilder;

import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.security.IdProvider;
import com.enonic.xp.web.csp.ContentSecurityPolicy;
import com.enonic.xp.web.multipart.MultipartForm;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;
import com.enonic.xp.web.websocket.WebSocketContext;

import static java.util.Objects.requireNonNull;


public class WebRequest
{
    private HttpMethod method;

    private final WebRequestInput input;

    private final Map<String, String> headers;

    private final Map<String, String> cookies;

    private final List<Locale> locales;

    private String scheme;

    private String host;

    private String remoteAddress;

    private int port;

    private String path;

    private String rawPath;

    private String url;

    private String endpointPath;

    private String basePath;

    private String contentType;

    private Object body;

    private boolean bodySet;

    private MultipartForm multipartForm;

    private HttpServletRequest rawRequest;

    private WebSocketContext webSocketContext;

    private IdProvider idProvider;

    private VirtualHost virtualHost;

    private final ContentSecurityPolicy contentSecurityPolicy;

    public WebRequest()
    {
        this( new MemoryInput() );
    }

    /**
     * Creates a request backed by the given input, which supplies its parameters, body and multipart form.
     *
     * @param input the source of the parameters, the body and the multipart form
     * @throws NullPointerException if {@code input} is {@code null}
     */
    public WebRequest( final WebRequestInput input )
    {
        this.input = requireNonNull( input );
        this.headers = new TreeMap<>( String.CASE_INSENSITIVE_ORDER );
        this.cookies = new HashMap<>();
        this.locales = new ArrayList<>();
        this.contentSecurityPolicy = new ContentSecurityPolicy();
        this.setRawPath( "/" );
    }

    public WebRequest( final WebRequest webRequest )
    {
        this.method = webRequest.method;
        this.input = webRequest.input;
        this.headers = webRequest.headers;
        this.cookies = webRequest.cookies;
        this.scheme = webRequest.scheme;
        this.host = webRequest.host;
        this.remoteAddress = webRequest.remoteAddress;
        this.port = webRequest.port;
        this.path = webRequest.path;
        this.url = webRequest.url;
        this.contentType = webRequest.contentType;
        this.body = webRequest.body;
        this.bodySet = webRequest.bodySet;
        this.multipartForm = webRequest.multipartForm;
        this.rawRequest = webRequest.rawRequest;
        this.webSocketContext = webRequest.webSocketContext;
        this.idProvider = webRequest.idProvider;
        this.virtualHost = webRequest.virtualHost;
        this.locales = webRequest.locales;
        this.contentSecurityPolicy = webRequest.contentSecurityPolicy;
        this.setRawPath( webRequest.rawPath );
    }

    /**
     * The request-scoped {@link ContentSecurityPolicy}. One instance per servlet request — request
     * wrappers share it — serialized into the response headers by the platform. The companion
     * report-only rule set is reached via {@link ContentSecurityPolicy#reportOnly()}.
     */
    public ContentSecurityPolicy getContentSecurityPolicy()
    {
        return this.contentSecurityPolicy;
    }

    public HttpMethod getMethod()
    {
        return this.method;
    }

    /**
     * Returns the request parameters: the query string parameters and the fields of a submitted form.
     * <p>
     * The returned multimap is mutable and is shared by this request and all its copies. Its content may be loaded
     * lazily, on first access to the multimap. A failed load makes every access to the multimap throw a
     * {@link WebException} with status 400 (Bad Request) until {@link #discardUnreadBody()} is invoked.
     *
     * @return the request parameters
     */
    public Multimap<String, String> getParams()
    {
        return this.input.params();
    }

    public String getScheme()
    {
        return scheme;
    }

    public String getHost()
    {
        return host;
    }

    public int getPort()
    {
        return port;
    }

    public String getRemoteAddress()
    {
        return remoteAddress;
    }

    public String getPath()
    {
        return path;
    }

    public String getUrl()
    {
        return url;
    }

    public void setMethod( final HttpMethod method )
    {
        this.method = method;
    }

    public void setScheme( final String scheme )
    {
        this.scheme = scheme;
    }

    public void setHost( final String host )
    {
        this.host = host;
    }

    public void setPort( final int port )
    {
        this.port = port;
    }

    public void setRemoteAddress( final String remoteAddress )
    {
        this.remoteAddress = remoteAddress;
    }

    public void setPath( final String path )
    {
        this.path = path;
    }

    public void setRawPath( final String rawPath )
    {
        this.rawPath = requireNonNull( rawPath );
        final int endpointPathIndex = rawPath.indexOf( "/_/" );
        if ( endpointPathIndex > -1 )
        {
            this.endpointPath = rawPath.substring( endpointPathIndex + 2 );
            this.basePath = rawPath.substring( 0, endpointPathIndex );
        }
        else
        {
            this.endpointPath = null;
            this.basePath = rawPath;
        }
    }

    public void setUrl( final String url )
    {
        this.url = url;
    }

    public Map<String, String> getHeaders()
    {
        return this.headers;
    }

    public IdProvider getIdProvider()
    {
        return idProvider;
    }

    public void setIdProvider( final IdProvider idProvider )
    {
        this.idProvider = idProvider;
    }

    /**
     * The virtual host mapping the request matched, or null if none did, as on a connector without
     * mappings or in tests.
     */
    public VirtualHost getVirtualHost()
    {
        return virtualHost;
    }

    public void setVirtualHost( final VirtualHost virtualHost )
    {
        this.virtualHost = virtualHost;
    }

    /**
     * The virtual host's settings for the request's id provider
     * ({@code mapping.<name>.idProvider.<idp>.*}), or null if the request has no id provider with a
     * key, matched no virtual host, or the host does not map that id provider.
     */
    public VirtualHostIdProvider getIdProviderSettings()
    {
        return idProvider == null || idProvider.getKey() == null || virtualHost == null
            ? null
            : virtualHost.getIdProviders().get( idProvider.getKey() );
    }

    public List<Locale> getLocales()
    {
        return locales;
    }

    public Map<String, String> getCookies()
    {
        return this.cookies;
    }

    /**
     * Returns the raw path of the request, URL decoded.
     * Designed for resource lookup.
     * NOT designed for url reconstruction, as it easy to introdue path traversal issues - use {@link #getUrl()} instead.
     *
     * @return path info of the request
     */
    @NonNull
    public String getRawPath()
    {
        return rawPath;
    }

    /**
     * The endpoint path from the {@link #getRawPath()} - everything starting from "/_/" prefix. May be null if "/_/" is not present in rawPath.
     *
     * @return the endpoint path in rawPath, starting from "/_/" prefix.
     */
    @Nullable
    public String getEndpointPath()
    {
        return this.endpointPath;
    }

    /**
     * The base path from the {@link #getRawPath()} - everything before "/_/" prefix. May be empty if "/_/" is at the very start of rawPath.
     *
     * @return base of the path in rawPath, before "/_/" prefix.
     */
    @NonNull
    public String getBasePath()
    {
        return this.basePath;
    }

    public String getContentType()
    {
        return this.contentType;
    }

    public void setContentType( final String contentType )
    {
        this.contentType = contentType;
    }

    /**
     * Returns the request body, applying the default size limit for request bodies.
     * <p>
     * A body set with {@link #setBody(Object)} is returned as is. A body received with the request is read lazily,
     * with the read and caching semantics specified by {@link #getBody(long)}.
     *
     * @return the body, or {@code null} if the request has no body
     * @throws WebException with status 413 (Payload Too Large) if the received body exceeds the size limit in effect,
     * or with status 415 (Unsupported Media Type) if the {@code Content-Type} of the request specifies an unsupported
     * charset
     * @throws UncheckedIOException if an I/O error occurs while the body is read
     */
    public Object getBody()
    {
        return this.bodySet ? this.body : this.input.body().orElse( null );
    }

    /**
     * Returns the request body, applying the given size limit.
     * <p>
     * A body set with {@link #setBody(Object)} is returned as is. A text or JSON body received with the request is
     * read lazily and at most once. The size limit is fixed by the first invocation of {@link #getBody()} or
     * {@code getBody(long)} on this request or on any of its copies: {@code maxSize} for this method, the default
     * size limit for request bodies for {@link #getBody()}. The size of a body is its length in bytes as received,
     * before charset decoding.
     * <ul>
     * <li>A body within the limit is read and cached. Every subsequent invocation returns the cached body,
     * regardless of its own limit.</li>
     * <li>A body exceeding the limit makes that invocation and every subsequent invocation throw a
     * {@link WebException} with status 413 (Payload Too Large), regardless of their own limit.</li>
     * <li>A body in an unsupported charset, as specified by the {@code Content-Type} of the request, is not read.
     * Every invocation throws a {@link WebException} with status 415 (Unsupported Media Type).</li>
     * </ul>
     * A failure persists until {@link #discardUnreadBody()} is invoked.
     *
     * @param maxSize the maximum body size in bytes; effective only if this invocation is the first to read the body
     * @return the body, or an empty {@code Optional} if the request has no body
     * @throws IllegalArgumentException if {@code maxSize} is negative
     * @throws WebException with status 413 (Payload Too Large) if the received body exceeds the size limit in effect,
     * or with status 415 (Unsupported Media Type) if the {@code Content-Type} of the request specifies an unsupported
     * charset
     * @throws UncheckedIOException if an I/O error occurs while the body is read
     */
    public Optional<Object> getBody( final long maxSize )
    {
        if ( maxSize < 0 )
        {
            throw new IllegalArgumentException( "maxSize must not be negative" );
        }
        return this.bodySet ? Optional.ofNullable( this.body ) : this.input.body( maxSize );
    }

    /**
     * Returns whether this request has a body. Does not read the body.
     * <p>
     * If a body was set with {@link #setBody(Object)}, the result is {@code true} if that body is non-null.
     * Otherwise the result is {@code true} if a text or JSON body received with the request is available: already
     * read, or still unread and not discarded with {@link #discardUnreadBody()}.
     *
     * @return {@code true} if this request has a body
     */
    public boolean hasBody()
    {
        return this.bodySet ? this.body != null : this.input.hasBody();
    }

    /**
     * Sets the body of this request, overriding a body received with the request.
     * <p>
     * The body set is returned as is by {@link #getBody()} and {@link #getBody(long)}, without size checks. Copies
     * created from this request afterwards inherit it; copies created earlier are unaffected.
     *
     * @param body the body, or {@code null} for a request without a body
     */
    public void setBody( final Object body )
    {
        this.body = body;
        this.bodySet = true;
    }

    /**
     * Returns the request body converted to a string with {@link Object#toString()}.
     *
     * @return the body as a string, or {@code null} if the request has no body
     * @throws WebException under the conditions specified by {@link #getBody()}
     * @throws UncheckedIOException under the conditions specified by {@link #getBody()}
     */
    public String getBodyAsString()
    {
        final Object value = getBody();
        return value != null ? value.toString() : null;
    }

    /**
     * Returns the multipart form of this request.
     * <p>
     * A form set with {@link #setMultipartForm(MultipartForm)} is returned as is. A {@code multipart/form-data} body
     * received with the request is parsed lazily, on the first invocation on this request or on any of its copies,
     * and the parsed form is cached. Parsing does not load the parameters returned by {@link #getParams()}. The text
     * fields of the parsed form are included in the parameters from the next access to them. A failure persists
     * until {@link #discardUnreadBody()} is invoked.
     *
     * @return the form; an empty form if the request has no multipart form
     * @throws WebException with status 400 (Bad Request) if the received body cannot be parsed as a multipart form
     * @throws UncheckedIOException if an I/O error occurs while the body is read
     */
    public MultipartForm getMultipartForm()
    {
        return this.multipartForm != null ? this.multipartForm : this.input.multipartForm();
    }

    /**
     * Sets the multipart form of this request, overriding a form received with the request.
     * <p>
     * Copies created from this request afterwards inherit it; copies created earlier are unaffected.
     *
     * @param multipartForm the form
     * @throws NullPointerException if {@code multipartForm} is {@code null}
     */
    public void setMultipartForm( final MultipartForm multipartForm )
    {
        this.multipartForm = requireNonNull( multipartForm );
    }

    /**
     * Stops reading the body received with the request. Applies to this request and all its copies.
     * <p>
     * Parameters, body and multipart form that are already read remain available. Form fields, a body and a
     * multipart form that are still unread are discarded and never read, and failures of earlier reads are cleared.
     * This method is idempotent.
     */
    public void discardUnreadBody()
    {
        this.input.discardUnreadBody();
    }

    public HttpServletRequest getRawRequest()
    {
        return rawRequest;
    }

    public void setRawRequest( final HttpServletRequest rawRequest )
    {
        this.rawRequest = rawRequest;
    }

    public boolean isWebSocket()
    {
        return this.webSocketContext != null;
    }

    public WebSocketContext getWebSocketContext()
    {
        return webSocketContext;
    }

    public void setWebSocketContext( final WebSocketContext webSocketContext )
    {
        this.webSocketContext = webSocketContext;
    }

    @NullMarked
    private static final class MemoryInput
        implements WebRequestInput
    {
        private final ListMultimap<String, String> params = MultimapBuilder.linkedHashKeys().arrayListValues().build();

        @Override
        public Multimap<String, String> params()
        {
            return this.params;
        }

        @Override
        public Optional<Object> body()
        {
            return Optional.empty();
        }

        @Override
        public Optional<Object> body( final long maxSize )
        {
            return Optional.empty();
        }

        @Override
        public boolean hasBody()
        {
            return false;
        }

        @Override
        public MultipartForm multipartForm()
        {
            return MultipartForm.empty();
        }

        @Override
        public void discardUnreadBody()
        {
        }
    }
}
