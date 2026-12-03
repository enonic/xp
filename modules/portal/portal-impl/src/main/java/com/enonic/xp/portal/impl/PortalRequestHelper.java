package com.enonic.xp.portal.impl;

import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.portal.PortalRequest;
import com.enonic.xp.portal.RenderMode;
import com.enonic.xp.security.acl.Permission;
import com.enonic.xp.site.Site;
import com.enonic.xp.site.SiteConfigs;
import com.enonic.xp.site.SiteConfigsDataSerializer;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebException;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.vhost.VirtualHost;

public final class PortalRequestHelper
{
    private PortalRequestHelper()
    {
    }

    public static boolean isSiteBase( final WebRequest webRequest )
    {
        return webRequest instanceof PortalRequest portalRequest && portalRequest.getMode() != null;
    }

    public static String getSiteRelativePath( final PortalRequest portalRequest )
    {
        final ContentPath contentPath = portalRequest.getContentPath();

        if ( contentPath == null || contentPath.isRoot() )
        {
            return "/";
        }

        if ( portalRequest.getMode() != RenderMode.EDIT )
        {
            return siteRelativePath( portalRequest.getSite(), contentPath );
        }

        final Content content = portalRequest.getContent();
        if ( content == null )
        {
            return contentPath.toString();
        }
        else if ( content.getPath().isRoot() )
        {
            return "/";
        }
        else
        {
            return siteRelativePath( portalRequest.getSite(), content.getPath() );
        }
    }

    public static Content getContentOrElseThrow( final PortalRequest portalRequest )
    {
        final Content content = portalRequest.getContent();
        if ( content != null )
        {
            if ( !isReadable( content ) )
            {
                throw denied( portalRequest, String.format( "Page [%s] not found", portalRequest.getContentPath() ),
                              String.format( "You don't have permission to access [%s]", portalRequest.getContentPath() ) );
            }
            return content;
        }
        else
        {
            throw WebException.notFound( String.format( "Page [%s] not found", portalRequest.getContentPath() ) );
        }
    }

    public static WebException denied( final WebRequest request, final String notFoundMessage, final String forbiddenMessage )
    {
        final VirtualHost virtualHost = request.getVirtualHost();
        if ( virtualHost == null )
        {
            return WebException.forbidden( forbiddenMessage );
        }
        final HttpStatus status = deniedStatus( virtualHost );
        return new WebException( status, status == HttpStatus.NOT_FOUND ? notFoundMessage : forbiddenMessage );
    }

    public static boolean hidesDenied( final WebRequest request )
    {
        final VirtualHost virtualHost = request.getVirtualHost();
        return virtualHost != null && deniedStatus( virtualHost ) == HttpStatus.NOT_FOUND;
    }

    public static boolean hidesDeniedFromAnyone( final WebRequest request )
    {
        final VirtualHost virtualHost = request.getVirtualHost();
        return virtualHost != null && ( virtualHost.getAnonymousDeniedStatus() == HttpStatus.NOT_FOUND ||
            virtualHost.getAuthenticatedDeniedStatus() == HttpStatus.NOT_FOUND );
    }

    private static HttpStatus deniedStatus( final VirtualHost virtualHost )
    {
        return ContextAccessor.current().getAuthInfo().isAuthenticated()
            ? virtualHost.getAuthenticatedDeniedStatus()
            : virtualHost.getAnonymousDeniedStatus();
    }

    public static boolean isReadable( final Content content )
    {
        return !content.getPath().isRoot() &&
            content.getPermissions().isAllowedFor( ContextAccessor.current().getAuthInfo().getPrincipals(), Permission.READ );
    }

    public static Site getSiteOrElseThrow( final PortalRequest portalRequest )
    {
        if ( portalRequest.getSite() != null )
        {
            return portalRequest.getSite();
        }
        else
        {
            throw WebException.notFound( String.format( "Site for [%s] not found", portalRequest.getContentPath() ) );
        }
    }

    public static SiteConfigs getSiteConfigs( final PortalRequest portalRequest )
    {
        return portalRequest.getSite() != null
            ? SiteConfigsDataSerializer.fromData( portalRequest.getSite().getData().getRoot() )
            : portalRequest.getProject() != null ? portalRequest.getProject().getSiteConfigs() : SiteConfigs.empty();
    }

    private static String siteRelativePath( final Site site, final ContentPath contentPath )
    {
        if ( site == null )
        {
            return contentPath.toString();
        }
        else if ( site.getPath().equals( contentPath ) )
        {
            return "/";
        }
        else
        {
            return contentPath.toString().substring( site.getPath().toString().length() );
        }
    }
}
