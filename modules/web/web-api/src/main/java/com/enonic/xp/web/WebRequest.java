package com.enonic.xp.web;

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
     * Creates a request that takes its parameters, its body and its multipart form from the given input.
     *
     * @param input the source of the parameters, the body and the multipart form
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
     * The request parameters: the parameters of the query string and the fields of a submitted form.
     * They may be produced as late as the first use of the returned multimap. A request and its copies share
     * one multimap.
     *
     * @return the parameters of the request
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
     * The request body. A body the request was received with is read when it is first asked for. This method asks for
     * it within the default size limit for request bodies, and {@link #getBody(long)} tells how the first call for
     * the body decides for the calls that follow. A value given to {@link #setBody(Object)} takes its place.
     *
     * @return the body, or null if the request has none
     * @throws WebException with status 413 if the received body is larger than the size limit of the first call for it,
     * or with status 415 if the content type of the request names a charset that is not supported
     */
    public Object getBody()
    {
        return this.bodySet ? this.body : this.input.body().orElse( null );
    }

    /**
     * The request body. A body the request was received with is read when it is first asked for, and the first call
     * for it, on this request or on a copy of it, decides for every later call. The size limit of that first call
     * applies: {@code maxSize} of this method, the default size limit for request bodies of {@link #getBody()}.
     * The size of a body is the number of bytes received, counted before they are decoded to text.
     * A body within the limit of the first call is read, and every later call returns it as it is, whatever limit
     * the later call gives. A body larger than the limit of the first call fails that call and every later call,
     * whatever limit the later call gives, until {@link #discardUnreadBody()} ends reading.
     * A received body whose charset, named by the content type of the request, is not supported is left unread and
     * fails every call until {@link #discardUnreadBody()} ends reading.
     * A value given to {@link #setBody(Object)} takes the place of the received body and is returned as it is.
     *
     * @param maxSize the largest size in bytes of the received body, applied when this call is the first for the body
     * @return the body, or empty if the request has none
     * @throws WebException with status 413 if the received body is larger than the size limit of the first call for it,
     * or with status 415 if the content type of the request names a charset that is not supported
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
     * Tells if this request has a body: a value given to {@link #setBody(Object)}, or a text or JSON body the
     * request was received with. Asking reads nothing of the received body.
     *
     * @return true if the request has a body
     */
    public boolean hasBody()
    {
        return this.bodySet ? this.body != null : this.input.hasBody();
    }

    /**
     * Sets the body of this request. Copies made earlier keep their own body.
     *
     * @param body the body, or null for a request without one
     */
    public void setBody( final Object body )
    {
        this.body = body;
        this.bodySet = true;
    }

    /**
     * The request body as text.
     *
     * @return the string form of {@link #getBody()}, or null if the request has no body
     */
    public String getBodyAsString()
    {
        final Object value = getBody();
        return value != null ? value.toString() : null;
    }

    /**
     * The multipart form of the request. A {@code multipart/form-data} body the request was received with
     * is parsed when the form is first asked for. Parsing it leaves {@link #getParams()} unread, and the text fields
     * of the parsed form are among the parameters from their next use.
     * A form given to {@link #setMultipartForm(MultipartForm)} takes its place.
     *
     * @return the form, empty if the request has no multipart form
     */
    public MultipartForm getMultipartForm()
    {
        return this.multipartForm != null ? this.multipartForm : this.input.multipartForm();
    }

    /**
     * Sets the multipart form of this request. Copies made earlier keep their own form.
     *
     * @param multipartForm the form
     */
    public void setMultipartForm( final MultipartForm multipartForm )
    {
        this.multipartForm = requireNonNull( multipartForm );
    }

    /**
     * Ends reading of the body the request was received with. Parameters, body and multipart form that are
     * already read stay available. Form fields, a body and a multipart form that are still unread are never
     * read, also for copies of this request.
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
