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
 * Parameters, body and multipart form of a servlet request, read when they are first asked for.
 * <p>
 * The query string is parsed on first use of the parameters. The first use of the parameters also reads the fields of
 * an {@code application/x-www-form-urlencoded} body. An input that offers the body reads a text or JSON body on the
 * first request for it, and parses a {@code multipart/form-data} body on the first request for the multipart form;
 * the text fields of the form join the parameters at that moment.
 */
@NullMarked
public final class ServletRequestInput
    implements WebRequestInput
{
    private static final String ATTRIBUTE = ServletRequestInput.class.getName();

    private static final String MULTIPART_PARSED_ATTRIBUTE = ATTRIBUTE + ".multipartParsed";

    private static final String FORM_CONTENT_TYPE = "application/x-www-form-urlencoded";

    private static final String MULTIPART_CONTENT_TYPE = "multipart/form-data";

    private final HttpServletRequest request;

    private final @Nullable String query;

    private final boolean form;

    private final boolean multipart;

    private final boolean bodyOffered;

    private final long maxBodySize;

    private final ListMultimap<String, String> loadedParams = MultimapBuilder.linkedHashKeys().arrayListValues().build();

    private final Multimap<String, String> params = new LazyParams();

    private boolean discarded;

    private boolean paramsLoaded;

    private @Nullable RuntimeException paramsFailure;

    private @Nullable Multiset<String> queryNames;

    private boolean bodyLoaded;

    private @Nullable Object body;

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
        this.bodyOffered = bodyOffered;
        this.maxBodySize = maxBodySize;
    }

    static ServletRequestInput withoutBody( final HttpServletRequest request )
    {
        return new ServletRequestInput( request, false, 0 );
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
        if ( offersBody() && !this.bodyLoaded )
        {
            if ( this.bodyFailure != null )
            {
                throw this.bodyFailure;
            }
            try
            {
                this.body = RequestBodyReader.readBody( this.request, this.maxBodySize );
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
        return Optional.ofNullable( this.body );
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
        this.discarded = true;
        this.paramsFailure = null;
        this.bodyFailure = null;
        this.multipartFailure = null;
    }

    private synchronized boolean offersBody()
    {
        return this.bodyOffered && !this.discarded;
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
            if ( readsFormFields() )
            {
                putAll( this.request.getParameterMap() );
            }
            else
            {
                final ListMultimap<String, String> queryParams = QueryParameters.parse( this.query );
                this.loadedParams.putAll( queryParams );
                this.queryNames = ImmutableMultiset.copyOf( queryParams.keys() );
            }
        }
        catch ( RuntimeException e )
        {
            if ( !this.discarded )
            {
                this.paramsFailure = new WebException( HttpStatus.BAD_REQUEST, "Request parameters can not be read", e );
                throw this.paramsFailure;
            }
        }
        this.paramsLoaded = true;
        return this.loadedParams;
    }

    private boolean readsFormFields()
    {
        if ( this.discarded )
        {
            return false;
        }
        return this.form || this.bodyOffered && Boolean.TRUE.equals( this.request.getAttribute( MULTIPART_PARSED_ATTRIBUTE ) );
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
            this.request.getParameterMap().forEach( ( name, values ) -> {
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
