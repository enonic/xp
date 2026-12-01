package com.enonic.xp.portal.impl.handler;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import com.google.common.net.MediaType;

import com.enonic.xp.portal.PortalRequest;
import com.enonic.xp.portal.PortalResponse;
import com.enonic.xp.portal.idprovider.IdProviderControllerExecutionParams;
import com.enonic.xp.portal.idprovider.IdProviderControllerService;
import com.enonic.xp.portal.impl.RedirectChecksumService;
import com.enonic.xp.portal.impl.idprovider.OAuthEndpoints;
import com.enonic.xp.portal.impl.idprovider.OAuthHandler;
import com.enonic.xp.portal.impl.idprovider.OAuthMetadataService;
import com.enonic.xp.security.IdProviderKey;
import com.enonic.xp.trace.Traced;
import com.enonic.xp.trace.Tracer;
import com.enonic.xp.web.HttpMethod;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.dispatch.DispatchConstants;
import com.enonic.xp.web.vhost.IdProviderFlow;
import com.enonic.xp.web.vhost.VirtualHost;
import com.enonic.xp.web.vhost.VirtualHostIdProvider;

@Component(service = IdentityHandler.class, configurationPid = "com.enonic.xp.portal")
public class IdentityHandler
{
    private static final Pattern PATTERN = Pattern.compile( "^(?<idp>[^/]+)(?:/(?<fun>login|logout|(?:device/code|device|authorize|token|revoke|register|\\.well-known/(?:openid-configuration|oauth-authorization-server))\\z))?" );

    private final IdProviderControllerService idProviderControllerService;

    private final RedirectChecksumService redirectChecksumService;

    private final OAuthHandler oauthHandler;

    private final OAuthMetadataService oauthMetadata;

    @Activate
    public IdentityHandler( @Reference final IdProviderControllerService idProviderControllerService,
                            @Reference final RedirectChecksumService redirectChecksumService,
                            @Reference final OAuthHandler oauthHandler, @Reference final OAuthMetadataService oauthMetadata )
    {
        this.idProviderControllerService = idProviderControllerService;
        this.redirectChecksumService = redirectChecksumService;
        this.oauthHandler = oauthHandler;
        this.oauthMetadata = oauthMetadata;
    }

    public PortalResponse handle( final WebRequest webRequest )
        throws IOException
    {
        final String restPath = HandlerHelper.findEndpointPath( webRequest, "idprovider" );
        final Matcher matcher = PATTERN.matcher( restPath );

        if ( !matcher.find() )
        {
            throw WebException.notFound( "Not a valid idprovider url pattern" );
        }

        if ( !HttpMethod.isStandard( webRequest.getMethod() ) )
        {
            throw new WebException( HttpStatus.METHOD_NOT_ALLOWED, String.format( "Method %s not allowed", webRequest.getMethod() ) );
        }

        if ( webRequest.getMethod() == HttpMethod.OPTIONS )
        {
            return HandlerHelper.handleDefaultOptions( HttpMethod.standard() );
        }

        final IdProviderKey idProviderKey = parseIdProviderKey( matcher.group( "idp" ) );

        final VirtualHost virtualHost = webRequest.getVirtualHost();

        final VirtualHostIdProvider idProvider = virtualHost.getIdProviders().get( idProviderKey );
        if ( idProvider == null )
        {
            throw WebException.forbidden( String.format( "'%s' id provider is forbidden", idProviderKey ) );
        }

        final String target = virtualHost.getTarget();
        if ( !webRequest.getRawPath().startsWith( target + ( target.endsWith( "/" ) ? "_/idprovider/" : "/_/idprovider/" ) ) )
        {
            throw WebException.notFound( "Not a valid idprovider url pattern" );
        }

        String idProviderFunction = matcher.group( "fun" );

        if ( idProviderFunction != null && idProviderFunction.startsWith( ".well-known/" ) )
        {
            if ( !DispatchConstants.WEB_CONNECTOR.equals( webRequest.getRawRequest().getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ) )
            {
                throw WebException.notFound( "OAuth metadata is served on the web endpoint only" );
            }
            if ( webRequest.getMethod() != HttpMethod.GET && webRequest.getMethod() != HttpMethod.HEAD )
            {
                throw new WebException( HttpStatus.METHOD_NOT_ALLOWED, String.format( "Method %s not allowed", webRequest.getMethod() ) );
            }
            return PortalResponse.create()
                .status( HttpStatus.OK )
                .contentType( MediaType.JSON_UTF_8 )
                .header( "Cache-Control", "private, max-age=300" )
                .body( oauthMetadata.authorizationServer( webRequest, idProviderKey ) )
                .build();
        }

        if ( OAuthEndpoints.isEndpoint( idProviderFunction ) )
        {
            if ( !DispatchConstants.WEB_CONNECTOR.equals( webRequest.getRawRequest().getAttribute( DispatchConstants.CONNECTOR_ATTRIBUTE ) ) )
            {
                throw WebException.notFound( "OAuth endpoints are served on the web endpoint only" );
            }
            final String requiredFlow = OAuthEndpoints.requiredFlow( idProviderFunction );
            if ( requiredFlow != null )
            {
                requireFlow( idProvider, requiredFlow, idProviderKey );
            }
            else if ( OAuthEndpoints.ISSUING_FLOWS.stream().noneMatch( idProvider::serves ) )
            {
                throw WebException.forbidden(
                    String.format( "No token-issuing flow %s is enabled for '%s' id provider", OAuthEndpoints.ISSUING_FLOWS,
                                   idProviderKey ) );
            }
            return doHandleDevice( idProviderKey, idProviderFunction, createPortalRequest( webRequest, idProviderKey, null ), idProvider );
        }

        if ( idProviderFunction != null )
        {
            requireFlow( idProvider, "logout".equals( idProviderFunction ) ? IdProviderFlow.LOGOUT : IdProviderFlow.LOGIN, idProviderKey );
        }

        final PortalRequest portalRequest = createPortalRequest( webRequest, idProviderKey, idProviderFunction );

        return doHandle( idProviderKey, idProviderFunction, portalRequest );
    }

    private static void requireFlow( final VirtualHostIdProvider settings, final String requiredFlow, final IdProviderKey idProviderKey )
    {
        if ( !settings.serves( requiredFlow ) )
        {
            throw WebException.forbidden( String.format( "'%s' flow is disabled for '%s' id provider", requiredFlow, idProviderKey ) );
        }
    }

    @Traced("portalRequest")
    private PortalResponse doHandleDevice( final IdProviderKey idProviderKey, final String endpoint, final PortalRequest portalRequest,
                                           final VirtualHostIdProvider settings )
    {
        Tracer.withCurrent( trace -> {
            trace.attribute( "path", portalRequest.getPath() );
            trace.attribute( "method", portalRequest.getMethod().toString() );
            trace.attribute( "host", portalRequest.getHost() );
        } );
        final PortalResponse portalResponse = oauthHandler.handle( portalRequest, idProviderKey, endpoint, settings );
        Tracer.withCurrent( trace -> {
            trace.attribute( "status", portalResponse.getStatus().value() );
            trace.attribute( "type", portalResponse.getContentType().toString() );
        } );
        return portalResponse;
    }

    @Traced("portalRequest")
    private PortalResponse doHandle( final IdProviderKey idProviderKey, final String idProviderFunction, final PortalRequest portalRequest )
        throws IOException
    {
        Tracer.withCurrent( trace -> {
            trace.attribute( "path", portalRequest.getPath() );
            trace.attribute( "method", portalRequest.getMethod().toString() );
            trace.attribute( "host", portalRequest.getHost() );
        } );

        final IdProviderControllerExecutionParams executionParams = IdProviderControllerExecutionParams.create()
            .idProviderKey( idProviderKey )
            .functionName( idProviderFunction )
            .portalRequest( portalRequest )
            .build();

        final PortalResponse portalResponse = idProviderControllerService.execute( executionParams );

        if ( portalResponse == null )
        {
            throw WebException.notFound(
                String.format( "ID Provider function [%s] not found for id provider [%s]", idProviderFunction, idProviderKey ) );
        }

        Tracer.withCurrent( trace -> {
            trace.attribute( "status", portalResponse.getStatus().value() );
            trace.attribute( "type", portalResponse.getContentType().toString() );
        } );
        return portalResponse;
    }

    private PortalRequest createPortalRequest( final WebRequest webRequest, final IdProviderKey idProviderName,
                                               final String idProviderFunction )
    {
        final PortalRequest portalRequest =
            webRequest instanceof PortalRequest ? (PortalRequest) webRequest : new PortalRequest( webRequest );

        portalRequest.setContextPath( portalRequest.getBasePath() + "/_/idprovider/" + idProviderName );

        if ( idProviderFunction != null )
        {
            checkTicket( portalRequest );
        }

        return portalRequest;
    }

    private void checkTicket( final PortalRequest req )
    {
        final String redirect = HandlerHelper.getParameter( req, "redirect" );
        if ( redirect != null )
        {
            final String ticket = HandlerHelper.removeParameter( req, "_ticket" );
            if ( ticket == null )
            {
                throw WebException.badRequest( "Missing ticket parameter" );
            }

            req.setValidTicket( redirectChecksumService.verifyChecksum( redirect, ticket ) );
        }
    }

    private static IdProviderKey parseIdProviderKey( final String value )
    {
        try
        {
            return IdProviderKey.from( value );
        }
        catch ( IllegalArgumentException e )
        {
            throw WebException.badRequest( String.format( "Invalid id provider key [%s]", value ), e );
        }
    }
}
