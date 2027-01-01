package com.enonic.xp.portal.impl.handler.portal;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import jakarta.servlet.http.HttpServletRequest;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.branch.Branch;
import com.enonic.xp.content.Content;
import com.enonic.xp.content.ContentId;
import com.enonic.xp.content.ContentNotFoundException;
import com.enonic.xp.content.ContentPath;
import com.enonic.xp.content.ContentService;
import com.enonic.xp.core.internal.cache.ScopedCache;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.portal.PortalRequest;
import com.enonic.xp.project.Project;
import com.enonic.xp.project.ProjectName;
import com.enonic.xp.project.ProjectService;
import com.enonic.xp.schema.content.ContentTypeName;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.acl.AccessControlEntry;
import com.enonic.xp.security.acl.AccessControlList;
import com.enonic.xp.security.acl.Permission;
import com.enonic.xp.site.Site;
import com.enonic.xp.web.HttpStatus;
import com.enonic.xp.web.WebRequest;
import com.enonic.xp.web.WebResponse;
import com.enonic.xp.web.vhost.VirtualHost;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SiteHandlerTest
{
    private SiteHandler handler;

    private WebRequest request;

    private WebResponse response;

    private ContentService contentService;

    private ProjectService projectService;

    @BeforeEach
    public final void setup()
    {
        this.contentService = mock( ContentService.class );
        this.projectService = mock( ProjectService.class );

        this.handler = new SiteHandler( contentService, projectService, mock() );

        final HttpServletRequest rawRequest = mock( HttpServletRequest.class );
        this.request = new WebRequest();
        this.request.setRawRequest( rawRequest );
        this.request.setRawPath( "/site/myrepo/draft/mycontent" );

        this.response = WebResponse.create().build();
    }

    @Test
    void testCanHandle()
    {
        assertTrue( handler.canHandle( request ) );

        request.setRawPath( "/admin/site/preview/mysite" );
        assertFalse( handler.canHandle( request ) );
    }

    @Test
    void nodeLookupsAreCachedWhenRendering()
        throws Exception
    {
        when( projectService.get( any() ) ).thenReturn( mock( Project.class ) );

        for ( final String path : List.of( "/site/myrepo/draft", "/site/myrepo/draft/_/component/main/0" ) )
        {
            assertTrue( isCached( path, "com.enonic.cms.myrepo" ) );
            assertTrue( isCached( path, "system.app" ) );
            assertFalse( isCached( path, "system-repo" ) );
            assertFalse( isCached( path, "systemxapp" ) );
        }
    }

    @Test
    void nodeLookupsAreNotCachedForOtherEndpoints()
        throws Exception
    {
        when( projectService.get( any() ) ).thenReturn( mock( Project.class ) );

        for ( final String endpoint : List.of( "service/app/name", "media/image", "components/0", "error/404" ) )
        {
            assertFalse( isCached( "/site/myrepo/draft/_/" + endpoint, "com.enonic.cms.myrepo" ) );
        }
    }

    @Test
    void nodeLookupsAreNotCachedAfterFailedRequest()
        throws Exception
    {
        when( projectService.get( any() ) ).thenThrow( new IllegalStateException() );
        this.request.setRawPath( "/site/myrepo/draft" );

        assertThatThrownBy( () -> handler.doHandle( request, response, mock() ) ).isInstanceOf( IllegalStateException.class );
        assertFalse( isCached( "com.enonic.cms.myrepo" ) );
    }

    private boolean isCached( final String path, final String repository )
        throws Exception
    {
        final AtomicBoolean cached = new AtomicBoolean();
        this.request.setRawPath( path );
        handler.doHandle( request, response, ( _, res ) -> {
            cached.set( isCached( repository ) );
            return res;
        } );
        return cached.get();
    }

    private static boolean isCached( final String repository )
    {
        ScopedCache.remember( repository, "probe", true );
        return ScopedCache.find( repository, "probe" ).isPresent();
    }

    @Test
    void createPortalRequestWithRootContent()
    {
        final Project project = mock( Project.class );
        when( projectService.get( eq( ProjectName.from( "myrepo" ) ) ) ).thenReturn( project );

        this.request.setRawPath( "/site/myrepo/master" );

        final PortalRequest portalRequest = handler.createPortalRequest( request, response );

        assertEquals( ContentPath.ROOT, portalRequest.getContentPath() );
        assertEquals( ProjectName.from( "myrepo" ).getRepoId(), portalRequest.getRepositoryId() );
        assertEquals( Branch.from( "master" ), portalRequest.getBranch() );
        assertEquals( project, portalRequest.getProject() );
    }

    @Test
    void createPortalRequestWithContentAndNearestSite()
    {
        final Project project = mock( Project.class );
        when( projectService.get( eq( ProjectName.from( "myrepo" ) ) ) ).thenReturn( project );

        final Content content = newContent();
        when( contentService.getByPath( eq( ContentPath.from( "/mysite/landing-page" ) ) ) ).thenReturn( content );

        final Site site = newSite();
        when( this.contentService.findNearestSiteByPath( eq( content.getPath() ) ) ).thenReturn( site );

        this.request.setRawPath( "/site/myrepo/master/mysite/landing-page" );

        final PortalRequest portalRequest = handler.createPortalRequest( request, response );

        assertEquals( content.getPath(), portalRequest.getContentPath() );
        assertEquals( ProjectName.from( "myrepo" ).getRepoId(), portalRequest.getRepositoryId() );
        assertEquals( Branch.from( "master" ), portalRequest.getBranch() );
        assertEquals( content, portalRequest.getContent() );
        assertEquals( site, portalRequest.getSite() );
        assertEquals( project, portalRequest.getProject() );
    }

    @Test
    void createPortalRequestWithContentWhichIsSite()
    {
        final Project project = mock( Project.class );
        when( projectService.get( eq( ProjectName.from( "myrepo" ) ) ) ).thenReturn( project );

        final Site site = newSite();
        when( contentService.getByPath( eq( ContentPath.from( "/mysite" ) ) ) ).thenReturn( site );

        this.request.setRawPath( "/site/myrepo/master/mysite" );

        final PortalRequest portalRequest = handler.createPortalRequest( request, response );

        assertEquals( site.getPath(), portalRequest.getContentPath() );
        assertEquals( ProjectName.from( "myrepo" ).getRepoId(), portalRequest.getRepositoryId() );
        assertEquals( Branch.from( "master" ), portalRequest.getBranch() );
        assertEquals( site, portalRequest.getContent() );
        assertEquals( site, portalRequest.getSite() );
        assertEquals( project, portalRequest.getProject() );
    }

    @Test
    void createPortalRequestContentNotFound()
    {
        final Branch branch = Branch.from( "master" );
        final Project project = mock( Project.class );
        final ProjectName projectName = ProjectName.from( "myrepo" );

        when( projectService.get( eq( projectName ) ) ).thenReturn( project );

        final ContentNotFoundException contentNotFoundException = ContentNotFoundException.create()
            .contentId( ContentId.from( "contentid" ) )
            .repositoryId( projectName.getRepoId() )
            .branch( branch )
            .contentRoot( NodePath.ROOT )
            .build();

        when( contentService.getByPath( eq( ContentPath.from( "/mysite/landing-page" ) ) ) ).thenThrow( contentNotFoundException );

        this.request.setRawPath( "/site/myrepo/master/mysite/landing-page" );

        final PortalRequest portalRequest = handler.createPortalRequest( request, response );

        assertEquals( ContentPath.from( "/mysite/landing-page" ), portalRequest.getContentPath() );
        assertEquals( projectName.getRepoId(), portalRequest.getRepositoryId() );
        assertEquals( Branch.from( "master" ), portalRequest.getBranch() );
        assertEquals( project, portalRequest.getProject() );
        assertNull( portalRequest.getContent() );
        assertNull( portalRequest.getSite() );
    }

    @Test
    void createPortalRequestHidesUnreadableContentAsMissing()
    {
        when( projectService.get( eq( ProjectName.from( "myrepo" ) ) ) ).thenReturn( mock( Project.class ) );

        final Content content = Content.create( newContent() ).permissions( adminOnly() ).build();
        when( contentService.getByPath( eq( ContentPath.from( "/mysite/landing-page" ) ) ) ).thenReturn( content );

        final Site site = newSite();
        when( this.contentService.findNearestSiteByPath( eq( ContentPath.from( "/mysite/landing-page" ) ) ) ).thenReturn( site );

        this.request.setRawPath( "/site/myrepo/master/mysite/landing-page" );
        this.request.setVirtualHost( hidingVirtualHost() );

        final PortalRequest portalRequest = handler.createPortalRequest( request, response );

        assertNull( portalRequest.getContent() );
        assertEquals( ContentPath.from( "/mysite/landing-page" ), portalRequest.getContentPath() );
        assertEquals( site, portalRequest.getSite() );
    }

    @Test
    void createPortalRequestKeepsUnreadableContentWhenNotHidden()
    {
        when( projectService.get( eq( ProjectName.from( "myrepo" ) ) ) ).thenReturn( mock( Project.class ) );

        final Content content = Content.create( newContent() ).permissions( adminOnly() ).build();
        when( contentService.getByPath( eq( ContentPath.from( "/mysite/landing-page" ) ) ) ).thenReturn( content );

        final VirtualHost virtualHost = mock( VirtualHost.class );
        when( virtualHost.getAnonymousDeniedStatus() ).thenReturn( HttpStatus.UNAUTHORIZED );

        this.request.setRawPath( "/site/myrepo/master/mysite/landing-page" );
        this.request.setVirtualHost( virtualHost );

        assertEquals( content, handler.createPortalRequest( request, response ).getContent() );
    }

    @Test
    void createPortalRequestKeepsUnreadableContentForEndpoint()
    {
        when( projectService.get( eq( ProjectName.from( "myrepo" ) ) ) ).thenReturn( mock( Project.class ) );

        final Content content = Content.create( newContent() ).permissions( adminOnly() ).build();
        when( contentService.getByPath( eq( ContentPath.from( "/mysite/landing-page" ) ) ) ).thenReturn( content );

        final Site site = Site.create( newSite() ).permissions( adminOnly() ).build();
        when( this.contentService.findNearestSiteByPath( eq( content.getPath() ) ) ).thenReturn( site );

        this.request.setRawPath( "/site/myrepo/master/mysite/landing-page/_/service/myapp/myservice" );
        this.request.setVirtualHost( hidingVirtualHost() );

        final PortalRequest portalRequest = handler.createPortalRequest( request, response );

        assertEquals( content, portalRequest.getContent() );
        assertEquals( site, portalRequest.getSite() );
    }

    @Test
    void createPortalRequestKeepsUnreadableSiteOfReadableContent()
    {
        when( projectService.get( eq( ProjectName.from( "myrepo" ) ) ) ).thenReturn( mock( Project.class ) );

        final Content content = newContent();
        when( contentService.getByPath( eq( ContentPath.from( "/mysite/landing-page" ) ) ) ).thenReturn( content );

        final Site site = Site.create( newSite() ).permissions( adminOnly() ).build();
        when( this.contentService.findNearestSiteByPath( eq( content.getPath() ) ) ).thenReturn( site );

        this.request.setRawPath( "/site/myrepo/master/mysite/landing-page" );
        this.request.setVirtualHost( hidingVirtualHost() );

        final PortalRequest portalRequest = handler.createPortalRequest( request, response );

        assertEquals( content, portalRequest.getContent() );
        assertEquals( site, portalRequest.getSite() );
    }

    @Test
    void createPortalRequestHidesUnreadableNestedSiteAsMissing()
    {
        when( projectService.get( eq( ProjectName.from( "myrepo" ) ) ) ).thenReturn( mock( Project.class ) );

        final Site outer = site( "outer", ContentPath.ROOT, everyone() );
        final Site inner = site( "private", outer.getPath(), adminOnly() );
        when( contentService.getByPath( eq( inner.getPath() ) ) ).thenReturn( inner );
        when( contentService.findNearestSiteByPath( eq( inner.getPath() ) ) ).thenReturn( inner );
        when( contentService.findNearestSiteByPath( eq( outer.getPath() ) ) ).thenReturn( outer );

        this.request.setRawPath( "/site/myrepo/master/outer/private" );
        this.request.setVirtualHost( hidingVirtualHost() );

        final PortalRequest portalRequest = handler.createPortalRequest( request, response );

        assertNull( portalRequest.getContent() );
        assertEquals( inner.getPath(), portalRequest.getContentPath() );
        assertEquals( outer, portalRequest.getSite() );
    }

    @Test
    void createPortalRequestResolvesMissingPathUnderUnreadableSiteToOuterSite()
    {
        when( projectService.get( eq( ProjectName.from( "myrepo" ) ) ) ).thenReturn( mock( Project.class ) );

        final Site outer = site( "outer", ContentPath.ROOT, everyone() );
        final Site inner = site( "private", outer.getPath(), adminOnly() );
        final ContentPath missing = ContentPath.from( "/outer/private/missing" );
        when( contentService.getByPath( eq( missing ) ) ).thenThrow( ContentNotFoundException.class );
        when( contentService.findNearestSiteByPath( eq( missing ) ) ).thenReturn( inner );
        when( contentService.findNearestSiteByPath( eq( outer.getPath() ) ) ).thenReturn( outer );

        this.request.setRawPath( "/site/myrepo/master/outer/private/missing" );
        this.request.setVirtualHost( hidingVirtualHost() );

        assertEquals( outer, handler.createPortalRequest( request, response ).getSite() );
    }

    @Test
    void createPortalRequestHidesUnreadableTopLevelSite()
    {
        when( projectService.get( eq( ProjectName.from( "myrepo" ) ) ) ).thenReturn( mock( Project.class ) );

        final Site site = Site.create( newSite() ).permissions( adminOnly() ).build();
        when( contentService.getByPath( eq( ContentPath.from( "/mysite/missing" ) ) ) ).thenThrow( ContentNotFoundException.class );
        when( this.contentService.findNearestSiteByPath( eq( ContentPath.from( "/mysite/missing" ) ) ) ).thenReturn( site );

        this.request.setRawPath( "/site/myrepo/master/mysite/missing" );
        this.request.setVirtualHost( hidingVirtualHost() );

        final PortalRequest portalRequest = handler.createPortalRequest( request, response );

        assertNull( portalRequest.getContent() );
        assertNull( portalRequest.getSite() );
    }

    private static Site site( final String name, final ContentPath parentPath, final AccessControlList permissions )
    {
        return Site.create()
            .id( ContentId.from( name + "-id" ) )
            .data( new PropertyTree() )
            .name( name )
            .parentPath( parentPath )
            .permissions( permissions )
            .build();
    }

    private static AccessControlList everyone()
    {
        return AccessControlList.create()
            .add( AccessControlEntry.create().allow( Permission.READ ).principal( RoleKeys.EVERYONE ).build() )
            .build();
    }

    private static VirtualHost hidingVirtualHost()
    {
        final VirtualHost virtualHost = mock( VirtualHost.class );
        when( virtualHost.getAnonymousDeniedStatus() ).thenReturn( HttpStatus.NOT_FOUND );
        return virtualHost;
    }

    private static AccessControlList adminOnly()
    {
        return AccessControlList.create()
            .add( AccessControlEntry.create().allow( Permission.READ ).principal( RoleKeys.ADMIN ).build() )
            .build();
    }

    private Content newContent()
    {
        final Content.Builder<?> builder = Content.create();
        builder.id( ContentId.from( "c8da0c10-0002-4b68-b407-87412f3e45c8" ) );
        builder.name( "landing-page" );
        builder.displayName( "My Landing Page" );
        builder.parentPath( ContentPath.from( "/mysite" ) );
        builder.type( ContentTypeName.from( ApplicationKey.from( "com.enonic.test.app" ), "landing-page" ) );
        builder.modifier( PrincipalKey.from( "user:system:admin" ) );
        builder.modifiedTime( Instant.ofEpochSecond( 0 ) );
        builder.creator( PrincipalKey.from( "user:system:admin" ) );
        builder.createdTime( Instant.ofEpochSecond( 0 ) );
        builder.data( new PropertyTree() );
        builder.permissions( AccessControlList.create()
                                 .add( AccessControlEntry.create().allow( Permission.READ ).principal( RoleKeys.EVERYONE ).build() )
                                 .build() );
        return builder.build();
    }

    private Site newSite()
    {

        final Site.Builder site = Site.create();
        site.id( ContentId.from( "site0c10-0002-4b68-b407-87412f3e45c9" ) );
        site.data( new PropertyTree() );
        site.name( "mysite" );
        site.parentPath( ContentPath.ROOT );
        site.permissions( AccessControlList.create()
                              .add( AccessControlEntry.create().allow( Permission.READ ).principal( RoleKeys.EVERYONE ).build() )
                              .build() );
        return site.build();
    }
}
