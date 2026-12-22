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
 * Parameters, body and multipart form of a servlet request.
 * <p>
 * An input that offers the body reads each of them when it is first asked for. The first use of the parameters parses
 * the query string and reads the fields of an {@code application/x-www-form-urlencoded} body. The first request for
 * the body reads a text or JSON body. The first request for the multipart form parses a {@code multipart/form-data}
 * body, and the text fields of the form join the parameters at that moment. The input stops reading the servlet request
 * when its unread body is discarded.
 * <p>
 * An input without the body takes the fields of an {@code application/x-www-form-urlencoded} body when it is created
 * and leaves the servlet request alone from then on. Its query string is parsed on first use of the parameters, and
 * parameters that can not be read are left out of it. A failure to read the parameters of a servlet request is kept
 * with that request and reported by the input that offers its body.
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
        final String contentType = request.getContentType();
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
     * Parses the multipart form of a servlet request. The text fields of the form join the parameters of the input
     * that offers the body of the same request.
     */
    public static MultipartForm multipartForm( final HttpServletRequest request )
    {
        if ( !isType( request.getContentType(), MULTIPART_CONTENT_TYPE ) )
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
    public synchronized Optional<Object> body()
    {
        if ( readsBody() )
        {
            readBody( this.maxBodySize );
        }
        return Optional.<Object>ofNullable( this.body );
    }

    @Override
    public synchronized Optional<Object> body( final long maxSize )
    {
        if ( readsBody() )
        {
            readBody( maxSize );
        }
        else if ( this.body != null )
        {
            RequestBodyReader.requireSize( this.body, maxSize );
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
        addMultipartFields();
        return this.multipartForm;
    }

    @Override
    public synchronized void discardUnreadBody()
    {
        this.detached = true;
        this.lenient = true;
        this.paramsFailure = null;
        this.bodyFailure = null;
        this.multipartFailure = null;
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
        RequestBodyReader.requireDeclaredSize( this.request, maxSize );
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
        if ( this.paramsLoaded )
        {
            return this.loadedParams;
        }
        if ( this.paramsFailure != null )
        {
            throw this.paramsFailure;
        }
        try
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
        catch ( RuntimeException e )
        {
            if ( !this.lenient )
            {
                this.paramsFailure = new WebException( HttpStatus.BAD_REQUEST, "Request parameters can not be read", e );
                throw this.paramsFailure;
            }
            putReadableQueryParameters();
        }
        this.paramsLoaded = true;
        return this.loadedParams;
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
        this.queryNames = ImmutableMultiset.copyOf( queryParams.keys() );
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
        if ( this.detached )
        {
            return false;
        }
        if ( this.multipart )
        {
            return Boolean.TRUE.equals( this.request.getAttribute( MULTIPART_PARSED_ATTRIBUTE ) );
        }
        return this.form;
    }

    private void addMultipartFields()
    {
        if ( !this.paramsLoaded )
        {
            loadParams();
            return;
        }

        final Multiset<String> names = this.queryNames;
        if ( names != null )
        {
            this.queryNames = null;
            final Map<String, String[]> parameters;
            try
            {
                parameters = requestParameters();
            }
            catch ( RuntimeException e )
            {
                throw new WebException( HttpStatus.BAD_REQUEST, "Request parameters can not be read", e );
            }
            parameters.forEach( ( name, values ) -> {
                final int fromQuery = Math.min( names.count( name ), values.length );
                this.loadedParams.putAll( name, Arrays.asList( values ).subList( fromQuery, values.length ) );
            } );
        }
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
