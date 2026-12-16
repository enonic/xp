package com.enonic.xp.core.impl.app;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.ops4j.pax.tinybundles.TinyBundle;
import org.osgi.framework.Bundle;

import com.google.common.io.ByteSource;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.core.impl.app.resolver.ApplicationUrlResolver;
import com.enonic.xp.core.impl.app.resolver.BundleApplicationUrlResolver;
import com.enonic.xp.core.impl.app.resolver.MultiApplicationUrlResolver;
import com.enonic.xp.core.impl.app.resolver.NodeResourceApplicationUrlResolver;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodeListEntry;
import com.enonic.xp.node.NodeIds;
import com.enonic.xp.node.Nodes;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.resource.Resource;
import com.enonic.xp.schema.SchemaNodePropertyNames;
import com.enonic.xp.server.RunMode;
import com.enonic.xp.server.RunModeSupport;
import com.enonic.xp.util.BinaryReference;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class ApplicationFactoryTest
    extends BundleBasedTest
{
    private NodeService nodeService;

    @BeforeEach
    void init()
    {
        nodeService = Mockito.mock( NodeService.class );
    }

    @Test
    void create_app()
    {
        final Bundle bundle = deploy( "app1", true, false );
        RunModeSupport.set( RunMode.PROD );

        final Application app = new ApplicationFactory( nodeService ).create( bundle );
        assertNotNull( app );
        assertNull( app.getConfig() );
    }

    @Test
    void create_app_excluded_by_filter()
    {
        final Bundle global = deploy( "app1", true, false );
        final Bundle local = deploy( ApplicationHelper.toBundleLocation( ApplicationKey.from( "app2" ), true ), newBundle( "app2", true ).build() );
        final ApplicationFactory factory = new ApplicationFactory( nodeService, key -> false );

        assertFalse( factory.create( global ).isOnThisNode() );
        assertTrue( factory.create( local ).isOnThisNode() );
        assertTrue( new ApplicationFactory( nodeService ).create( global ).isOnThisNode() );
    }

    @Test
    void createUrlResolver_prod()
    {
        // a global application is persisted: the persisted descriptor and schema come first, then the bundle
        final Bundle bundle = deploy( "app1", true, false );
        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );
        assertNotNull( resolver );
        assertInstanceOf( MultiApplicationUrlResolver.class, resolver );
    }

    @Test
    void createUrlResolver_prod_local()
    {
        final Bundle bundle = deploy( "local:app1", newBundle( "app1", true ) );
        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );
        assertNotNull( resolver );
        assertInstanceOf( BundleApplicationUrlResolver.class, resolver );
    }

    @Test
    void createUrlResolver_dev_with_source()
    {
        final Bundle bundle = deploy( "app1", true, true );
        RunModeSupport.set( RunMode.DEV );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );
        assertNotNull( resolver );
        assertInstanceOf( MultiApplicationUrlResolver.class, resolver );
    }

    @Test
    void createUrlResolver_dev_no_source()
    {
        final Bundle bundle = deploy( "local:app1", newBundle( "app1", true ) );
        RunModeSupport.set( RunMode.DEV );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );
        assertNotNull( resolver );
        assertInstanceOf( BundleApplicationUrlResolver.class, resolver );
    }

    @Test
    void createUrlResolverByName()
    {
        final Bundle bundle = deploy( "app1", true, true );
        RunModeSupport.set( RunMode.DEV );

        final ApplicationFactory applicationFactory = new ApplicationFactory( nodeService );
        assertInstanceOf( MultiApplicationUrlResolver.class, applicationFactory.createUrlResolver( bundle, "bundle" ) );

        assertThatThrownBy( () -> applicationFactory.createUrlResolver( bundle, "unknown" ) )
            .isInstanceOf( IllegalArgumentException.class );
    }

    @Test
    void cms_descriptor_app_resolver_is_multi()
    {
        final Bundle bundle = deploy( "app1", createBundleWithCmsDescriptor( "app1" ) );
        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );
        assertInstanceOf( MultiApplicationUrlResolver.class, resolver );
    }

    @Test
    void cms_descriptor_schema_never_served_from_bundle()
    {
        // cms/cms.yaml in the bundle: the schema is persisted on install and served from nodes only, the bundle's copy is never
        // read, whether or not anything is persisted. The logic of the bundle is served as usual.
        final Bundle bundle = deploy( "app1", createBundleWithCmsDescriptor( "app1" ) );

        when( nodeService.list( any() ) ).thenAnswer( invocation -> Stream.empty() );
        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );

        assertInstanceOf( MultiApplicationUrlResolver.class, resolver );
        assertNull( resolver.findResource( "/cms/cms.yaml" ) );
        assertNull( resolver.findResource( "/" + CONTENT_TYPE_PATH ) );
        assertNull( resolver.findResource( "/" + ICON_PATH ) );
        assertNull( resolver.findResource( "/" + PHRASES_PATH ) );
        assertNotNull( resolver.findResource( "/" + LIB_PATH ) );

        final Set<String> files = resolver.findFiles();
        assertFalse( files.contains( "cms/cms.yaml" ) );
        assertFalse( files.contains( CONTENT_TYPE_PATH ) );
        assertFalse( files.contains( ICON_PATH ) );
        assertFalse( files.contains( PHRASES_PATH ) );
        assertTrue( files.contains( LIB_PATH ) );
    }

    @Test
    void flat_schema_never_served_from_bundle_while_the_controller_is()
    {
        // the flat structure (cms/<kind>/<name>.yaml|svg) is persisted and served from nodes like the legacy one; the controller
        // (cms/<kind>/<name>/<name>.js) is not a schema resource and is served from the bundle
        final TinyBundle tinyBundle = createBundleWithCmsDescriptor( "app1" );
        tinyBundle.addResource( "cms/parts/flat.yaml", stream( "kind: \"Part\"" ) );
        tinyBundle.addResource( "cms/parts/flat.svg", stream( "<svg/>" ) );
        tinyBundle.addResource( "cms/parts/flat/flat.js", stream( "controller" ) );
        tinyBundle.addResource( "cms/pages/flatpage.yml", stream( "kind: \"Page\"" ) );
        tinyBundle.addResource( "cms/macros/flatmacro/flatmacro.js", stream( "controller" ) );
        final Bundle bundle = deploy( "app1", tinyBundle );

        when( nodeService.list( any() ) ).thenAnswer( invocation -> Stream.empty() );
        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );

        assertNull( resolver.findResource( "/cms/parts/flat.yaml" ) );
        assertNull( resolver.findResource( "/cms/parts/flat.svg" ) );
        assertNull( resolver.findResource( "/cms/pages/flatpage.yml" ) );
        assertNotNull( resolver.findResource( "/cms/parts/flat/flat.js" ) );
        assertNotNull( resolver.findResource( "/cms/macros/flatmacro/flatmacro.js" ) );

        final Set<String> files = resolver.findFiles();
        assertFalse( files.contains( "cms/parts/flat.yaml" ) );
        assertFalse( files.contains( "cms/parts/flat.svg" ) );
        assertFalse( files.contains( "cms/pages/flatpage.yml" ) );
        assertTrue( files.contains( "cms/parts/flat/flat.js" ) );
        assertTrue( files.contains( "cms/macros/flatmacro/flatmacro.js" ) );
    }

    @Test
    void app_descriptor_and_icon_never_served_from_bundle()
    {
        // the descriptor and icon are persisted for every global application: the bundle's copies are never read
        final Bundle bundle = deploy( "app1", createBundleWithCmsDescriptor( "app1" ) );

        when( nodeService.list( any() ) ).thenAnswer( invocation -> Stream.empty() );
        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );

        assertNull( resolver.findResource( "/enonic.yaml" ) );
        assertNull( resolver.findResource( "/enonic.svg" ) );
        assertFalse( resolver.findFiles().contains( "enonic.yaml" ) );
        assertFalse( resolver.findFiles().contains( "enonic.svg" ) );
    }

    @Test
    void cms_descriptor_app_descriptor_and_icon_from_nodes()
    {
        final Bundle bundle = deploy( "app1", createBundleWithCmsDescriptor( "app1" ) );

        final PropertyTree cmsData = new PropertyTree();
        cmsData.setString( SchemaNodePropertyNames.RESOURCE, "kind: \"CMS\"" );
        final Node cmsDescriptor = Node.create()
            .id( NodeId.from( "cms-descriptor" ) )
            .name( "cms" )
            .parentPath( new NodePath( "/app1/cms" ) )
            .data( cmsData )
            .timestamp( Instant.EPOCH )
            .build();
        when( nodeService.list( any() ) ).thenAnswer(
            invocation -> Stream.of( new NodeListEntry( cmsDescriptor.id(), cmsDescriptor.path(), Instant.EPOCH ) ) );
        when( nodeService.getByIds( any( NodeIds.class ) ) ).thenReturn( Nodes.from( cmsDescriptor ) );

        final PropertyTree descriptorData = new PropertyTree();
        descriptorData.setString( SchemaNodePropertyNames.DESCRIPTOR, "kind: \"Application\"\ndescription: \"From node\"\n" );
        when( nodeService.getByPath( new NodePath( "/app1" ) ) ).thenReturn(
            Node.create().id( NodeId.from( "app" ) ).name( "app1" ).parentPath( NodePath.ROOT ).data( descriptorData ).timestamp( Instant.EPOCH ).build() );
        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );

        // the persisted descriptor is served, the bundle's copy is hidden
        final Resource descriptor = resolver.findResource( "/enonic.yaml" );
        assertEquals( "node", descriptor.getResolverName() );
        assertEquals( "kind: \"Application\"\ndescription: \"From node\"\n", descriptor.readString() );

        // no icon persisted, and the bundle's icon is hidden as well
        assertNull( resolver.findResource( "/enonic.svg" ) );

        final Set<String> files = resolver.findFiles();
        assertTrue( files.contains( "/enonic.yaml" ) );
        assertTrue( files.contains( "/cms/cms.yaml" ) );
        assertFalse( files.contains( "enonic.yaml" ) );
        assertFalse( files.contains( "enonic.svg" ) );
        assertTrue( files.contains( LIB_PATH ) );
    }

    @Test
    void bundle_app_without_schema_serves_logic_only_until_descriptor_is_persisted()
    {
        // no cms/cms.yaml in the bundle and nothing persisted yet: the bundle serves the logic, its own descriptor and icon are
        // never read
        final Bundle bundle = deploy( "app1", newBundle( "app1", true )
            .addResource( "enonic.yaml", stream( "kind: \"Application\"\n" ) )
            .addResource( "enonic.svg", stream( "<svg/>" ) )
            .addResource( LIB_PATH, stream( "library" ) ) );

        when( nodeService.list( any() ) ).thenAnswer( invocation -> Stream.empty() );
        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );

        assertInstanceOf( MultiApplicationUrlResolver.class, resolver );
        assertNotNull( resolver.findResource( "/" + LIB_PATH ) );
        assertNull( resolver.findResource( "/enonic.yaml" ) );
        assertNull( resolver.findResource( "/enonic.svg" ) );
        assertFalse( resolver.findFiles().contains( "enonic.yaml" ) );
        assertTrue( resolver.findFiles().contains( LIB_PATH ) );
    }

    @Test
    void bundle_app_without_cms_descriptor_serves_persisted_descriptor_and_icon()
    {
        // no cms/cms.yaml in the bundle: the bundle ships the logic, the persisted descriptor and icon shadow the bundle's copies
        final Bundle bundle = deploy( "app1", newBundle( "app1", true )
            .addResource( "enonic.yaml", stream( "kind: \"Application\"\n" ) )
            .addResource( "enonic.svg", stream( "<svg/>" ) )
            .addResource( LIB_PATH, stream( "library" ) ) );

        when( nodeService.list( any() ) ).thenAnswer( invocation -> Stream.empty() );

        // the descriptor is a property of the application node, the icon a binary of it
        final PropertyTree descriptorData = new PropertyTree();
        descriptorData.setString( SchemaNodePropertyNames.DESCRIPTOR, "kind: \"Application\"\ndescription: \"From node\"\n" );
        descriptorData.setBinaryReference( SchemaNodePropertyNames.ICON, BinaryReference.from( "enonic.png" ) );
        final NodeId appNodeId = NodeId.from( "app" );
        when( nodeService.getByPath( new NodePath( "/app1" ) ) ).thenReturn(
            Node.create().id( appNodeId ).name( "app1" ).parentPath( NodePath.ROOT ).data( descriptorData ).timestamp( Instant.EPOCH ).build() );
        when( nodeService.getBinary( appNodeId, BinaryReference.from( "enonic.png" ) ) ).thenReturn( ByteSource.wrap( new byte[]{1, 2, 3} ) );
        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );

        assertInstanceOf( MultiApplicationUrlResolver.class, resolver );
        assertEquals( "node", resolver.findResource( "/enonic.yaml" ).getResolverName() );
        assertEquals( "node", resolver.findResource( "/enonic.png" ).getResolverName() );
        // the bundle's svg is hidden, the persisted icon is a png
        assertNull( resolver.findResource( "/enonic.svg" ) );
        assertNotNull( resolver.findResource( "/" + LIB_PATH ) );

        final Set<String> files = resolver.findFiles();
        assertTrue( files.contains( "/enonic.yaml" ) );
        assertTrue( files.contains( "/enonic.png" ) );
        assertFalse( files.contains( "enonic.yaml" ) );
        assertFalse( files.contains( "enonic.svg" ) );
        assertTrue( files.contains( LIB_PATH ) );
    }

    @Test
    void bundle_app_without_cms_descriptor_ignores_persisted_schema()
    {
        // no cms/cms.yaml in the bundle: a stale cms node is never written for it (the install replaces the persisted schema),
        // and the bundle has no schema resources to hide anyway
        final Bundle bundle = deploy( "app1", newBundle( "app1", true ).addResource( LIB_PATH, stream( "library" ) ) );

        when( nodeService.list( any() ) ).thenAnswer( invocation -> Stream.empty() );
        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );

        assertNull( resolver.findResource( "/" + CONTENT_TYPE_PATH ) );
        assertNull( resolver.findResource( "/enonic.yaml" ) );
        assertNotNull( resolver.findResource( "/" + LIB_PATH ) );
        assertTrue( resolver.findFiles().contains( LIB_PATH ) );
    }

    @Test
    void local_app_with_cms_descriptor_ignores_persisted_schema()
    {
        // a local application owning its schema is never shadowed by the schema persisted for the global installation
        final Bundle bundle = deploy( "local:app1", createBundleWithCmsDescriptor( "app1" ) );

        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );

        assertInstanceOf( BundleApplicationUrlResolver.class, resolver );
        assertNotNull( resolver.findResource( "/cms/cms.yaml" ) );
        assertNotNull( resolver.findResource( "/" + CONTENT_TYPE_PATH ) );
        assertTrue( resolver.findFiles().contains( CONTENT_TYPE_PATH ) );
    }

    @Test
    void local_app_without_cms_descriptor_uses_bundle_resolver()
    {
        // a local application is never node backed, whether or not a schema is persisted for the global installation
        final Bundle bundle = deploy( "local:app1", newBundle( "app1", true ).addResource( LIB_PATH, stream( "library" ) ) );

        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createUrlResolver( bundle, null );

        assertInstanceOf( BundleApplicationUrlResolver.class, resolver );
        assertNotNull( resolver.findResource( "/" + LIB_PATH ) );
    }

    @Test
    void inactive_local_app_serves_its_descriptor_and_icon_only()
    {
        final Bundle bundle = deploy( "local:app1", newBundle( "app1", true ).addResource( "enonic.yaml", stream( "kind: \"Application\"" ) )
            .addResource( "enonic.svg", stream( "<svg/>" ) )
            .addResource( LIB_PATH, stream( "library" ) )
            .addResource( CONTENT_TYPE_PATH, stream( "kind: \"ContentType\"" ) ) );

        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createInactiveUrlResolver( bundle );

        assertTrue( resolver.isStable() );
        assertNotNull( resolver.findResource( "/enonic.yaml" ) );
        assertNotNull( resolver.findResource( "/enonic.svg" ) );
        assertNull( resolver.findResource( "/" + LIB_PATH ) );
        assertNull( resolver.findResource( "/" + CONTENT_TYPE_PATH ) );
        assertEquals( Set.of( "enonic.yaml", "enonic.svg" ), resolver.findFiles() );
    }

    @Test
    void inactive_global_app_serves_its_persisted_resources_only()
    {
        final Bundle bundle = deploy( "app1", newBundle( "app1", true ).addResource( "enonic.yaml", stream( "kind: \"Application\"" ) ) );

        RunModeSupport.set( RunMode.PROD );

        final ApplicationUrlResolver resolver = new ApplicationFactory( nodeService ).createInactiveUrlResolver( bundle );

        assertInstanceOf( NodeResourceApplicationUrlResolver.class, resolver );
        assertNull( resolver.findResource( "/enonic.yaml" ) );
    }

    @Test
    void system_app_serves_everything_from_its_bundle()
    {
        // the system application is provisioned by the launcher at a plain location, never installed through the application
        // service: nothing is persisted for it, its style descriptor and phrases are read from the bundle like the rest
        final Bundle bundle = deploy( "file:/system/app-system.jar", newBundle( "com.enonic.xp.app.system", false )
            .setHeader( ApplicationManifestConstants.X_BUNDLE_TYPE, "system" )
            .addResource( STYLE_PATH, stream( "kind: \"Style\"" ) )
            .addResource( LIB_PATH, stream( "library" ) ) );

        RunModeSupport.set( RunMode.PROD );

        final ApplicationFactory factory = new ApplicationFactory( nodeService );

        final ApplicationUrlResolver resolver = factory.createUrlResolver( bundle, null );
        assertInstanceOf( BundleApplicationUrlResolver.class, resolver );
        assertNotNull( resolver.findResource( "/" + STYLE_PATH ) );
        assertNotNull( resolver.findResource( "/" + LIB_PATH ) );
        assertTrue( resolver.findFiles().contains( STYLE_PATH ) );
    }

    private static final String STYLE_PATH = "cms/style/style.yaml";

    private static final String CONTENT_TYPE_PATH = "cms/content-types/mytype/mytype.yaml";

    private static final String LIB_PATH = "lib/util.js";

    private static final String ICON_PATH = "cms/content-types/mytype/mytype.svg";

    private static final String PHRASES_PATH = "cms/i18n/phrases/phrases_en.properties";

    private TinyBundle createBundleWithCmsDescriptor( final String name )
    {
        final TinyBundle bundle = newBundle( name, true );
        bundle.addResource( "enonic.yaml", stream( "kind: \"Application\"\n" ) );
        bundle.addResource( "enonic.svg", stream( "<svg/>" ) );
        bundle.addResource( "cms/cms.yaml", stream( "kind: \"CMS\"" ) );
        bundle.addResource( LIB_PATH, stream( "library" ) );
        return createBundleWithCmsResources( bundle );
    }

    private TinyBundle createBundleWithCmsResources( final TinyBundle bundle )
    {
        bundle.addResource( CONTENT_TYPE_PATH, stream( "kind: \"ContentType\"" ) );
        bundle.addResource( ICON_PATH, stream( "<svg/>" ) );
        bundle.addResource( PHRASES_PATH, stream( "key=value" ) );
        return bundle;
    }

    private static InputStream stream( final String content )
    {
        return new ByteArrayInputStream( content.getBytes( StandardCharsets.UTF_8 ) );
    }

    private Bundle deploy( final String name, final boolean isApp, final boolean hasSourcePath )
    {
        if ( hasSourcePath )
        {
            return deploy( name, createBundleWithSourcePath( name, isApp ) );
        }

        return deploy( name, newBundle( name, isApp ) );
    }

    private TinyBundle createBundleWithSourcePath( final String name, final boolean isApp )
    {
        final TinyBundle tinyBundle = newBundle( name, isApp );
        tinyBundle.setHeader( ApplicationManifestConstants.X_SOURCE_PATHS, "my/source/path" );

        if ( isApp )
        {
            tinyBundle.setHeader( ApplicationManifestConstants.X_BUNDLE_TYPE, "application" );
        }

        return tinyBundle;
    }
}