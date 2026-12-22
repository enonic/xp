package com.enonic.xp.core.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.StreamSupport;

import org.apache.felix.framework.Felix;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Constants;

import com.google.common.io.ByteSource;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationConflictException;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.app.ApplicationService;
import com.enonic.xp.app.InstallGlobalApplicationParams;
import com.enonic.xp.app.UninstallApplicationParams;
import com.enonic.xp.audit.AuditLogService;
import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.core.AbstractNodeTest;
import com.enonic.xp.core.impl.app.AppConfig;
import com.enonic.xp.core.impl.app.AppFilterServiceImpl;
import com.enonic.xp.core.impl.app.ApplicationAuditLogSupportImpl;
import com.enonic.xp.core.impl.app.ApplicationBundleException;
import com.enonic.xp.core.impl.app.ApplicationFactoryServiceImpl;
import com.enonic.xp.core.impl.app.ApplicationHelper;
import com.enonic.xp.core.impl.app.ApplicationListenerHub;
import com.enonic.xp.core.impl.app.ApplicationRegistryImpl;
import com.enonic.xp.core.impl.app.ApplicationRepoServiceImpl;
import com.enonic.xp.core.impl.app.ApplicationServiceImpl;
import com.enonic.xp.core.impl.app.DynamicSchemaAuditLogSupportImpl;
import com.enonic.xp.core.impl.app.DynamicSchemaServiceImpl;
import com.enonic.xp.core.impl.app.SchemaConfig;
import com.enonic.xp.core.impl.app.resource.ResourceServiceImpl;
import com.enonic.xp.core.impl.content.schema.CmsFormFragmentServiceImpl;
import com.enonic.xp.core.impl.content.schema.ContentTypeServiceImpl;
import com.enonic.xp.core.impl.event.EventPublisherImpl;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.event.EventPublisher;
import com.enonic.xp.form.FormItem;
import com.enonic.xp.resource.CreateOrUpdateContentSchemaParams;
import com.enonic.xp.resource.DynamicSchemaResult;
import com.enonic.xp.resource.DynamicSchemaService;
import com.enonic.xp.resource.GetDynamicPhrasesParams;
import com.enonic.xp.resource.ResourceService;
import com.enonic.xp.schema.content.ContentType;
import com.enonic.xp.schema.content.ContentTypeName;
import com.enonic.xp.schema.content.GetContentTypeParams;
import com.enonic.xp.schema.content.ContentTypeService;
import com.enonic.xp.schema.content.ContentTypes;
import com.enonic.xp.schema.formfragment.FormFragmentName;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.User;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.server.RunMode;
import com.enonic.xp.server.RunModeSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Verifies that schema services see the schemas of an application shipping {@code cms/cms.yaml}, which are served from nodes.
 */
class PersistedSchemaLookupTest
    extends AbstractNodeTest
{
    private static final String APP_DESCRIPTOR = "kind: \"Application\"\n";

    private static final String CONTENT_TYPE = "kind: \"ContentType\"\nsuperType: \"base:structured\"\ntitle:\n  text: \"My type\"\n";

    private static final String PART = "kind: \"Part\"\ntitle: \"MyPart\"\nform: [ ]\n";

    private static final String INVALID_CONTENT_TYPE = "kind: \"ContentType\"\ndisplayName: \"Unknown property\"\n";

    private static final String CONTENT_TYPE_WITH_FRAGMENT =
        "kind: \"ContentType\"\nsuperType: \"base:structured\"\ntitle:\n  text: \"With fragment\"\nform:\n  - include: \"address\"\n";

    private static final String FRAGMENT_V1 = "kind: \"FormFragment\"\ntitle: \"Address\"\nform:\n  - type: \"TextLine\"\n    name: \"street\"\n    label: \"Street\"\n";

    private static final String FRAGMENT_V2 =
        "kind: \"FormFragment\"\ntitle: \"Address\"\nform:\n  - type: \"TextLine\"\n    name: \"street\"\n    label: \"Street\"\n" +
            "  - type: \"TextLine\"\n    name: \"city\"\n    label: \"City\"\n";

    @TempDir
    public Path felixTempFolder;

    private ApplicationService applicationService;

    private ResourceService resourceService;

    private ContentTypeService contentTypeService;

    private DynamicSchemaService dynamicSchemaService;

    private ApplicationFactoryServiceImpl applicationFactoryService;

    private DynamicSchemaAuditLogSupportImpl schemaAuditLogSupport;

    private ApplicationRegistryImpl applicationRegistry;

    private ApplicationRepoServiceImpl repoService;

    private Felix felix;

    @BeforeEach
    void setUp()
        throws Exception
    {
        // the schema of an application installed from a bundle is written in DEV mode only
        RunModeSupport.set( RunMode.DEV );
        final Path cacheDir = Files.createDirectory( this.felixTempFolder.resolve( "cache" ) ).toAbsolutePath();

        final Map<String, Object> config = new HashMap<>();
        config.put( Constants.FRAMEWORK_STORAGE, cacheDir.toString() );
        config.put( Constants.FRAMEWORK_STORAGE_CLEAN, Constants.FRAMEWORK_STORAGE_CLEAN_ONFIRSTINIT );
        this.felix = new Felix( config );
        this.felix.start();

        final AppConfig appConfig = mock( AppConfig.class, invocation -> invocation.getMethod().getDefaultValue() );

        this.repoService = new ApplicationRepoServiceImpl( nodeService );
        ApplicationServiceTest.deleteApplicationNodes( repoService );

        final BundleContext bundleContext = felix.getBundleContext();

        final AppFilterServiceImpl appFilterService = new AppFilterServiceImpl( appConfig );
        this.applicationFactoryService = new ApplicationFactoryServiceImpl( bundleContext, nodeService, appFilterService );
        applicationFactoryService.activate();

        this.resourceService = new ResourceServiceImpl( applicationFactoryService );

        final ApplicationAuditLogSupportImpl auditLogSupport = new ApplicationAuditLogSupportImpl( mock( AuditLogService.class ) );
        auditLogSupport.activate( appConfig );

        this.applicationRegistry = new ApplicationRegistryImpl( bundleContext, new ApplicationListenerHub(), applicationFactoryService );
        this.applicationService = new ApplicationServiceImpl( bundleContext, applicationRegistry, repoService,
                                                              new EventPublisherImpl( Executors.newSingleThreadExecutor() ),
                                                              appFilterService, auditLogSupport );

        this.contentTypeService =
            new ContentTypeServiceImpl( resourceService, applicationService, new CmsFormFragmentServiceImpl( resourceService ) );

        this.schemaAuditLogSupport = new DynamicSchemaAuditLogSupportImpl( mock( AuditLogService.class ) );
        schemaAuditLogSupport.activate( mock( SchemaConfig.class, invocation -> invocation.getMethod().getDefaultValue() ) );
        this.dynamicSchemaService =
            new DynamicSchemaServiceImpl( nodeService, resourceService, schemaAuditLogSupport, mock( EventPublisher.class ),
                                              applicationRegistry );
    }

    @AfterEach
    void destroy()
        throws Exception
    {
        RunModeSupport.set( RunMode.PROD );
        this.felix.stop();
        this.felix.waitForStop( 10_000 );
    }

    @Test
    void getByApplication_returns_persisted_content_types()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", "kind: \"CMS\"", //
                "cms/content-types/mytype/mytype.yaml", CONTENT_TYPE, //
                "cms/content-types/othertype/othertype.yml", CONTENT_TYPE ) ) ).build() );

            final ContentTypes byApplication = contentTypeService.getByApplication( appKey );

            assertEquals( List.of( "staticapp:mytype", "staticapp:othertype" ),
                          byApplication.stream().map( type -> type.getName().toString() ).sorted().toList() );
            assertTrue( byApplication.stream().map( ContentType::getTitle ).allMatch( "My type"::equals ) );
        } );
    }

    // the content type is cached with its form fragments inlined: a write of a fragment is seen by the next read of the content
    // type, the generation of the application having moved with the write
    @Test
    void content_type_follows_a_form_fragment_written_through_the_schema_service()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );
        final ContentTypeName typeName = ContentTypeName.from( "staticapp:withfragment" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", "kind: \"CMS\"", //
                "cms/form-fragments/address.yaml", FRAGMENT_V1, //
                "cms/content-types/withfragment.yaml", CONTENT_TYPE_WITH_FRAGMENT ) ) ).build() );
            final Instant installed = applicationService.getInstalledApplication( appKey ).getModifiedTime();
            assertEquals( installed, applicationService.getInstalledApplication( appKey ).getInstalledTime() );

            final ContentType before = contentTypeService.getByName( GetContentTypeParams.from( typeName ) );
            assertEquals( List.of( "street" ), inputNames( before ) );
            // served from the cache from now on
            assertEquals( List.of( "street" ), inputNames( contentTypeService.getByName( GetContentTypeParams.from( typeName ) ) ) );

            dynamicSchemaService.createOrUpdateFormFragment( CreateOrUpdateContentSchemaParams.create()
                                                                 .name( FormFragmentName.from( "staticapp:address" ) )
                                                                 .resource( FRAGMENT_V2 )
                                                                 .build() );

            final ContentType after = contentTypeService.getByName( GetContentTypeParams.from( typeName ) );
            assertEquals( List.of( "street", "city" ), inputNames( after ) );
            // one change of the schema since the install, moving the modification time of the application
            assertEquals( 1, schemaRevision( "staticapp" ) );
            final Instant fragmentEdited = applicationService.getInstalledApplication( appKey ).getModifiedTime();
            assertThat( fragmentEdited ).isAfterOrEqualTo( installed );
            // the install time stays through the edits of the schema
            assertEquals( installed, applicationService.getInstalledApplication( appKey ).getInstalledTime() );

            // and the content type itself, written through the schema service, replaces the one shipped by the bundle
            dynamicSchemaService.createOrUpdateContentType( CreateOrUpdateContentSchemaParams.create()
                                                                .name( typeName )
                                                                .resource( CONTENT_TYPE.replace( "My type", "Rewritten" ) )
                                                                .build() );
            assertEquals( "Rewritten", contentTypeService.getByName( GetContentTypeParams.from( typeName ) ).getTitle() );
            assertTrue( inputNames( contentTypeService.getByName( GetContentTypeParams.from( typeName ) ) ).isEmpty() );
            assertEquals( 2, schemaRevision( "staticapp" ) );
            assertThat( applicationService.getInstalledApplication( appKey ).getModifiedTime() ).isAfterOrEqualTo( fragmentEdited );
            assertEquals( installed, applicationService.getInstalledApplication( appKey ).getInstalledTime() );

            // a new version of the bundle ships its schema anew: the form fragment written through the schema service is lost,
            // which takes force; nothing changed since
            final ByteSource newVersion = createAppSource( "staticapp", "1.0.1", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", "kind: \"CMS\"", //
                "cms/form-fragments/address.yaml", FRAGMENT_V1, //
                "cms/content-types/withfragment.yaml", CONTENT_TYPE_WITH_FRAGMENT ) );
            assertThatThrownBy( () -> applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( newVersion ).build() ) )
                .isInstanceOf( ApplicationConflictException.class )
                .hasMessageContaining( "its schema was modified after it was installed" );
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( newVersion ).force( true ).build() );
            assertEquals( 0, schemaRevision( "staticapp" ) );
            assertEquals( List.of( "street" ), inputNames( contentTypeService.getByName( GetContentTypeParams.from( typeName ) ) ) );
            // installed anew: both times are the ones of the new install
            final Application reinstalled = applicationService.getInstalledApplication( appKey );
            assertThat( reinstalled.getInstalledTime() ).isAfterOrEqualTo( installed );
            assertEquals( reinstalled.getInstalledTime(), reinstalled.getModifiedTime() );
        } );
    }

    // the same jar installed again restores the schema the bundle ships: a content type written through the schema service is
    // gone, one deleted through it is back. The modifications are lost, which takes force; the restored schema is as shipped
    @Test
    void reinstall_of_the_same_jar_restores_the_shipped_schema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );
        final ContentTypeName shipped = ContentTypeName.from( "staticapp:mytype" );
        final ContentTypeName experiment = ContentTypeName.from( "staticapp:experiment" );
        final ByteSource jar = createAppSource( "staticapp", "1.0.0", Map.of( //
            "enonic.yaml", APP_DESCRIPTOR, //
            "cms/cms.yaml", "kind: \"CMS\"", //
            "cms/content-types/mytype.yaml", CONTENT_TYPE ) );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( jar ).build() );
            assertEquals( "My type", contentTypeService.getByName( GetContentTypeParams.from( shipped ) ).getTitle() );

            dynamicSchemaService.createOrUpdateContentType( CreateOrUpdateContentSchemaParams.create()
                                                                .name( experiment )
                                                                .resource( CONTENT_TYPE.replace( "My type", "Experiment" ) )
                                                                .build() );
            dynamicSchemaService.deleteContentType( shipped );
            assertEquals( "Experiment", contentTypeService.getByName( GetContentTypeParams.from( experiment ) ).getTitle() );
            assertNull( contentTypeService.getByName( GetContentTypeParams.from( shipped ) ) );
            assertEquals( 2, schemaRevision( "staticapp" ) );

            assertThatThrownBy( () -> applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( jar ).build() ) )
                .isInstanceOf( ApplicationConflictException.class );
            assertEquals( "Experiment", contentTypeService.getByName( GetContentTypeParams.from( experiment ) ).getTitle() );
            assertEquals( 2, schemaRevision( "staticapp" ) );

            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( jar ).force( true ).build() );
            assertNull( contentTypeService.getByName( GetContentTypeParams.from( experiment ) ) );
            assertEquals( "My type", contentTypeService.getByName( GetContentTypeParams.from( shipped ) ).getTitle() );
            assertEquals( 0, schemaRevision( "staticapp" ) );

            // as shipped, the next installation takes no force
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( jar ).build() );
            assertEquals( "My type", contentTypeService.getByName( GetContentTypeParams.from( shipped ) ).getTitle() );
        } );
    }

    // the schema modified through the schema service goes with the application on uninstall, as it does on install-over: both take force
    @Test
    void uninstall_after_a_schema_change_through_the_schema_service_takes_force()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );
        final ContentTypeName typeName = ContentTypeName.from( "staticapp:mytype" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", "kind: \"CMS\"", //
                "cms/content-types/mytype.yaml", CONTENT_TYPE ) ) ).build() );
            dynamicSchemaService.createOrUpdateContentType( CreateOrUpdateContentSchemaParams.create()
                                                                .name( typeName )
                                                                .resource( CONTENT_TYPE.replace( "My type", "Rewritten" ) )
                                                                .build() );
            assertEquals( 1, schemaRevision( "staticapp" ) );

            assertThatThrownBy( () -> applicationService.uninstallApplication( UninstallApplicationParams.create().key( appKey ).build() ) )
                .isInstanceOf( ApplicationConflictException.class )
                .hasMessageContaining( "its schema was modified after it was installed" );
            assertEquals( "Rewritten", contentTypeService.getByName( GetContentTypeParams.from( typeName ) ).getTitle() );

            applicationService.uninstallApplication( UninstallApplicationParams.create().key( appKey ).force( true ).build() );
            assertNull( applicationService.get( appKey ) );
            assertNull( contentTypeService.getByName( GetContentTypeParams.from( typeName ) ) );
        } );
    }

    // a local application redeployed from the deploy directory (edit, gradle deploy): the jar is a new bundle, and the content
    // types read from the old one are read anew, both when the new jar is installed over the old one and when the old one is
    // uninstalled first, as the deploy watcher does for a modified jar
    @Test
    void local_application_redeployed_serves_its_new_schema()
    {
        final ApplicationKey appKey = ApplicationKey.from( "localapp" );
        final ContentTypeName typeName = ContentTypeName.from( "localapp:myarticle" );
        final String v1 = "kind: \"ContentType\"\nsuperType: \"base:structured\"\ntitle:\n  text: \"Title 1\"\n";
        final String v2 = v1.replace( "Title 1", "Title 2" );
        final String v3 = v1.replace( "Title 1", "Title 3" );

        adminContext().runWith( () -> {
            applicationService.installLocalApplication( createAppSource( "localapp", "1.0.0-SNAPSHOT", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", "kind: \"CMS\"", //
                "cms/content-types/myarticle/myarticle.yml", v1 ) ) );
            assertTrue( applicationService.isLocalApplication( appKey ) );
            assertEquals( "Title 1", contentTypeService.getByName( GetContentTypeParams.from( typeName ) ).getTitle() );
            assertEquals( "Title 1", contentTypeService.getByName( GetContentTypeParams.from( typeName ) ).getTitle() );
            assertEquals( "Title 1", contentTypeService.getByApplication( appKey ).get( 0 ).getTitle() );

            // installed over the running one
            applicationService.installLocalApplication( createAppSource( "localapp", "1.0.0-SNAPSHOT", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", "kind: \"CMS\"", //
                "cms/content-types/myarticle/myarticle.yml", v2 ) ) );
            assertEquals( "Title 2", contentTypeService.getByName( GetContentTypeParams.from( typeName ) ).getTitle() );
            assertEquals( "Title 2", contentTypeService.getByApplication( appKey ).get( 0 ).getTitle() );

            // uninstalled and installed again, as the deploy watcher does for a modified jar
            applicationService.uninstallLocalApplication( appKey );
            applicationService.installLocalApplication( createAppSource( "localapp", "1.0.0-SNAPSHOT", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", "kind: \"CMS\"", //
                "cms/content-types/myarticle/myarticle.yml", v3 ) ) );
            assertEquals( "Title 3", contentTypeService.getByName( GetContentTypeParams.from( typeName ) ).getTitle() );
            assertEquals( "Title 3", contentTypeService.getByApplication( appKey ).get( 0 ).getTitle() );
        } );
    }

    // the schema service reads what the application serves on this node: the bundle of a local application, which is never
    // persisted, in the flat and in the legacy folder structure
    @Test
    void schema_service_reads_the_bundle_of_a_local_application()
    {
        final ApplicationKey appKey = ApplicationKey.from( "localapp" );

        adminContext().runWith( () -> {
            applicationService.installLocalApplication( createAppSource( "localapp", "1.0.0-SNAPSHOT", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", "kind: \"CMS\"", //
                "cms/content-types/myarticle/myarticle.yml", CONTENT_TYPE, //
                "cms/content-types/mytype.yaml", CONTENT_TYPE, //
                "cms/content-types/mytype.svg", "<svg/>", //
                "cms/parts/mypart.yaml", PART, //
                "cms/i18n/phrases/phrases.properties", "key=value" ) ) );

            assertEquals( List.of( "localapp:myarticle", "localapp:mytype" ),
                          dynamicSchemaService.listContentTypes( appKey ).stream().map( r -> r.getSchema().getName().toString() ).toList() );

            final DynamicSchemaResult<ContentType> mytype = dynamicSchemaService.getContentType( ContentTypeName.from( "localapp:mytype" ) );
            assertEquals( "My type", mytype.getSchema().getTitle() );
            assertEquals( "image/svg+xml", mytype.getSchema().getIcon().getMimeType() );
            assertEquals( "localapp:/cms/content-types/mytype.yaml", mytype.getResource().getKey().toString() );
            final DynamicSchemaResult<ContentType> myarticle =
                dynamicSchemaService.getContentType( ContentTypeName.from( "localapp:myarticle" ) );
            assertNull( myarticle.getSchema().getIcon() );
            assertEquals( "localapp:/cms/content-types/myarticle/myarticle.yml", myarticle.getResource().getKey().toString() );

            assertEquals( List.of( "localapp:mypart" ),
                          dynamicSchemaService.listParts( appKey ).stream().map( r -> r.getSchema().getKey().toString() ).toList() );
            assertEquals( "MyPart", dynamicSchemaService.getPart( DescriptorKey.from( "localapp:mypart" ) ).getSchema().getTitle() );

            assertEquals( appKey, dynamicSchemaService.getCmsDescriptor( appKey ).getSchema().getApplicationKey() );
            assertEquals( List.of( "localapp:/cms/i18n/phrases/phrases.properties" ),
                          dynamicSchemaService.listPhrases( appKey ).stream().map( r -> r.getKey().toString() ).toList() );
            assertEquals( "key=value", dynamicSchemaService.getPhrases(
                GetDynamicPhrasesParams.create().key( appKey ).name( "phrases" ).build() ).readString() );
        } );
    }

    // a global application serves its persisted schema whether it runs or not
    @Test
    void schema_service_reads_the_nodes_of_a_stopped_global_application()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", "kind: \"CMS\"", //
                "cms/content-types/mytype.yaml", CONTENT_TYPE ) ) ).build() );
            applicationService.stopApplication( appKey );
            assertFalse( applicationService.getInstalledApplication( appKey ).isStarted() );

            assertEquals( List.of( "staticapp:mytype" ),
                          dynamicSchemaService.listContentTypes( appKey ).stream().map( r -> r.getSchema().getName().toString() ).toList() );
            assertEquals( "My type", dynamicSchemaService.getContentType( ContentTypeName.from( "staticapp:mytype" ) ).getSchema().getTitle() );
        } );
    }

    // how many times the schema of the application was changed through the schema service since its install
    private long schemaRevision( final String appName )
    {
        return ApplicationHelper.runAsAdmin( () -> repoService.getApplicationNode( ApplicationKey.from( appName ) ) )
            .data()
            .getLong( "schemaRevision" );
    }

    // a fragment the form includes but which the application does not have: the content type installs, reading it reports the
    // fragment, as it did before the fragments were inlined into the cached value
    @Test
    void missing_form_fragment_is_reported_on_read()
    {
        final ContentTypeName typeName = ContentTypeName.from( "staticapp:withfragment" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", "kind: \"CMS\"", //
                "cms/content-types/withfragment.yaml", CONTENT_TYPE_WITH_FRAGMENT ) ) ).build() );

            assertThatThrownBy( () -> contentTypeService.getByName( GetContentTypeParams.from( typeName ) ) )
                .isInstanceOf( IllegalArgumentException.class )
                .hasMessage( "Form fragments of content type [staticapp:withfragment] cannot be inlined: " +
                                 "Form fragment [staticapp:address] not found" );

            // written afterwards, the fragment makes the content type readable: nothing of the failed read was cached
            dynamicSchemaService.createOrUpdateFormFragment( CreateOrUpdateContentSchemaParams.create()
                                                                 .name( FormFragmentName.from( "staticapp:address" ) )
                                                                 .resource( FRAGMENT_V1 )
                                                                 .build() );
            assertEquals( List.of( "street" ), inputNames( contentTypeService.getByName( GetContentTypeParams.from( typeName ) ) ) );
        } );
    }

    // another node of the cluster writes a fragment and its event never arrives: the version of the application node, moved by the
    // write and read from the shared storage on every use, is what tells this node that the content type it cached is stale
    @Test
    void change_written_on_another_node_is_seen_without_the_event()
    {
        final ContentTypeName typeName = ContentTypeName.from( "staticapp:withfragment" );

        adminContext().runWith( () -> {
            applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", "kind: \"CMS\"", //
                "cms/form-fragments/address.yaml", FRAGMENT_V1, //
                "cms/content-types/withfragment.yaml", CONTENT_TYPE_WITH_FRAGMENT ) ) ).build() );

            final ContentTypeService thisNode = contentTypeService();
            assertEquals( List.of( "street" ), inputNames( thisNode.getByName( GetContentTypeParams.from( typeName ) ) ) );

            final DynamicSchemaService otherNode =
                new DynamicSchemaServiceImpl( nodeService, resourceService, schemaAuditLogSupport, mock( EventPublisher.class ),
                                              applicationRegistry );
            otherNode.createOrUpdateFormFragment( CreateOrUpdateContentSchemaParams.create()
                                                      .name( FormFragmentName.from( "staticapp:address" ) )
                                                      .resource( FRAGMENT_V2 )
                                                      .build() );

            assertEquals( List.of( "street", "city" ), inputNames( thisNode.getByName( GetContentTypeParams.from( typeName ) ) ) );
        } );
    }

    // the services of a cluster node of its own, caching the schema it reads
    private ContentTypeService contentTypeService()
    {
        final ResourceService resourceService = new ResourceServiceImpl( applicationFactoryService );
        return new ContentTypeServiceImpl( resourceService, applicationService, new CmsFormFragmentServiceImpl( resourceService ) );
    }

    private static List<String> inputNames( final ContentType contentType )
    {
        return StreamSupport.stream( contentType.getForm().spliterator(), false ).map( FormItem::getName ).toList();
    }

    // a descriptor that would not load is rejected before anything is written, the application is not installed
    @Test
    void install_rejects_content_type_that_fails_to_parse()
    {
        final ApplicationKey appKey = ApplicationKey.from( "staticapp" );

        adminContext().runWith( () -> {
            final ByteSource source = createAppSource( "staticapp", "1.0.0", Map.of( //
                "enonic.yaml", APP_DESCRIPTOR, //
                "cms/cms.yaml", "kind: \"CMS\"", //
                "cms/content-types/mytype/mytype.yaml", CONTENT_TYPE, //
                "cms/content-types/broken/broken.yaml", INVALID_CONTENT_TYPE ) );

            assertThatThrownBy( () -> applicationService.installGlobalApplication( InstallGlobalApplicationParams.create().byteSource( source ).build() ) )
                .isInstanceOf( ApplicationBundleException.class )
                .hasMessageContaining( "cms/content-types/broken.yaml: " )
                .hasMessageContaining( "displayName" );

            assertNull( applicationService.get( appKey ) );
            assertTrue( resourceService.findFiles( appKey, "^/cms/.*$" ).isEmpty() );
            assertTrue( contentTypeService.getByApplication( appKey ).isEmpty() );
        } );
    }

    private Context adminContext()
    {
        return ContextBuilder.from( ContextAccessor.current() )
            .authInfo( AuthenticationInfo.create().principals( RoleKeys.ADMIN ).user( User.anonymous() ).build() )
            .build();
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
