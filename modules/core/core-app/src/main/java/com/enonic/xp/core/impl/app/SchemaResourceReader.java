package com.enonic.xp.core.impl.app;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.core.impl.app.SchemaNodeLayout.Kind;
import com.enonic.xp.core.impl.schema.CmsResourceKeys;
import com.enonic.xp.core.impl.schema.SchemaHelper;
import com.enonic.xp.descriptor.DescriptorKey;
import com.enonic.xp.descriptor.DescriptorKeyLocator;
import com.enonic.xp.icon.Icon;
import com.enonic.xp.resource.Resource;
import com.enonic.xp.resource.ResourceKey;
import com.enonic.xp.resource.ResourceService;

/**
 * Reads the schema of an application through the resource service, from wherever the application is served on this cluster node:
 * the nodes of a global application, whether it runs or not, the bundle of a local or system application. A schema is found in
 * the flat structure and in the legacy folder structure of a bundle, see {@link CmsResourceKeys}.
 */
final class SchemaResourceReader
{
    private static final List<String> DESCRIPTOR_EXTENSIONS = List.of( "yaml", "yml" );

    private final ResourceService resourceService;

    SchemaResourceReader( final ResourceService resourceService )
    {
        this.resourceService = resourceService;
    }

    /**
     * The descriptor of a schema, {@code null} when the application has none.
     */
    Resource find( final ApplicationKey applicationKey, final Kind kind, final String name )
    {
        return descriptorKeys( applicationKey, kind, name ).map( resourceService::getResource )
            .filter( Resource::exists )
            .findFirst()
            .orElse( null );
    }

    /**
     * The descriptors of a kind, by name.
     */
    List<Resource> list( final ApplicationKey applicationKey, final Kind kind )
    {
        if ( kind.isSingleton() )
        {
            final Resource resource = find( applicationKey, kind, null );
            return resource == null ? List.of() : List.of( resource );
        }
        final Set<String> names = kind == Kind.PHRASES ? phrasesNames( applicationKey ) : descriptorNames( applicationKey, kind );
        return names.stream().sorted().map( name -> find( applicationKey, kind, name ) ).filter( Objects::nonNull ).toList();
    }

    /**
     * The icon next to a descriptor, {@code svg} before {@code png}; {@code null} when there is none or the kind has no icon.
     */
    Icon icon( final ApplicationKey applicationKey, final Kind kind, final Resource descriptor )
    {
        if ( !kind.hasIcon() )
        {
            return null;
        }
        final Icon svg = icon( applicationKey, descriptor, SchemaResourcePaths.SVG_EXTENSION, SchemaResourcePaths.SVG_MIME_TYPE );
        return svg != null ? svg : icon( applicationKey, descriptor, SchemaResourcePaths.PNG_EXTENSION, SchemaResourcePaths.PNG_MIME_TYPE );
    }

    /**
     * The name of the schema a descriptor holds: its file name without the extension.
     */
    static String nameOf( final Resource descriptor )
    {
        return nameWithoutExtension( descriptor.getKey().getName() );
    }

    private Icon icon( final ApplicationKey applicationKey, final Resource descriptor, final String extension, final String mimeType )
    {
        final Resource resource = resourceService.getResource( CmsResourceKeys.siblingKey( applicationKey, descriptor.getKey(), extension ) );
        return SchemaHelper.loadIcon( resource, mimeType );
    }

    // where a descriptor is looked for, in the order of CmsResourceKeys: the flat structure before the legacy folder, yaml before yml;
    // the phrases have one spelling, cms/cms and cms/style/style have no folder form. A name is what a schema node is named by
    private static Stream<ResourceKey> descriptorKeys( final ApplicationKey applicationKey, final Kind kind, final String name )
    {
        if ( kind == Kind.PHRASES )
        {
            kind.nodeName( name );
            return Stream.of( ResourceKey.from( applicationKey, kind.resourcePath( name ) ) );
        }
        final List<String> basePaths;
        if ( kind.isSingleton() )
        {
            final String path = kind.resourcePath( null );
            basePaths = List.of( path.substring( 0, path.lastIndexOf( '.' ) ) );
        }
        else
        {
            kind.nodeName( name );
            basePaths = List.of( kind.rootPath() + "/" + name, kind.rootPath() + "/" + name + "/" + name );
        }
        return basePaths.stream()
            .flatMap( basePath -> DESCRIPTOR_EXTENSIONS.stream().map( extension -> basePath + "." + extension ) )
            .map( path -> ResourceKey.from( applicationKey, path ) );
    }

    private Set<String> descriptorNames( final ApplicationKey applicationKey, final Kind kind )
    {
        return new DescriptorKeyLocator( resourceService, kind.rootPath(), false ).findKeys( applicationKey )
            .stream()
            .map( DescriptorKey::getName )
            .collect( Collectors.toUnmodifiableSet() );
    }

    private Set<String> phrasesNames( final ApplicationKey applicationKey )
    {
        final String pattern = "^" + Pattern.quote( Kind.PHRASES.rootPath() ) + "/[^/]+\\.properties$";
        return resourceService.findFiles( applicationKey, pattern )
            .stream()
            .map( key -> nameWithoutExtension( key.getName() ) )
            .collect( Collectors.toUnmodifiableSet() );
    }

    private static String nameWithoutExtension( final String fileName )
    {
        final int dot = fileName.lastIndexOf( '.' );
        return dot > 0 ? fileName.substring( 0, dot ) : fileName;
    }
}
