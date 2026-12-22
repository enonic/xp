package com.enonic.xp.web.impl.serializer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.google.common.collect.ForwardingListMultimap;
import com.google.common.collect.ImmutableMultiset;
import com.google.common.collect.ListMultimap;
import com.google.common.collect.Multimap;
import com.google.common.collect.MultimapBuilder;
import com.google.common.collect.Multiset;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebRequestInput;
import com.enonic.xp.web.impl.multipart.MultipartFormImpl;
import com.enonic.xp.web.multipart.MultipartForm;

/**
 * A {@link WebRequestInput} backed by a servlet request.
 * <p>
 * An input created with the body reads the servlet request lazily:
 * <ul>
 * <li>Parameters: the first access parses the query string and reads the fields of an
 * {@code application/x-www-form-urlencoded} body.</li>
 * <li>Body: the first invocation of {@link #body()} or {@link #body(long)} reads a text or JSON body within the
 * size limit of that invocation. Subsequent invocations repeat its outcome, the cached body or the failure, until
 * the unread body is discarded.</li>
 * <li>Multipart form: the first invocation of {@link #multipartForm()} parses a {@code multipart/form-data} body
 * without loading the parameters. The text fields of the parsed form are included in the parameters from the next
 * access to them.</li>
 * </ul>
 * {@link #discardUnreadBody()} stops all reading from the servlet request. The text fields of a form parsed before
 * that call are included in the parameters.
 * <p>
 * An input created without the body reads the fields of an {@code application/x-www-form-urlencoded} body on
 * creation and never reads from the servlet request afterwards. Its query string is parsed together with those
 * fields, or on first access to the parameters if the request has no such body. Parameters that cannot be parsed
 * are omitted. A failure to read the parameters of a servlet request is stored with that request and is reported
 * by the input created with the body.
 */
@NullMarked
public final class ServletRequestInput
    implements WebRequestInput
{
    private static final String ATTRIBUTE = ServletRequestInput.class.getName();

    private static final String MULTIPART_PARSED_ATTRIBUTE = ATTRIBUTE + ".multipartParsed";

    private static final String PARAMS_FAILURE_ATTRIBUTE = ATTRIBUTE + ".paramsFailure";

    private static final String FORM_CONTENT_TYPE = "application/x-www-form-urlencoded";

    private static final String MULTIPART_CONTENT_TYPE = "multipart/form-data";

    private final HttpServletRequest request;

    private final @Nullable String query;

    private final boolean form;

    private final boolean multipart;

    private final boolean text;

    private final boolean bodyOffered;

    private final long maxBodySize;

    private final ListMultimap<String, String> loadedParams = MultimapBuilder.linkedHashKeys().arrayListValues().build();

    private final Multimap<String, String> params = new LazyParams();

    private boolean detached;

    private boolean lenient;

    private boolean paramsLoaded;

    private @Nullable RuntimeException paramsFailure;

    private @Nullable Multiset<String> queryNames;

    private boolean bodyLoaded;

    private @Nullable String body;

    private @Nullable RuntimeException bodyFailure;

    private @Nullable MultipartForm multipartForm;

    private @Nullable RuntimeException multipartFailure;

    private ServletRequestInput( final HttpServletRequest request, final boolean bodyOffered, final long maxBodySize )
    {
        this.request = request;
        this.query = request.getQueryString();
        final String contentType = RequestContentType.of( request );
        this.form = isType( contentType, FORM_CONTENT_TYPE );
        this.multipart = isType( contentType, MULTIPART_CONTENT_TYPE );
        this.text = RequestBodyReader.isText( contentType );
        this.bodyOffered = bodyOffered;
        this.maxBodySize = maxBodySize;
        this.lenient = !bodyOffered;
    }

    static ServletRequestInput withoutBody( final HttpServletRequest request )
    {
        final ServletRequestInput input = new ServletRequestInput( request, false, 0 );
        input.detachWithParams();
        return input;
    }

    static ServletRequestInput withBody( final HttpServletRequest request, final long maxBodySize )
    {
        final ServletRequestInput input = new ServletRequestInput( request, true, maxBodySize );
        request.setAttribute( ATTRIBUTE, input );
        return input;
    }

    /**
     * Parses the multipart form of a servlet request. The text fields of the parsed form are included in the
     * parameters of the input created with the body of the same request.
     *
     * @param request the servlet request
     * @return the parsed form; an empty form if the request has no {@code multipart/form-data} body
     * @throws WebException with status 400 (Bad Request) if the body cannot be parsed as a multipart form
     * @throws UncheckedIOException if an I/O error occurs while the body is read
     */
    public static MultipartForm multipartForm( final HttpServletRequest request )
    {
        if ( !isType( RequestContentType.of( request ), MULTIPART_CONTENT_TYPE ) )
        {
            return MultipartForm.empty();
        }
        if ( request.getAttribute( ATTRIBUTE ) instanceof ServletRequestInput input && input.offersBody() )
        {
            return input.multipartForm();
        }
        return parseMultipartForm( request );
    }

    @Override
    public Multimap<String, String> params()
    {
        return this.params;
    }

    @Override
    public Optional<Object> body()
    {
        return body( this.maxBodySize );
    }

    @Override
    public synchronized Optional<Object> body( final long maxSize )
    {
        if ( readsBody() )
        {
            readBody( maxSize );
        }
        return Optional.<Object>ofNullable( this.body );
    }

    @Override
    public synchronized boolean hasBody()
    {
        return this.body != null || readsBody();
    }

    @Override
    public synchronized MultipartForm multipartForm()
    {
        if ( this.multipartForm != null )
        {
            return this.multipartForm;
        }
        if ( !this.multipart || !offersBody() )
        {
            return MultipartForm.empty();
        }
        if ( this.multipartFailure != null )
        {
            throw this.multipartFailure;
        }
        try
        {
            this.multipartForm = parseMultipartForm( this.request );
        }
        catch ( RuntimeException e )
        {
            this.multipartFailure = e;
            throw e;
        }
        return this.multipartForm;
    }

    @Override
    public synchronized void discardUnreadBody()
    {
        this.lenient = true;
        this.paramsFailure = null;
        this.bodyFailure = null;
        this.multipartFailure = null;
        if ( !this.detached && multipartParsed() )
        {
            loadParams();
        }
        this.detached = true;
    }

    private synchronized void detachWithParams()
    {
        if ( readsRequestParameters() )
        {
            loadParams();
        }
        this.detached = true;
    }

    private synchronized boolean offersBody()
    {
        return this.bodyOffered && !this.detached;
    }

    private boolean readsBody()
    {
        return this.text && !this.bodyLoaded && offersBody();
    }

    private void readBody( final long maxSize )
    {
        if ( this.bodyFailure != null )
        {
            throw this.bodyFailure;
        }
        try
        {
            this.body = RequestBodyReader.readBody( this.request, maxSize );
        }
        catch ( IOException e )
        {
            this.bodyFailure = new UncheckedIOException( e );
            throw this.bodyFailure;
        }
        catch ( RuntimeException e )
        {
            this.bodyFailure = e;
            throw e;
        }
        this.bodyLoaded = true;
    }

    private synchronized ListMultimap<String, String> loadParams()
    {
        if ( this.paramsFailure != null )
        {
            throw this.paramsFailure;
        }
        final Multiset<String> names = this.queryNames;
        try
        {
            if ( !this.paramsLoaded )
            {
                putParameters();
            }
            else if ( names != null && readsRequestParameters() )
            {
                putBodyParameters( names );
            }
        }
        catch ( RuntimeException e )
        {
            if ( !this.lenient )
            {
                this.paramsFailure = new WebException( HttpStatus.BAD_REQUEST, "Request parameters can not be read", e );
                throw this.paramsFailure;
            }
            if ( !this.paramsLoaded )
            {
                putReadableQueryParameters();
            }
        }
        this.paramsLoaded = true;
        return this.loadedParams;
    }

    private void putParameters()
    {
        if ( readsRequestParameters() )
        {
            putAll( requestParameters() );
        }
        else
        {
            putQueryParameters();
        }
    }

    private void putBodyParameters( final Multiset<String> names )
    {
        final Map<String, String[]> parameters = requestParameters();
        this.queryNames = null;
        parameters.forEach( ( name, values ) -> {
            final int fromQuery = Math.min( names.count( name ), values.length );
            this.loadedParams.putAll( name, Arrays.asList( values ).subList( fromQuery, values.length ) );
        } );
    }

    private Map<String, String[]> requestParameters()
    {
        if ( this.request.getAttribute( PARAMS_FAILURE_ATTRIBUTE ) instanceof RuntimeException failure )
        {
            throw failure;
        }
        try
        {
            return this.request.getParameterMap();
        }
        catch ( RuntimeException e )
        {
            this.request.setAttribute( PARAMS_FAILURE_ATTRIBUTE, e );
            throw e;
        }
    }

    private void putQueryParameters()
    {
        final ListMultimap<String, String> queryParams = QueryParameters.parse( this.query );
        this.loadedParams.putAll( queryParams );
        this.queryNames = this.multipart && !this.detached ? ImmutableMultiset.copyOf( queryParams.keys() ) : null;
    }

    private void putReadableQueryParameters()
    {
        try
        {
            putQueryParameters();
        }
        catch ( IllegalArgumentException e )
        {
            this.loadedParams.clear();
        }
    }

    private boolean readsRequestParameters()
    {
        return !this.detached && ( this.form || multipartParsed() );
    }

    private boolean multipartParsed()
    {
        return this.multipart && Boolean.TRUE.equals( this.request.getAttribute( MULTIPART_PARSED_ATTRIBUTE ) );
    }

    private void putAll( final Map<String, String[]> parameters )
    {
        parameters.forEach( ( name, values ) -> this.loadedParams.putAll( name, Arrays.asList( values ) ) );
    }

    private static MultipartForm parseMultipartForm( final HttpServletRequest request )
    {
        final MultipartForm form;
        try
        {
            form = new MultipartFormImpl( request.getParts() );
        }
        catch ( IOException e )
        {
            throw new UncheckedIOException( e );
        }
        catch ( ServletException | RuntimeException e )
        {
            throw new WebException( HttpStatus.BAD_REQUEST, "Multipart form can not be read", e );
        }
        request.setAttribute( MULTIPART_PARSED_ATTRIBUTE, Boolean.TRUE );
        return form;
    }

    private static boolean isType( final @Nullable String contentType, final String type )
    {
        if ( contentType == null )
        {
            return false;
        }
        final int parametersStart = contentType.indexOf( ';' );
        final String baseType = parametersStart < 0 ? contentType : contentType.substring( 0, parametersStart );
        return type.equalsIgnoreCase( baseType.trim() );
    }

    private final class LazyParams
        extends ForwardingListMultimap<String, String>
    {
        @Override
        protected ListMultimap<String, String> delegate()
        {
            return loadParams();
        }
    }
}
