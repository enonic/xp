package com.enonic.xp.core.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.felix.framework.Felix;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.ops4j.pax.tinybundles.TinyBundles;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Constants;

import com.google.common.io.ByteSource;
import com.google.common.io.ByteStreams;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationConflictException;
import com.enonic.xp.app.ApplicationDescriptor;
import com.enonic.xp.app.ApplicationInstallException;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationRepoConstants;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.app.CreateOrUpdateApplicationDescriptorParams;
import com.enonic.xp.app.InstallGlobalApplicationParams;
import com.enonic.xp.app.UninstallApplicationParams;
import com.enonic.xp.audit.AuditLogService;
import com.enonic.xp.exception.ForbiddenAccessException;
import com.enonic.xp.icon.Icon;
import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.core.AbstractNodeTest;
import com.enonic.xp.core.impl.app.AppConfig;
import com.enonic.xp.core.impl.app.AppFilterServiceImpl;
import com.enonic.xp.core.impl.app.ApplicationAuditLogSupportImpl;
import com.enonic.xp.core.impl.app.ApplicationBundleException;
import com.enonic.xp.core.impl.app.ApplicationDescriptorServiceImpl;
import com.enonic.xp.core.impl.app.ApplicationFactoryServiceImpl;
import com.enonic.xp.core.impl.app.ApplicationHelper;
import com.enonic.xp.core.impl.app.ApplicationListenerHub;
import com.enonic.xp.core.impl.app.ApplicationRegistryImpl;
import com.enonic.xp.core.impl.app.ApplicationRepoServiceImpl;
import com.enonic.xp.core.impl.app.ApplicationServiceImpl;
import com.enonic.xp.core.impl.app.DynamicSchemaAuditLogSupport;
import com.enonic.xp.core.impl.app.resource.ResourceServiceImpl;
import com.enonic.xp.core.impl.event.EventPublisherImpl;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.node.UpdateNodeParams;
import com.enonic.xp.resource.Resource;
import com.enonic.xp.resource.ResourceKey;
import com.enonic.xp.resource.ResourceProcessor;
import com.enonic.xp.resource.ResourceService;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.util.BinaryReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class ApplicationServiceTest
    extends AbstractNodeTest
{
    private static final String APP_DESCRIPTOR = "kind: \"Application\"\n";

    private static final String CMS_DESCRIPTOR = "kind: \"CMS\"";

    @TempDir
    public Path felixTempFolder;

    private ApplicationService applicationService;

    private ResourceService resourceService;

    private ApplicationDescriptorServiceImpl applicationDescriptorService;

    private ApplicationFactoryServiceImpl applicationFactoryService;

    private Felix felix;

    @BeforeEach
    void setUp()
        throws Exception
    {
        Path cacheDir = Files.createDirectory( this.felixTempFolder.resolve( "cache" ) ).toAbsolutePath();

        this.felix = createFelixInstance( cacheDir );
        this.felix.start();

        AppConfig appConfig = mock( AppConfig.class, invocation -> invocation.getMethod().getDefaultValue() );

        ApplicationRepoServiceImpl repoService = new ApplicationRepoServiceImpl( nodeService );
        deleteApplicationNodes( repoService );

        BundleContext bundleContext = felix.getBundleContext();

        final AppFilterServiceImpl appFilterService = new AppFilterServiceImpl( appConfig );
        this.applicationFactoryService = new ApplicationFactoryServiceImpl( bundleContext, nodeService, appFilterService );
        applicationFactoryService.activate();

        this.resourceService = new ResourceServiceImpl( applicationFactoryService );

        this.applicationDescriptorService =
            new ApplicationDescriptorServiceImpl( felix.getBundleContext(), resourceService, applicationFactoryService, repoService,
                                                  mock( DynamicSchemaAuditLogSupport.class ), mock( EventPublisher.class ) );

        ApplicationAuditLogSupportImpl applicationAuditLogSupport = new ApplicationAuditLogSupportImpl( mock( AuditLogService.class ) );
        applicationAuditLogSupport.activate( appConfig );

        this.applicationService = new ApplicationServiceImpl( bundleContext,
            new ApplicationRegistryImpl( bundleContext, new ApplicationListenerHub(), applicationFactoryService ), repoService,
            new EventPublisherImpl( Executors.newSingleThreadExecutor() ), appFilterService,
            applicationAuditLogSupport );
    }

    // the application nodes of the previous test: a codeless application or a modified schema left over takes force to install over
    static void deleteApplicationNodes( final ApplicationRepoServiceImpl repoService )
    {
        ApplicationHelper.runAsAdmin( () -> repoService.getApplications()
            .forEach( node -> repoService.deleteApplicationNode( ApplicationKey.from( node.name().toString() ) ) ) );
    }

    @AfterEach
    public final void destroy()
        throws Exception
    {
        this.felix.stop();
        this.felix.waitForStop( 10_000 );
    }

    @Test
    void testUpdate()
    {
        String applicationName = "appName";
        adminContext().callWith( () -> {
            Application application = applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createByteSource( "7.8.0" ) ).build() );
            assertEquals( "7.8.0", application.getVersion().toString() );

            appRepoContext().callWith( () -> {
                Node applicationNode = nodeService.getByPath(
                    NodePath.create( NodePath.ROOT ).addElement( applicationName ).build() );
                assertNotNull( applicationNode );
                assertEquals( "7.8.0", applicationNode.data().getString( "version" ) );
                return null;
            } );

            application = applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createByteSource( "7.8.1" ) ).build() );
            assertEquals( "7.8.1", application.getVersion().toString() );

            appRepoContext().callWith( () -> {
                Node applicationNode = nodeService.getByPath(
                    NodePath.create( NodePath.ROOT ).addElement( applicationName ).build() );
                assertNotNull( applicationNode );
                assertEquals( "7.8.1", applicationNode.data().getString( "version" ) );
                return null;
            } );
            return null;
        } );
    }

    @Test
    void installGlobalApplicationWithCmsDescriptorPersistsSchema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yml", APP_DESCRIPTOR, //
                "enonic.svg", "<svg>app</svg>", //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/mytype/mytype.yml", "kind: \"ContentType\"\nsuperType: \"base:structured\"\ntitle: \"My type\"", //
                "cms/content-types/mytype/mytype.svg", "<svg/>", //
                "cms/i18n/phrases/phrases_en.properties", "key=value", //
                "i18n/phrases_en.properties", "root=value", //
                "assets/app.js", "console.log()" ) ) ).build() );

            // the application descriptor is persisted on the application node (.yml normalized to .yaml), the icon is attached
            // to it under its file name; neither is a node of its own
            final Node applicationNode = appNode( "staticapp" );
            // completed with the version of the manifest
            assertEquals( "kind: \"Application\"\nname: \"staticapp\"\nversion: \"1.0.0\"\n",
                          applicationNode.data().getString( "descriptor" ) );
            assertEquals( BinaryReference.from( "enonic.svg" ), applicationNode.data().getBinaryReference( "icon" ) );
            // the schema is the shipped one: nothing changed through the schema API since the install
            assertEquals( 0, applicationNode.data().getLong( "schemaRevision" ) );
            assertNotNull( applicationNode.getAttachedBinaries().getByBinaryReference( BinaryReference.from( "enonic.svg" ) ) );
            assertNull( appChildNode( "staticapp", "enonic.yaml" ) );
            assertNull( appChildNode( "staticapp", "enonic.svg" ) );

            // and served from there, the bundle's copies are hidden
            final Resource appDescriptor = resourceService.getResource( ResourceKey.from( appKey, "/enonic.yaml" ) );
            assertEquals( "node", appDescriptor.getResolverName() );
            assertEquals( "kind: \"Application\"\nname: \"staticapp\"\nversion: \"1.0.0\"\n", appDescriptor.readString() );
            final Resource appIcon = resourceService.getResource( ResourceKey.from( appKey, "/enonic.svg" ) );
            assertEquals( "node", appIcon.getResolverName() );
            assertEquals( "<svg>app</svg>", appIcon.readString() );
            assertFalse( resourceService.getResource( ResourceKey.from( appKey, "/enonic.yml" ) ).exists() );

            // schema resources are persisted below the application node in the application repository
            assertEquals( "kind: \"CMS\"", schemaNode( "staticapp", "CMS" ).data().getString( "resource" ) );
            assertEquals( "kind: \"ContentType\"\nsuperType: \"base:structured\"\ntitle: \"My type\"",
                          schemaNode( "staticapp", "contenttype:mytype" ).data().getString( "resource" ) );
            assertEquals( "key=value", schemaNode( "staticapp", "phrases:phrases_en" ).data().getString( "resource" ) );
            // icons are attached to the node of their schema, named by their format
            final Node contentTypeNode = schemaNode( "staticapp", "contenttype:mytype" );
            assertEquals( BinaryReference.from( "icon.svg" ), contentTypeNode.data().getBinaryReference( "icon" ) );
            assertNotNull( contentTypeNode.getAttachedBinaries().getByBinaryReference( BinaryReference.from( "icon.svg" ) ) );
            // resources outside cms are not persisted
            assertNull( appChildNode( "staticapp", "i18n" ) );
            assertNull( appChildNode( "staticapp", "assets" ) );

            // descriptors are served from nodes (the bundle contained .yml, node is normalized to .yaml)
            final Resource contentType = resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.yaml" ) );
            assertTrue( contentType.exists() );
            assertEquals( "node", contentType.getResolverName() );
            assertEquals( "kind: \"ContentType\"\nsuperType: \"base:structured\"\ntitle: \"My type\"", contentType.readString() );

            final Resource cms = resourceService.getResource( ResourceKey.from( appKey, "/cms/cms.yaml" ) );
            assertEquals( "node", cms.getResolverName() );

            final Resource phrases = resourceService.getResource( ResourceKey.from( appKey, "/cms/i18n/phrases/phrases_en.properties" ) );
            assertEquals( "node", phrases.getResolverName() );
            assertEquals( "key=value", phrases.readString() );

            // the bundle's own schema descriptor is hidden
            assertFalse( resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.yml" ) ).exists() );

            // the icon is served from the node as well
            final Resource icon = resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.svg" ) );
            assertEquals( "node", icon.getResolverName() );
            assertEquals( "<svg/>", icon.readString() );

            // non-schema resources are still served from the bundle
            assertEquals( "bundle", resourceService.getResource( ResourceKey.from( appKey, "/assets/app.js" ) ).getResolverName() );
            assertEquals( "bundle",
                          resourceService.getResource( ResourceKey.from( appKey, "/i18n/phrases_en.properties" ) ).getResolverName() );

            assertTrue( resourceService.findFiles( appKey, "^/cms/.*\\.yaml$" )
                            .contains( ResourceKey.from( appKey, "/cms/content-types/mytype.yaml" ) ) );
            assertFalse( resourceService.findFiles( appKey, "^/cms/.*\\.yml$" )
                             .contains( ResourceKey.from( appKey, "/cms/content-types/mytype.yml" ) ) );
        } );

        // persisted schema is readable without any privileges (e.g. portal rendering)
        final Resource anonymous = ContextBuilder.from( ContextAccessor.current() )
            .authInfo( AuthenticationInfo.unAuthenticated() )
            .build()
            .callWith( () -> resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.yaml" ) ) );
        assertEquals( "node", anonymous.getResolverName() );
        assertTrue( anonymous.exists() );
    }

    @Test
    void installGlobalApplicationWithLegacyAppDescriptorPersistsEnonicNames()
    {
        final ApplicationKey appKey = ApplicationKey.from( "legacydescriptorapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "legacydescriptorapp", "1.0.0", Map.of( //
                "application.yml", "kind: \"Application\"\ndescription: \"Legacy\"\n", //
                "application.svg", "<svg>legacy</svg>", //
                "cms/cms.yaml", CMS_DESCRIPTOR ) ) ).build() );

            // the legacy application descriptor and icon of an older bundle are persisted under the new names only:
            // the icon binary is attached as enonic.svg, never as application.svg
            final Node legacyApplicationNode = appNode( "legacydescriptorapp" );
            assertEquals( "kind: \"Application\"\nname: \"legacydescriptorapp\"\nversion: \"1.0.0\"\ndescription: \"Legacy\"\n",
                          legacyApplicationNode.data().getString( "descriptor" ) );
            assertEquals( BinaryReference.from( "enonic.svg" ), legacyApplicationNode.data().getBinaryReference( "icon" ) );
            assertNotNull( legacyApplicationNode.getAttachedBinaries().getByBinaryReference( BinaryReference.from( "enonic.svg" ) ) );
            assertNull( legacyApplicationNode.getAttachedBinaries().getByBinaryReference( BinaryReference.from( "application.svg" ) ) );
            assertNull( appChildNode( "legacydescriptorapp", "enonic.yaml" ) );
            assertNull( appChildNode( "legacydescriptorapp", "enonic.svg" ) );
            assertNull( appChildNode( "legacydescriptorapp", "application.yml" ) );
            assertNull( appChildNode( "legacydescriptorapp", "application.svg" ) );

            // served from the nodes, the bundle's legacy copies are hidden
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/enonic.yaml" ) ).getResolverName() );
            final Resource legacyIcon = resourceService.getResource( ResourceKey.from( appKey, "/enonic.svg" ) );
            assertEquals( "node", legacyIcon.getResolverName() );
            assertEquals( "<svg>legacy</svg>", legacyIcon.readString() );
            assertFalse( resourceService.getResource( ResourceKey.from( appKey, "/application.yml" ) ).exists() );
            assertFalse( resourceService.getResource( ResourceKey.from( appKey, "/application.svg" ) ).exists() );

            final ApplicationDescriptor descriptor = applicationDescriptorService.get( appKey );
            assertEquals( "Legacy", descriptor.getDescription() );
            assertEquals( "<svg>legacy</svg>", new String( descriptor.getIcon().toByteArray(), StandardCharsets.UTF_8 ) );
        } );
    }

    @Test
    void reinstallApplicationWithCmsDescriptorResetsSchema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/mytype/mytype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"", //
                "cms/i18n/phrases/phrases_en.properties", "key=value" ) ) ).build() );

            final Node appNode = appNode( "staticapp" );
            assertNotNull( schemaNode( "staticapp", "contenttype:mytype" ) );

            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.1", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/newtype/newtype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) ).build() );

            assertEquals( appNode.id(), appNode( "staticapp" ).id() );
            assertNull( schemaNode( "staticapp", "contenttype:mytype" ) );
            assertNull( schemaNode( "staticapp", "phrases:phrases_en" ) );
            assertNotNull( schemaNode( "staticapp", "contenttype:newtype" ) );

            assertFalse( resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.yaml" ) ).exists() );
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/newtype.yaml" ) )
                .getResolverName() );
        } );
    }

    @Test
    void reinstallWithCodeAndCmsDescriptorReplacesSchema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/mytype/mytype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) ).build() );

            assertNotNull( schemaNode( "staticapp", "contenttype:mytype" ) );

            // the new version ships code as well as cms/cms.yaml: it still owns the schema, the persisted one is replaced
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.1", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/newtype/newtype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"", //
                "cms/parts/mypart/mypart.yaml", "kind: \"Part\"", //
                "cms/parts/mypart/mypart.js", "exports.get = function() {}" ) ) ).build() );

            assertNull( schemaNode( "staticapp", "contenttype:mytype" ) );
            assertNotNull( schemaNode( "staticapp", "CMS" ) );
            assertNotNull( schemaNode( "staticapp", "contenttype:newtype" ) );
            assertNotNull( schemaNode( "staticapp", "part:mypart" ) );
            assertNull( schemaNode( "staticapp", "parts/mypart/mypart.js" ) );

            assertFalse( resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.yaml" ) ).exists() );
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/newtype.yaml" ) )
                .getResolverName() );
            assertEquals( "node",
                          resourceService.getResource( ResourceKey.from( appKey, "/cms/parts/mypart.yaml" ) ).getResolverName() );
            assertEquals( "bundle",
                          resourceService.getResource( ResourceKey.from( appKey, "/cms/parts/mypart/mypart.js" ) ).getResolverName() );
        } );
    }

    @Test
    void reinstallWithoutCmsDescriptorRemovesSchema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/mytype/mytype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) ).build() );

            assertNotNull( schemaNode( "staticapp", "contenttype:mytype" ) );

            // the new version ships logic only (no cms/cms.yaml, hence no schema): the persisted schema is removed while the
            // descriptor is persisted as for any application; controllers, apis, assets and the like are served from the bundle as always
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.1", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "lib/util.js", "exports.util = function() {}", //
                "assets/app.js", "console.log()" ) ) ).build() );

            assertNotNull( appNode( "staticapp" ) );
            assertNull( appChildNode( "staticapp", "cms" ) );
            assertNotNull( appNode( "staticapp" ).data().getString( "descriptor" ) );
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/enonic.yaml" ) ).getResolverName() );

            assertFalse( resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.yaml" ) ).exists() );
            assertEquals( "bundle", resourceService.getResource( ResourceKey.from( appKey, "/lib/util.js" ) ).getResolverName() );
            assertEquals( "bundle", resourceService.getResource( ResourceKey.from( appKey, "/assets/app.js" ) ).getResolverName() );
        } );
    }

    @Test
    void applicationDescriptorIsReadFromPersistedSchema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yaml", "kind: \"Application\"\ndescription: \"Persisted\"\n", //
                "enonic.svg", "<svg>app</svg>", //
                "cms/cms.yaml", CMS_DESCRIPTOR ) ) ).build() );

            // the descriptor service picks the descriptor and icon up from the nodes persisted before the bundle is installed
            final ApplicationDescriptor descriptor = applicationDescriptorService.get( appKey );
            assertNotNull( descriptor );
            assertEquals( "Persisted", descriptor.getDescription() );
            assertNotNull( descriptor.getIcon() );
            assertEquals( "<svg>app</svg>", new String( descriptor.getIcon().toByteArray(), StandardCharsets.UTF_8 ) );

            // a new version replaces the persisted descriptor and the service follows
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.1", Map.of( //
                "enonic.yaml", "kind: \"Application\"\ndescription: \"Updated\"\n", //
                "cms/cms.yaml", CMS_DESCRIPTOR ) ) ).build() );

            final ApplicationDescriptor updated = applicationDescriptorService.get( appKey );
            assertEquals( "Updated", updated.getDescription() );
            assertNull( updated.getIcon() );

            // without cms/cms.yaml the schema is gone but the descriptor and icon are persisted all the same
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.2", Map.of( //
                "enonic.yaml", "kind: \"Application\"\ndescription: \"Bundled\"\n", //
                "enonic.svg", "<svg>bundled</svg>" ) ) ).build() );

            final ApplicationDescriptor bundled = applicationDescriptorService.get( appKey );
            assertEquals( "Bundled", bundled.getDescription() );
            assertEquals( "<svg>bundled</svg>", new String( bundled.getIcon().toByteArray(), StandardCharsets.UTF_8 ) );
            assertNull( appChildNode( "staticapp", "cms" ) );
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/enonic.svg" ) ).getResolverName() );

            applicationService.uninstallApplication( UninstallApplicationParams.create().key( appKey ).build() );
            assertNull( applicationDescriptorService.get( appKey ) );
        } );
    }

    @Test
    void createOrUpdateApplicationDescriptorOfInstalledApplication()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );

        adminContext().runWith( () -> {
            // a codeless application: the descriptor of an application installed from a bundle is never edited
            final Instant before = Instant.now();
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createCodelessAppSource( Map.of( //
                "enonic.yaml", "kind: \"Application\"\nname: \"staticapp\"\nversion: \"1.0.0\"\nminSystemVersion: \"8.0.0\"\n"
                    + "title: \"Shipped\"\ndescription: \"Persisted\"\n", //
                "enonic.svg", "<svg>app</svg>" ) ) ).build() );

            assertEquals( 0, schemaRevision( "staticapp" ) );
            final Instant installed = applicationService.getInstalledApplication( appKey ).getModifiedTime();
            assertThat( installed ).isAfterOrEqualTo( before );
            assertEquals( installed, applicationService.getInstalledApplication( appKey ).getInstalledTime() );

            // the title alone is changed, the description and icon stay
            final ApplicationDescriptor edited = applicationDescriptorService.createOrUpdate(
                CreateOrUpdateApplicationDescriptorParams.create().key( appKey ).editor( edit -> edit.title = "Edited" ).build() );
            assertEquals( "Edited", edited.getTitle() );
            assertEquals( "Persisted", edited.getDescription() );
            assertEquals( "<svg>app</svg>", new String( edited.getIcon().toByteArray(), StandardCharsets.UTF_8 ) );
            // a change of the application since its install: what the clients are told through the modification time
            assertEquals( 1, schemaRevision( "staticapp" ) );
            final Instant titleEdited = applicationService.getInstalledApplication( appKey ).getModifiedTime();
            assertThat( titleEdited ).isAfterOrEqualTo( installed );
            // the install time stays through every edit
            assertEquals( installed, applicationService.getInstalledApplication( appKey ).getInstalledTime() );

            // visible at once through the service and the resources
            assertEquals( "Edited", applicationDescriptorService.get( appKey ).getTitle() );
            assertTrue( resourceService.getResource( ResourceKey.from( appKey, "/enonic.yaml" ) ).readString().contains( "Edited" ) );
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/enonic.svg" ) ).getResolverName() );

            // the icon is replaced by a png, served at enonic.png from now on
            applicationDescriptorService.createOrUpdate( CreateOrUpdateApplicationDescriptorParams.create()
                                                             .key( appKey )
                                                             .editor( edit -> edit.icon =
                                                                 Icon.from( new byte[]{1, 2, 3}, "image/png", Instant.now() ) )
                                                             .build() );
            assertEquals( "image/png", applicationDescriptorService.get( appKey ).getIcon().getMimeType() );
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/enonic.png" ) ).getResolverName() );
            assertFalse( resourceService.getResource( ResourceKey.from( appKey, "/enonic.svg" ) ).exists() );
            assertEquals( BinaryReference.from( "enonic.png" ), appNode( "staticapp" ).data().getBinaryReference( "icon" ) );
            assertEquals( 2, schemaRevision( "staticapp" ) );
            final Instant iconReplaced = applicationService.getInstalledApplication( appKey ).getModifiedTime();
            assertThat( iconReplaced ).isAfterOrEqualTo( titleEdited );

            // the icon is removed
            applicationDescriptorService.createOrUpdate(
                CreateOrUpdateApplicationDescriptorParams.create().key( appKey ).editor( edit -> edit.icon = null ).build() );
            assertNull( applicationDescriptorService.get( appKey ).getIcon() );
            assertFalse( resourceService.getResource( ResourceKey.from( appKey, "/enonic.png" ) ).exists() );
            assertNull( appNode( "staticapp" ).data().getBinaryReference( "icon" ) );
            assertEquals( 3, schemaRevision( "staticapp" ) );
            final Instant iconRemoved = applicationService.getInstalledApplication( appKey ).getModifiedTime();
            assertThat( iconRemoved ).isAfterOrEqualTo( iconReplaced );
            assertEquals( installed, applicationService.getInstalledApplication( appKey ).getInstalledTime() );

            // a new version of the bundle persists its own descriptor over the edited one: the edits of the codeless application
            // are lost, which takes force
            final Instant beforeReinstall = Instant.now();
            final ByteSource newVersion = createAppSource( "staticapp", "1.0.1", Map.of( //
                "enonic.yaml", "kind: \"Application\"\ntitle: \"Shipped again\"\n", //
                "enonic.svg", "<svg>again</svg>" ) );
            assertThatThrownBy( () -> applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( newVersion ).build() ) )
                .isInstanceOf( ApplicationConflictException.class );
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( newVersion ).force( true ).build() );
            assertEquals( "Shipped again", applicationDescriptorService.get( appKey ).getTitle() );
            assertEquals( "<svg>again</svg>",
                          new String( applicationDescriptorService.get( appKey ).getIcon().toByteArray(), StandardCharsets.UTF_8 ) );
            // as shipped again: nothing changed since, the modification time is the one of the new install
            assertEquals( 0, schemaRevision( "staticapp" ) );
            final Application reinstalled = applicationService.getInstalledApplication( appKey );
            assertThat( reinstalled.getInstalledTime() ).isAfterOrEqualTo( beforeReinstall );
            assertEquals( reinstalled.getInstalledTime(), reinstalled.getModifiedTime() );
        } );
    }

    // how many times the application was changed through the descriptor and schema APIs since its install or creation
    private long schemaRevision( final String appName )
    {
        return appNode( appName ).data().getLong( "schemaRevision" );
    }

    // the descriptor and icon live on the application node: a write of either moves its version, what every value cached from
    // them on any node of the cluster is checked against on every read, no event needed
    @Test
    void editedApplicationDescriptorAndIconReachTheCacheOfAnotherNode()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createCodelessAppSource( Map.of( //
                "enonic.yaml", "kind: \"Application\"\nname: \"staticapp\"\nversion: \"1.0.0\"\nminSystemVersion: \"8.0.0\"\n"
                    + "title: \"Shipped\"\n", //
                "enonic.svg", "<svg>app</svg>" ) ) ).build() );

            final ResourceService otherNode = new ResourceServiceImpl( applicationFactoryService );
            final ApplicationDescriptorServiceImpl otherNodeDescriptors =
                new ApplicationDescriptorServiceImpl( felix.getBundleContext(), otherNode, applicationFactoryService, new ApplicationRepoServiceImpl( nodeService ),
                                                      mock( DynamicSchemaAuditLogSupport.class ), mock( EventPublisher.class ) );
            assertTrue( processed( otherNode, appKey, "/enonic.yaml" ).contains( "Shipped" ) );
            assertEquals( "<svg>app</svg>", processed( otherNode, appKey, "/enonic.svg" ) );
            assertEquals( "<svg>app</svg>", processed( otherNode, appKey, "/enonic.svg" ) );
            assertEquals( "Shipped", otherNodeDescriptors.get( appKey ).getTitle() );
            assertEquals( "<svg>app</svg>", new String( otherNodeDescriptors.get( appKey ).getIcon().toByteArray(), StandardCharsets.UTF_8 ) );

            applicationDescriptorService.createOrUpdate(
                CreateOrUpdateApplicationDescriptorParams.create().key( appKey ).editor( edit -> edit.title = "Edited" ).build() );
            assertTrue( processed( otherNode, appKey, "/enonic.yaml" ).contains( "Edited" ) );
            assertEquals( "Edited", otherNodeDescriptors.get( appKey ).getTitle() );

            applicationDescriptorService.createOrUpdate( CreateOrUpdateApplicationDescriptorParams.create()
                                                             .key( appKey )
                                                             .editor( edit -> edit.icon = Icon.from( "<svg>edited</svg>".getBytes(
                                                                 StandardCharsets.UTF_8 ), "image/svg+xml", Instant.now() ) )
                                                             .build() );
            assertEquals( "<svg>edited</svg>", processed( otherNode, appKey, "/enonic.svg" ) );
            assertEquals( "<svg>edited</svg>",
                          new String( otherNodeDescriptors.get( appKey ).getIcon().toByteArray(), StandardCharsets.UTF_8 ) );

            applicationDescriptorService.createOrUpdate(
                CreateOrUpdateApplicationDescriptorParams.create().key( appKey ).editor( edit -> edit.icon = null ).build() );
            assertNull( processed( otherNode, appKey, "/enonic.svg" ) );
            assertNull( otherNodeDescriptors.get( appKey ).getIcon() );
        } );
    }

    // every edit starts from the descriptor as last written, whichever node of the cluster wrote it: the cached base of an
    // instance is checked against the version of the application node, no event needed
    @Test
    void sequentialEditsThroughDifferentInstancesStartFromTheLatestDescriptor()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createCodelessAppSource( Map.of(
                "enonic.yaml", "kind: \"Application\"\nname: \"staticapp\"\nversion: \"1.0.0\"\nminSystemVersion: \"8.0.0\"\n"
                    + "title: \"Shipped\"\n" ) ) ).build() );

            final ApplicationDescriptorServiceImpl otherNodeDescriptors =
                new ApplicationDescriptorServiceImpl( felix.getBundleContext(), new ResourceServiceImpl( applicationFactoryService ), applicationFactoryService,
                                                      new ApplicationRepoServiceImpl( nodeService ), mock( DynamicSchemaAuditLogSupport.class ),
                                                      mock( EventPublisher.class ) );
            // both instances hold the shipped descriptor in their cache
            assertEquals( "Shipped", applicationDescriptorService.get( appKey ).getTitle() );
            assertEquals( "Shipped", otherNodeDescriptors.get( appKey ).getTitle() );

            applicationDescriptorService.createOrUpdate(
                CreateOrUpdateApplicationDescriptorParams.create().key( appKey ).editor( edit -> edit.title = "Renamed" ).build() );

            final ApplicationDescriptor second = otherNodeDescriptors.createOrUpdate(
                CreateOrUpdateApplicationDescriptorParams.create().key( appKey ).editor( edit -> {
                    assertEquals( "Renamed", edit.title );
                    edit.description = "Described";
                } ).build() );
            assertEquals( "Renamed", second.getTitle() );
            assertEquals( "Described", second.getDescription() );

            final ApplicationDescriptor third = applicationDescriptorService.createOrUpdate(
                CreateOrUpdateApplicationDescriptorParams.create().key( appKey ).editor( edit -> {
                    assertEquals( "Renamed", edit.title );
                    assertEquals( "Described", edit.description );
                    edit.vendorName = "Enonic";
                } ).build() );
            assertEquals( "Renamed", third.getTitle() );
            assertEquals( "Described", third.getDescription() );
            assertEquals( "Enonic", third.getVendorName() );
            assertEquals( "Enonic", otherNodeDescriptors.get( appKey ).getVendorName() );
        } );
    }

    // the content of the resource as the service caches it, null when the resource does not exist
    private static String processed( final ResourceService resourceService, final ApplicationKey appKey, final String path )
    {
        return resourceService.processResource( new ResourceProcessor.Builder<String, String>().key( path )
                                                    .segment( "test" )
                                                    .keyTranslator( p -> ResourceKey.from( appKey, p ) )
                                                    .processor( resource -> resource.exists() ? resource.readString() : null )
                                                    .build() );
    }

    // a jar without a manifest is a codeless application: it lives as nodes, never as a bundle, like one created through the
    // descriptor service; a bundle installed over it replaces the nodes, the codeless jar installed over a bundle uninstalls it
    @Test
    void installCodelessApplication()
    {
        final ApplicationKey appKey = ApplicationKey.from( "codelessapp" );
        final ByteSource codeless = createCodelessAppSource( Map.of( //
            "enonic.yaml", "kind: \"Application\"\nname: \"codelessapp\"\nversion: \"1.0.0-SNAPSHOT\"\nminSystemVersion: \"8.0.0\"\n"
                + "title: \"Codeless\"\n", //
            "enonic.svg", "<svg>codeless</svg>", //
            "cms/cms.yaml", "kind: \"CMS\"", //
            "cms/content-types/mytype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"\ntitle: \"My type\"\n" ) );

        adminContext().runWith( () -> {
            final Application installed = applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( codeless ).build() );
            assertNull( installed.getClassLoader() );
            assertTrue( installed.isStarted() );
            assertEquals( "1.0.0.SNAPSHOT", installed.getVersion().toString() );
            assertEquals( "1.0.0-SNAPSHOT", applicationDescriptorService.get( appKey ).getVersion() );
            assertNull( appNode( "codelessapp" ).data().getBinaryReference( "applicationFile" ) );
            assertNotNull( appChildNode( "codelessapp", "cms" ) );
            assertEquals( "Codeless", applicationDescriptorService.get( appKey ).getTitle() );
            assertEquals( "<svg>codeless</svg>",
                          new String( applicationDescriptorService.get( appKey ).getIcon().toByteArray(), StandardCharsets.UTF_8 ) );
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.yaml" ) ).getResolverName() );
            assertTrue( applicationService.list().getApplicationKeys().contains( appKey ) );
            assertThatThrownBy( () -> applicationService.startApplication( appKey ) ).isInstanceOf( IllegalArgumentException.class );
            assertThatThrownBy( () -> applicationService.stopApplication( appKey ) ).isInstanceOf( IllegalArgumentException.class );

            // the descriptor of a codeless application is edited through the service
            applicationDescriptorService.createOrUpdate(
                CreateOrUpdateApplicationDescriptorParams.create().key( appKey ).editor( edit -> edit.title = "Edited" ).build() );
            assertEquals( "Edited", applicationDescriptorService.get( appKey ).getTitle() );

            // a bundle installed over it replaces the nodes and brings code, which takes force: no codeless application any more,
            // its descriptor is the build's
            final ByteSource bundle = createAppSource( "codelessapp", "1.0.1", Map.of( //
                "enonic.yaml", "kind: \"Application\"\ntitle: \"Shipped\"\n", //
                "lib/util.js", "exports.util = function() {}" ) );
            assertThatThrownBy( () -> applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( bundle ).build() ) )
                .isInstanceOf( ApplicationConflictException.class )
                .hasMessage( "Cannot install over codeless application codelessapp without force: its descriptor and schema are replaced" );
            assertNull( applicationService.getInstalledApplication( appKey ).getClassLoader() );
            assertEquals( "Edited", applicationDescriptorService.get( appKey ).getTitle() );

            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( bundle ).force( true ).build() );
            assertNotNull( applicationService.getInstalledApplication( appKey ).getClassLoader() );
            assertNotNull( appNode( "codelessapp" ).data().getBinaryReference( "applicationFile" ) );
            assertNull( appChildNode( "codelessapp", "cms" ) );
            assertEquals( "Shipped", applicationDescriptorService.get( appKey ).getTitle() );
            assertThatThrownBy( () -> applicationDescriptorService.createOrUpdate(
                CreateOrUpdateApplicationDescriptorParams.create().key( appKey ).editor( edit -> edit.title = "Hijacked" ).build() ) )
                .isInstanceOf( IllegalArgumentException.class );

            // the schema of the bundle application modified after the install: installing over it takes force as well
            markSchemaChanged( "codelessapp" );
            assertThatThrownBy( () -> applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( codeless ).build() ) )
                .isInstanceOf( ApplicationConflictException.class )
                .hasMessage( "Cannot install over application codelessapp without force: its schema was modified after it was installed, " +
                                 "the modifications are lost" );
            assertNotNull( applicationService.getInstalledApplication( appKey ).getClassLoader() );

            // forced, the codeless jar replaces the bundle: uninstalled, the nodes are the codeless application again
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( codeless ).force( true ).build() );
            assertNull( applicationService.getInstalledApplication( appKey ).getClassLoader() );
            assertNull( appNode( "codelessapp" ).data().getBinaryReference( "applicationFile" ) );
            assertNotNull( appChildNode( "codelessapp", "cms" ) );
            assertEquals( "Codeless", applicationDescriptorService.get( appKey ).getTitle() );

            // the schema as the bundle shipped it: the bundle is installed over without force
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( bundle ).force( true ).build() );
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( bundle ).build() );
            assertNotNull( applicationService.getInstalledApplication( appKey ).getClassLoader() );

            // a codeless jar is never a local application
            assertThatThrownBy( () -> applicationService.installLocalApplication( codeless ) )
                .isInstanceOf( ApplicationBundleException.class )
                .hasMessageContaining( "locally" );

            // a codeless application is uninstalled with force only: its nodes are all it has
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( codeless ).force( true ).build() );
            assertThatThrownBy( () -> applicationService.uninstallApplication( UninstallApplicationParams.create().key( appKey ).build() ) )
                .isInstanceOf( ApplicationConflictException.class )
                .hasMessage( "Cannot uninstall codeless application codelessapp without force: its descriptor and schema are removed along with it" );
            assertNotNull( appNode( "codelessapp" ) );
            applicationService.uninstallApplication( UninstallApplicationParams.create().key( appKey ).force( true ).build() );
            assertNull( appNode( "codelessapp" ) );
        } );
    }

    // a modification of the schema through the schema service, as the application node counts it
    private void markSchemaChanged( final String appName )
    {
        appRepoContext().runWith( () -> nodeService.update( UpdateNodeParams.create()
                                                                .path( NodePath.create( NodePath.ROOT ).addElement( appName ).build() )
                                                                .editor( node -> node.data.setLong( "schemaRevision", 1L ) )
                                                                .refresh( RefreshMode.ALL )
                                                                .build() ) );
    }

    @Test
    void createOrUpdateApplicationDescriptorWithoutBundle()
    {
        final ApplicationKey appKey = ApplicationKey.from( "nodeonlyapp" );

        // the application node and its descriptor are created, nothing is installed
        final ApplicationDescriptor created = adminContext().callWith( () -> applicationDescriptorService.createOrUpdate(
            CreateOrUpdateApplicationDescriptorParams.create().key( appKey ).editor( edit -> {
                edit.title = "Node only";
                edit.icon = Icon.from( "<svg>node</svg>".getBytes( StandardCharsets.UTF_8 ), "image/svg+xml", Instant.now() );
            } ).build() ) );

        assertEquals( "Node only", created.getTitle() );
        assertNotNull( appNode( "nodeonlyapp" ) );
        assertNull( appChildNode( "nodeonlyapp", "cms" ) );
        final Node descriptorNode = appNode( "nodeonlyapp" );
        assertEquals( "kind: \"Application\"\nname: \"nodeonlyapp\"\ntitle: \"Node only\"\n", descriptorNode.data().getString( "descriptor" ) );
        assertEquals( BinaryReference.from( "enonic.svg" ), descriptorNode.data().getBinaryReference( "icon" ) );
        assertNotNull( descriptorNode.getAttachedBinaries().getByBinaryReference( BinaryReference.from( "enonic.svg" ) ) );
        // the descriptor and icon written on creation are the application as created, not a change of it
        assertEquals( 0, schemaRevision( "nodeonlyapp" ) );

        assertEquals( "Node only", applicationDescriptorService.get( appKey ).getTitle() );
        assertEquals( "<svg>node</svg>", new String( applicationDescriptorService.get( appKey ).getIcon().toByteArray(), StandardCharsets.UTF_8 ) );

        // without a bundle the application is a codeless application: listed, always started, nothing to start or stop
        final Application nodeOnly = applicationService.get( appKey );
        assertNotNull( nodeOnly );
        assertTrue( nodeOnly.isStarted() );
        assertNull( nodeOnly.getClassLoader() );
        assertTrue( applicationService.list().getApplicationKeys().contains( appKey ) );
        assertThatThrownBy( () -> applicationService.startApplication( appKey ) ).isInstanceOf( IllegalArgumentException.class );
        assertThatThrownBy( () -> applicationService.stopApplication( appKey ) ).isInstanceOf( IllegalArgumentException.class );

        // its persisted descriptor is served like the resources of any other application
        assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/enonic.yaml" ) ).getResolverName() );

        // the stored applications are installed on startup: a node without a bundle has nothing to install, and stays listed
        adminContext().runWith( () -> applicationService.installAllStoredApplications() );
        assertNotNull( applicationService.get( appKey ) );

        // the descriptor is updated in place
        adminContext().runWith( () -> applicationDescriptorService.createOrUpdate(
            CreateOrUpdateApplicationDescriptorParams.create().key( appKey ).editor( edit -> edit.vendorName = "Enonic" ).build() ) );
        assertEquals( "Node only", applicationDescriptorService.get( appKey ).getTitle() );
        assertEquals( "Enonic", applicationDescriptorService.get( appKey ).getVendorName() );
        assertEquals( 1, schemaRevision( "nodeonlyapp" ) );

        // writing takes the admin role
        assertThatThrownBy( () -> applicationDescriptorService.createOrUpdate(
            CreateOrUpdateApplicationDescriptorParams.create().key( appKey ).editor( edit -> edit.title = "Denied" ).build() ) )
            .isInstanceOf( ForbiddenAccessException.class );
    }

    @Test
    void reinstallWithWrongKindKeepsInstalledSchema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "wrongkindapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "wrongkindapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/mytype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) ).build() );

            // cms/style/style.yaml is reserved for the Style descriptor: the whole new version is rejected
            assertThatThrownBy( () -> applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "wrongkindapp", "1.0.1", Map.of( //
                                        "enonic.yaml", APP_DESCRIPTOR, //
                                        "cms/cms.yaml", CMS_DESCRIPTOR, //
                                        "cms/style/style.yaml", CMS_DESCRIPTOR, //
                                        "cms/content-types/newtype.yaml",
                                        "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) ).build() ) )
                .isInstanceOf( ApplicationInstallException.class )
                .hasMessageContaining( "cms/style/style.yaml: invalid kind \"CMS\", expected \"Style\"" );

            // nothing of the rejected version is persisted, the installed version and its schema are untouched
            assertEquals( "1.0.0", applicationService.getInstalledApplication( appKey ).getVersion().toString() );
            assertNotNull( schemaNode( "wrongkindapp", "contenttype:mytype" ) );
            assertNull( schemaNode( "wrongkindapp", "contenttype:newtype" ) );
            assertNull( schemaNode( "wrongkindapp", "Style" ) );
        } );
    }

    @Test
    void reinstallWithInvalidSchemaNameKeepsInstalledSchema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "brokenschemaapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "brokenschemaapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/mytype/mytype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) ).build() );

            assertNotNull( schemaNode( "brokenschemaapp", "contenttype:mytype" ) );

            // "my?type" passes the schema resource pattern but is not a valid schema name: the new version is rejected before
            // anything is written, the installed version and its schema are untouched
            assertThatThrownBy( () -> applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "brokenschemaapp", "1.0.1", Map.of( //
                                        "enonic.yaml", APP_DESCRIPTOR, //
                                        "cms/cms.yaml", CMS_DESCRIPTOR, //
                                        "cms/content-types/my?type/my?type.yaml",
                                        "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) ).build() ) )
                .isInstanceOf( ApplicationInstallException.class )
                .hasMessageContaining( "cms/content-types/my?type.yaml: " );

            assertEquals( "1.0.0", applicationService.getInstalledApplication( appKey ).getVersion().toString() );
            assertNotNull( schemaNode( "brokenschemaapp", "contenttype:mytype" ) );

            // a fixed version replaces the schema
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "brokenschemaapp", "1.0.2", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/newtype/newtype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) ).build() );

            assertNull( schemaNode( "brokenschemaapp", "contenttype:mytype" ) );
            assertNotNull( schemaNode( "brokenschemaapp", "contenttype:newtype" ) );
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/newtype.yaml" ) )
                .getResolverName() );
        } );
    }

    @Test
    void installGlobalApplicationWithCodeAndCmsDescriptorPersistsSchema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "schemabundleapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "schemabundleapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/mytype/mytype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"", //
                "cms/parts/mypart/mypart.yaml", "kind: \"Part\"", //
                "cms/parts/mypart/mypart.js", "exports.get = function() {}" ) ) ).build() );

            assertNotNull( appNode( "schemabundleapp" ) );
            assertNotNull( schemaNode( "schemabundleapp", "CMS" ) );
            assertNotNull( schemaNode( "schemabundleapp", "contenttype:mytype" ) );
            assertNotNull( schemaNode( "schemabundleapp", "part:mypart" ) );
            // controllers are not schema resources
            assertNull( schemaNode( "schemabundleapp", "parts/mypart/mypart.js" ) );

            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/cms/cms.yaml" ) ).getResolverName() );
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.yaml" ) )
                .getResolverName() );
            assertEquals( "node",
                          resourceService.getResource( ResourceKey.from( appKey, "/cms/parts/mypart.yaml" ) ).getResolverName() );
            assertEquals( "bundle",
                          resourceService.getResource( ResourceKey.from( appKey, "/cms/parts/mypart/mypart.js" ) ).getResolverName() );
        } );
    }

    @Test
    void uninstallApplicationRemovesPersistedSchema()
    {
        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/mytype/mytype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) ).build() );

            assertNotNull( schemaNode( "staticapp", "contenttype:mytype" ) );

            applicationService.uninstallApplication( UninstallApplicationParams.create().key( ApplicationKey.from( "staticapp" ) ).build() );

            assertNull( appNode( "staticapp" ) );
            assertNull( schemaNode( "staticapp", "contenttype:mytype" ) );
        } );
    }

    @Test
    void installGlobalApplicationWithoutCmsDescriptorDoesNotPersistSchema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "bundleapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "bundleapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/content-types/mytype/mytype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) ).build() );

            assertNotNull( appNode( "bundleapp" ) );
            assertNull( appChildNode( "bundleapp", "cms" ) );
            // the descriptor is persisted for every application
            assertEquals( "kind: \"Application\"\nname: \"bundleapp\"\nversion: \"1.0.0\"\n",
                          appNode( "bundleapp" ).data().getString( "descriptor" ) );
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/enonic.yaml" ) ).getResolverName() );
            assertEquals( "kind: \"Application\"\nname: \"bundleapp\"\nversion: \"1.0.0\"\n",
                          resourceService.getResource( ResourceKey.from( appKey, "/enonic.yaml" ) ).readString() );

            // without cms/cms.yaml the application owns no schema: what the bundle ships below cms/ is not served either
            assertFalse( resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype/mytype.yaml" ) ).exists() );
            assertFalse( resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.yaml" ) ).exists() );
        } );
    }

    @Test
    void localApplicationWithCmsDescriptorOverridesPersistedSchema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "overriddenapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "overriddenapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/mytype/mytype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) ).build() );

            assertNotNull( schemaNode( "overriddenapp", "contenttype:mytype" ) );
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.yaml" ) )
                .getResolverName() );

            // a local build of the same application, shipping its own schema, is deployed on top of the global one
            applicationService.installLocalApplication( createAppSource( "overriddenapp", "1.0.1-SNAPSHOT", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/othertype/othertype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) );

            assertTrue( applicationService.isLocalApplication( appKey ) );

            // the persisted schema is untouched...
            assertNotNull( schemaNode( "overriddenapp", "contenttype:mytype" ) );
            // ...but ignored: the local bundle is the only schema source
            assertEquals( "bundle", resourceService.getResource( ResourceKey.from( appKey, "/cms/cms.yaml" ) ).getResolverName() );
            assertEquals( "bundle", resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/othertype/othertype.yaml" ) )
                .getResolverName() );
            assertFalse( resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.yaml" ) ).exists() );

            // removing the local application brings the stored one, and its persisted schema, back
            applicationService.uninstallLocalApplication( appKey );

            assertFalse( applicationService.isLocalApplication( appKey ) );
            assertEquals( "node", resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype.yaml" ) )
                .getResolverName() );
            assertFalse(
                resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/othertype/othertype.yaml" ) ).exists() );
        } );
    }

    @Test
    void installLocalApplicationWithCmsDescriptorDoesNotPersistSchema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "localbundleapp" );

        adminContext().runWith( () -> {
            applicationService.installLocalApplication( createAppSource( "localbundleapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", CMS_DESCRIPTOR, //
                "cms/content-types/mytype/mytype.yaml", "kind: \"ContentType\"\nsuperType: \"base:structured\"" ) ) );

            // local applications are never stored: no application node, no persisted schema
            assertNull( appNode( "localbundleapp" ) );

            assertEquals( "bundle", resourceService.getResource( ResourceKey.from( appKey, "/cms/cms.yaml" ) ).getResolverName() );
            assertEquals( "bundle", resourceService.getResource( ResourceKey.from( appKey, "/cms/content-types/mytype/mytype.yaml" ) )
                .getResolverName() );
        } );
    }

    private Node appNode( final String appName )
    {
        return appRepoContext().callWith(
            () -> nodeService.getByPath( NodePath.create( NodePath.ROOT ).addElement( appName ).build() ) );
    }

    private Node appChildNode( final String appName, final String childName )
    {
        return appRepoContext().callWith( () -> nodeService.getByPath(
            NodePath.create( NodePath.ROOT ).addElement( appName ).addElement( childName ).build() ) );
    }

    // a schema node below cms, named by its kind and name
    private Node schemaNode( final String appName, final String nodeName )
    {
        return appRepoContext().callWith( () -> nodeService.getByPath( new NodePath( "/" + appName + "/cms/" + nodeName ) ) );
    }

    private Felix createFelixInstance( final Path cacheDir )
    {
        Map<String, Object> config = new HashMap<>();
        config.put( Constants.FRAMEWORK_STORAGE, cacheDir.toString() );
        config.put( Constants.FRAMEWORK_STORAGE_CLEAN, Constants.FRAMEWORK_STORAGE_CLEAN_ONFIRSTINIT );

        return new Felix( config );
    }

    private Context adminContext()
    {
        return ContextBuilder.from( ContextAccessor.current() )
            .authInfo( AuthenticationInfo.create().principals( RoleKeys.ADMIN ).user( User.anonymous() ).build() )
            .build();
    }

    // the application repository is readable by admins only
    private Context appRepoContext()
    {
        return ContextBuilder.create()
            .branch( ApplicationRepoConstants.APP_REPO_BRANCH )
            .repositoryId( ApplicationRepoConstants.APP_REPO_ID )
            .authInfo( AuthenticationInfo.create().principals( RoleKeys.ADMIN ).user( User.anonymous() ).build() )
            .build();
    }

    private ByteSource createByteSource( String appVersion )
        throws IOException
    {
        return ByteSource.wrap( ByteStreams.toByteArray( TinyBundles.bundle()
                                                             .setHeader( Constants.BUNDLE_SYMBOLICNAME, "appName" )
                                                             .setHeader( Constants.BUNDLE_VERSION, appVersion )
                                                             .setHeader( "X-Bundle-Type", "application" )
                                                             .addResource( "cms/site.yml", getClass().getResource( "/myapp/cms/site.yml" ) )
                                                             .build() ) );
    }

    private static ByteSource createCodelessAppSource( final Map<String, String> resources )
    {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream( out ))
        {
            for ( final Map.Entry<String, String> entry : resources.entrySet() )
            {
                zip.putNextEntry( new ZipEntry( entry.getKey() ) );
                zip.write( entry.getValue().getBytes( StandardCharsets.UTF_8 ) );
                zip.closeEntry();
            }
        }
        catch ( IOException e )
        {
            throw new IllegalStateException( e );
        }
        return ByteSource.wrap( out.toByteArray() );
    }

    private static ByteSource createAppSource( final String name, final String version, final Map<String, String> resources )
    {
        final Manifest manifest = new Manifest();
        manifest.getMainAttributes().put( Attributes.Name.MANIFEST_VERSION, "1.0" );
        manifest.getMainAttributes().putValue( Constants.BUNDLE_SYMBOLICNAME, name );
        manifest.getMainAttributes().putValue( Constants.BUNDLE_VERSION, version );
        manifest.getMainAttributes().putValue( "X-Bundle-Type", "application" );

        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream( out, manifest ))
        {
            for ( final Map.Entry<String, String> entry : resources.entrySet() )
            {
                jar.putNextEntry( new JarEntry( entry.getKey() ) );
                jar.write( entry.getValue().getBytes( StandardCharsets.UTF_8 ) );
                jar.closeEntry();
            }
        }
        catch ( IOException e )
        {
            throw new IllegalStateException( e );
        }
        return ByteSource.wrap( out.toByteArray() );
    }
}