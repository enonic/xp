package com.enonic.xp.core.impl.export;

import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.google.common.io.CharSource;

import com.enonic.xp.context.Context;
import com.enonic.xp.context.ContextAccessor;
import com.enonic.xp.context.ContextBuilder;
import com.enonic.xp.core.impl.export.reader.ExportReader;
import com.enonic.xp.core.impl.export.validator.ContentImportValidator;
import com.enonic.xp.core.impl.export.validator.ImportValidator;
import com.enonic.xp.core.impl.export.xml.XmlException;
import com.enonic.xp.core.impl.export.xml.XmlNodeParser;
import com.enonic.xp.core.impl.export.xml.XsltTransformer;
import com.enonic.xp.core.internal.FileNames;
import com.enonic.xp.core.internal.orderkey.OrderKeyCodec;
import com.enonic.xp.data.Property;
import com.enonic.xp.data.PropertyTree;
import com.enonic.xp.data.ValueTypes;
import com.enonic.xp.export.ImportNodeException;
import com.enonic.xp.export.NodeImportListener;
import com.enonic.xp.export.NodeImportResult;
import com.enonic.xp.index.ChildOrder;
import com.enonic.xp.node.BinaryAttachment;
import com.enonic.xp.node.BinaryAttachments;
import com.enonic.xp.node.CreateNodeParams;
import com.enonic.xp.node.EnumerateNodesParams;
import com.enonic.xp.node.ImportNodeParams;
import com.enonic.xp.node.ImportNodeResult;
import com.enonic.xp.node.InsertManualStrategy;
import com.enonic.xp.node.Node;
import com.enonic.xp.node.NodeId;
import com.enonic.xp.node.NodePath;
import com.enonic.xp.node.NodeService;
import com.enonic.xp.node.RefreshMode;
import com.enonic.xp.node.SortNodeParams;
import com.enonic.xp.node.VersionAttributesResolver;
import com.enonic.xp.security.RoleKeys;
import com.enonic.xp.security.auth.AuthenticationInfo;
import com.enonic.xp.util.BinaryReference;
import com.enonic.xp.vfs.VirtualFile;
import com.enonic.xp.vfs.VirtualFilePath;
import com.enonic.xp.vfs.VirtualFilePaths;

import static com.enonic.xp.core.impl.export.ExportConstants.BINARY_FOLDER;
import static com.enonic.xp.core.impl.export.ExportConstants.KEYLESS_ORDER_ENTRY;
import static com.enonic.xp.core.impl.export.ExportConstants.NODE_XML_EXPORT_NAME;
import static com.enonic.xp.core.impl.export.ExportConstants.ORDER_EXPORT_NAME;
import static com.enonic.xp.core.impl.export.ExportConstants.ORDER_KEYS_EXPORT_NAME;
import static com.enonic.xp.core.impl.export.ExportConstants.SYSTEM_FOLDER_NAME;

public final class NodeImporter
{
    private static final Long IMPORT_NODE_ORDER_START_VALUE = 0L;

    private static final Long IMPORT_NODE_ORDER_SPACE = (long) Integer.MAX_VALUE;

    private final NodePath importRoot;

    private final NodeService nodeService;

    private final VirtualFile exportRoot;

    private final ExportReader exportReader = new ExportReader();

    private final NodeImportResult.Builder result = NodeImportResult.create();

    private final boolean importNodeIds;

    private final boolean importPermissions;

    private final Set<ImportValidator> importValidators = Set.of( new ContentImportValidator() );

    private final XsltTransformer transformer;

    private final NodeImportListener nodeImportListener;

    private final VersionAttributesResolver versionAttributesResolver;

    private final OrderKeyCodec orderKeyCodec = new OrderKeyCodec();

    private NodeImporter( final Builder builder )
    {
        this.nodeService = builder.nodeService;
        this.exportRoot = builder.exportRoot;
        this.importRoot = builder.importRoot;
        this.importNodeIds = builder.importNodeIds;
        this.importPermissions = builder.importPermissions;
        this.transformer = builder.xslt != null ? XsltTransformer.create( builder.xslt.getByteSource(), builder.xsltParams ) : null;
        this.nodeImportListener = builder.nodeImportListener;
        this.versionAttributesResolver = builder.versionAttributesResolver;
    }

    public static Builder create()
    {
        return new Builder();
    }

    public NodeImportResult execute()
    {
        if ( nodeImportListener != null )
        {
            nodeImportListener.resolved( exportReader.getNodeFileCount( exportRoot ) );
        }

        if ( !isNodeFolder( this.exportRoot ) )
        {
            importFromDirectoryLayout( this.exportRoot );
        }
        else
        {
            // Export root contains a node definition - should be created as the node
            // given as importRoot
            verifyImportRoot();
            processNodeFolder( this.exportRoot, ProcessNodeSettings.create().build() );
        }

        nodeService.refresh( RefreshMode.ALL );

        return this.result.build();
    }

    private void importFromDirectoryLayout( final VirtualFile parentFolder )
    {
        final Stream<VirtualFile> children = this.exportReader.getChildren( parentFolder );

        children.forEach( ( child ) -> processNodeFolder( child, ProcessNodeSettings.create().build() ) );
    }

    private void importFromManualOrder( final VirtualFile nodeFolder )
    {
        final List<String> childNames;

        try
        {
            final List<String> relativeChildNames = processBinarySource( nodeFolder );
            childNames = getChildrenAbsolutePaths( nodeFolder, relativeChildNames );
        }
        catch ( Exception e )
        {
            result.addError( "Not able to import nodes by manual order, using default ordering", e );
            importFromDirectoryLayout( nodeFolder );
            return;
        }

        long currentManualOrderValue = IMPORT_NODE_ORDER_START_VALUE;

        for ( final String childName : childNames )
        {
            final VirtualFile child = nodeFolder.resolve( VirtualFilePaths.from( childName, "/" ) );

            final ProcessNodeSettings processNodeSettings = ProcessNodeSettings.create()
                .insertManualStrategy( InsertManualStrategy.MANUAL )
                .manualOrderValue( currentManualOrderValue )
                .build();

            if ( child != null && child.exists() )
            {
                processNodeFolder( child, processNodeSettings );
            }

            currentManualOrderValue -= IMPORT_NODE_ORDER_SPACE;
        }
    }

    private void importFromOrderKeys( final VirtualFile nodeFolder, final ImportedNode parent )
    {
        if ( exportReader.getChildren( nodeFolder ).findAny().isEmpty() )
        {
            return;
        }

        final List<String> childNames;

        try
        {
            final List<String> relativeChildNames = processBinarySource( nodeFolder );
            childNames = getChildrenAbsolutePaths( nodeFolder, relativeChildNames );
        }
        catch ( Exception e )
        {
            result.addError( "Not able to import nodes by manual order, using default ordering", e );
            importFromDirectoryLayout( nodeFolder );
            return;
        }

        final List<String> archivedKeys = readArchivedOrderKeys( nodeFolder, parent, childNames.size() );
        String previousKey = null;

        for ( int i = 0; i < childNames.size(); i++ )
        {
            final VirtualFile child = nodeFolder.resolve( VirtualFilePaths.from( childNames.get( i ), "/" ) );

            if ( child != null && child.exists() )
            {
                final String archivedKey = archivedKeys.isEmpty() ? KEYLESS_ORDER_ENTRY : archivedKeys.get( i );
                final Node imported = processNodeFolder( child, ProcessNodeSettings.create()
                    .orderByKeys( true )
                    .orderKeyAnchor( previousKey )
                    .archivedOrderKey( KEYLESS_ORDER_ENTRY.equals( archivedKey ) ? null : archivedKey )
                    .build() );

                if ( imported != null && imported.getOrderKey() != null )
                {
                    previousKey = imported.getOrderKey();
                }
            }
        }
    }

    private List<String> readArchivedOrderKeys( final VirtualFile nodeFolder, final ImportedNode parent, final int childCount )
    {
        final VirtualFile keysFile = nodeFolder.resolve( nodeFolder.getPath().join( SYSTEM_FOLDER_NAME, ORDER_KEYS_EXPORT_NAME ) );
        if ( !keysFile.exists() || ( !parent.childrenKnownEmpty() && !isDestinationEmpty( parent.node().path() ) ) )
        {
            return List.of();
        }

        try
        {
            final List<String> keys = keysFile.getCharSource().readLines();
            if ( keys.size() != childCount )
            {
                throw new ImportNodeException( "The order keys must match the number of children at " + nodeFolder.getPath() );
            }
            keys.stream().filter( key -> !KEYLESS_ORDER_ENTRY.equals( key ) ).forEach( OrderKeyCodec::requireValidKey );
            return keys;
        }
        catch ( Exception e )
        {
            result.addError( "Could not restore archived order keys at " + nodeFolder.getPath(), e );
            return List.of();
        }
    }

    private List<String> getChildrenAbsolutePaths( final VirtualFile parent, final List<String> childNames )
    {
        final List<String> children = new ArrayList<>();

        for ( final String childName : childNames )
        {
            final VirtualFilePath join = parent.getPath().join( childName );
            children.add( join.getPath() );
        }

        return children;
    }

    private Node processNodeFolder( final VirtualFile nodeFolder, final ProcessNodeSettings processNodeSettings )
    {
        ImportedNode imported = null;
        try
        {
            imported = processNodeSource( nodeFolder, processNodeSettings );
        }
        catch ( Exception e )
        {
            result.addError( "Could not import node in folder [" + nodeFolder.getPath().getPath() + "]: " + e.getMessage(), e );
        }

        try
        {
            if ( imported == null )
            {
                importFromDirectoryLayout( nodeFolder );
            }
            else if ( imported.node().getChildOrder().isManualOrder() )
            {
                importFromManualOrder( nodeFolder );
            }
            else if ( imported.node().getChildOrder().isOrderKeyOrder() )
            {
                importFromOrderKeys( nodeFolder, imported );
            }
            else
            {
                importFromDirectoryLayout( nodeFolder );
            }
        }
        catch ( Exception e )
        {
            result.addError( "Error when parsing children of " + nodeFolder.getPath(), e );
        }

        return imported == null ? null : imported.node();
    }

    private boolean isNodeFolder( final VirtualFile folder )
    {
        return folder.resolve( folder.getPath().join( "_" ) ).exists();
    }

    private @Nullable ImportedNode processNodeSource( final VirtualFile nodeFolder, final ProcessNodeSettings settings )
    {
        final VirtualFile nodeSource = nodeFolder.resolve( nodeFolder.getPath().join( SYSTEM_FOLDER_NAME, NODE_XML_EXPORT_NAME ) );

        if ( !nodeSource.exists() )
        {
            throw new ImportNodeException( "Missing node source, expected at: " + nodeSource.getPath() );
        }

        final CharSource nodeCharSource;
        try
        {
            nodeCharSource = transformer == null
                ? nodeSource.getCharSource()
                : CharSource.wrap( this.transformer.transform( nodeSource.getCharSource() ) );
        }
        catch ( Exception e )
        {
            throw new ImportNodeException( "Error during XSLT pre-processing for node in '" + nodeSource.getUrl() + "'", e );
        }

        final Node.Builder newNodeBuilder = Node.create();
        try
        {
            final XmlNodeParser parser = new XmlNodeParser();
            parser.builder( newNodeBuilder );
            parser.source( nodeCharSource );
            parser.parse();
        }
        catch ( final Exception e )
        {
            throw new XmlException( e, "Could not load source node [" + nodeSource.getUrl() + "]: " );
        }

        final Node newNode = newNodeBuilder.build();

        final NodePath importNodePath = NodeImportPathResolver.resolveNodeImportPath( nodeFolder, this.exportRoot, this.importRoot );

        //if node is root, then allow import only if importNodePath is also root
        if ( newNode.isRoot() )
        {
            if ( !importNodePath.isRoot() )
            {
                throw new ImportNodeException( "Cannot import root node to non-root location: " + importNodePath );
            }

            final Node destinationRoot = nodeService.getByPath( importNodePath );
            final ChildOrder archivedOrder = newNode.getChildOrder();
            if ( archivedOrder != null && archivedOrder.isOrderKeyOrder() && destinationRoot != null &&
                !archivedOrder.equals( destinationRoot.getChildOrder() ) && isDestinationEmpty( importNodePath ) )
            {
                final Node orderedRoot = nodeService.sort( SortNodeParams.create()
                                                            .nodeId( destinationRoot.id() )
                                                            .childOrder( archivedOrder )
                                                            .versionAttributesResolver( versionAttributesResolver )
                                                            .build() ).getNode();
                if ( nodeImportListener != null )
                {
                    nodeImportListener.nodeImported( 1 );
                }
                result.updated( importNodePath );
                return new ImportedNode( orderedRoot, true );
            }

            if ( nodeImportListener != null )
            {
                nodeImportListener.nodeSkipped( 1 );
            }

            result.skipped( importNodePath );

            return destinationRoot == null ? null : new ImportedNode( destinationRoot, false );
        }
        else
        {
            final ImportNodeResult importNodeResult = importNode( nodeFolder, settings, newNode, importNodePath );

            if ( nodeImportListener != null )
            {
                nodeImportListener.nodeImported( 1 );
            }
            if ( importNodeResult.isPreExisting() )
            {
                result.updated( importNodeResult.getNode().path() );
            }
            else
            {
                result.added( importNodeResult.getNode().path() );
            }

            return new ImportedNode( importNodeResult.getNode(), !importNodeResult.isPreExisting() );
        }
    }

    private boolean isDestinationEmpty( final NodePath parentPath )
    {
        nodeService.refresh( RefreshMode.STORAGE );
        final Context context = ContextAccessor.current();
        return ContextBuilder.from( context )
            .authInfo( AuthenticationInfo.copyOf( context.getAuthInfo() ).principals( RoleKeys.ADMIN ).build() )
            .build()
            .callWith( () -> nodeService.enumerate( EnumerateNodesParams.create().parentPath( parentPath ).batchSize( 1 ).build() )
                .getEntries().isEmpty() );
    }

    @NullMarked
    private record ImportedNode(Node node, boolean childrenKnownEmpty)
    {
    }

    private ImportNodeResult importNode( final VirtualFile nodeFolder, final ProcessNodeSettings processNodeSettings,
                                         final Node serializedNode, final NodePath importNodePath )
    {
        final BinaryAttachments binaryAttachments = processBinaryAttachments( nodeFolder, serializedNode );

        Node importNode = ImportNodeFactory.create()
            .importNodeIds( this.importNodeIds )
            .importPermissions( this.importPermissions )
            .serializedNode( serializedNode )
            .importPath( importNodePath )
            .manualOrderValue( processNodeSettings.getInsertManualStrategy() == InsertManualStrategy.MANUAL
                                   ? processNodeSettings.getManualOrderValue()
                                   : null )
            .build()
            .execute();

        if ( processNodeSettings.isOrderByKeys() )
        {
            final NodeId nodeId = importNode.id() != null ? importNode.id() : new NodeId();
            final String anchor = processNodeSettings.getOrderKeyAnchor();
            final String archivedKey = processNodeSettings.getArchivedOrderKey();
            final String orderKey = archivedKey != null ? archivedKey : anchor == null
                ? orderKeyCodec.initial( Instant.now(), nodeId.toString() ) : orderKeyCodec.after( anchor, nodeId.toString() );
            importNode = Node.create( importNode ).id( nodeId ).orderKey( orderKey ).build();
        }

        final ImportNodeParams importNodeParams = ImportNodeParams.create()
            .importNode( importNode )
            .binaryAttachments( binaryAttachments )
            .insertManualStrategy( processNodeSettings.getInsertManualStrategy() )
            .importPermissions( this.importPermissions )
            .importPermissionsOnCreate( this.importPermissions )
            .versionAttributesResolver( this.versionAttributesResolver )
            .build();

        return this.nodeService.importNode( importNodeParams );
    }

    private List<String> processBinarySource( final VirtualFile nodeFolder )
        throws Exception
    {
        final VirtualFile orderFile = nodeFolder.resolve( nodeFolder.getPath().join( SYSTEM_FOLDER_NAME, ORDER_EXPORT_NAME ) );
        if ( !orderFile.exists() )
        {
            throw new ImportNodeException( "Parent has manual ordering of children, expected at:" + orderFile.getPath() );
        }

        return orderFile.getCharSource().readLines();
    }

    private BinaryAttachments processBinaryAttachments( final VirtualFile nodeFile, final Node newNode )
    {
        final PropertyTree data = newNode.data();

        final List<Property> binaryReferences = data.getProperties( ValueTypes.BINARY_REFERENCE );

        if ( binaryReferences.isEmpty() )
        {
            return BinaryAttachments.empty();
        }

        final BinaryAttachments.Builder builder = BinaryAttachments.create();

        for ( final Property binaryReference : binaryReferences )
        {
            addBinary( nodeFile, builder, binaryReference );
        }

        return builder.build();
    }

    private void addBinary( final VirtualFile nodeFile, final BinaryAttachments.Builder builder, final Property binaryRefProperty )
    {
        final BinaryReference binaryReference = binaryRefProperty.getBinaryReference();

        try
        {
            final VirtualFile binary = tryFindBinaryFile( nodeFile, binaryReference );

            builder.add( new BinaryAttachment( binaryReference, binary.getByteSource() ) );

            result.addBinary( binary.getPath().getPath(), binaryReference );
        }
        catch ( Exception e )
        {
            result.addError( "Error processing binary, skip", e );
        }
    }

    private VirtualFile tryFindBinaryFile( final VirtualFile nodeFile, final BinaryReference binaryReference )
    {
        final String binaryReferenceAsString = binaryReference.toString();

        if ( !FileNames.isSafeFileName( Normalizer.normalize( binaryReferenceAsString, Normalizer.Form.NFC ) ) )
        {
            throw new ImportNodeException( "Invalid binary reference: " + binaryReferenceAsString );
        }

        final VirtualFile binaryOriginal =
            nodeFile.resolve( nodeFile.getPath().join( SYSTEM_FOLDER_NAME, BINARY_FOLDER, binaryReferenceAsString ) );

        if ( binaryOriginal.exists() )
        {
            return binaryOriginal;
        }

        // There is a chance that binaryReference is stored with UTF-8-MAC encoding (NFD-ish),
        // but export contains corresponding file with NFC coded filename
        final VirtualFile binaryNfc = nodeFile.resolve( nodeFile.getPath()
                                                            .join( SYSTEM_FOLDER_NAME, BINARY_FOLDER,
                                                                   Normalizer.normalize( binaryReferenceAsString, Normalizer.Form.NFC ) ) );
        if ( binaryNfc.exists() )
        {
            return binaryNfc;
        }

        throw new ImportNodeException( "Missing binary source, expected at: " + binaryOriginal.getPath() );
    }

    private void verifyImportRoot()
    {
        if ( importRoot.isRoot() )
        {
            return;
        }

        final Node importRoot = nodeService.getByPath( this.importRoot );

        if ( importRoot == null )
        {
            throw new ImportNodeException( "Import root '" + this.importRoot + "' not found" );
        }
    }

    private CreateNodeParams validateImportData( final CreateNodeParams createNodeParams )
    {
        CreateNodeParams validatedCreateNodeParams = createNodeParams;

        for ( final ImportValidator validator : this.importValidators )
        {
            if ( validator.canHandle( createNodeParams ) )
            {
                validatedCreateNodeParams = validator.ensureValid( validatedCreateNodeParams );
            }
        }
        return validatedCreateNodeParams;
    }

    public static final class Builder
    {
        private NodePath importRoot;

        private NodeService nodeService;

        private VirtualFile exportRoot;

        private boolean importNodeIds = true;

        private boolean importPermissions = true;

        private VirtualFile xslt;

        private Map<String, Object> xsltParams;

        private NodeImportListener nodeImportListener;

        private VersionAttributesResolver versionAttributesResolver;

        private Builder()
        {
        }

        public Builder targetNodePath( NodePath nodePath )
        {
            this.importRoot = nodePath;
            return this;
        }

        public Builder sourceDirectory( VirtualFile exportRoot )
        {
            this.exportRoot = exportRoot;
            return this;
        }

        public Builder nodeService( NodeService nodeService )
        {
            this.nodeService = nodeService;
            return this;
        }

        public Builder importNodeIds( final boolean importNodeIds )
        {
            this.importNodeIds = importNodeIds;
            return this;
        }

        public Builder importPermissions( final boolean importPermissions )
        {
            this.importPermissions = importPermissions;
            return this;
        }

        public Builder xslt( final VirtualFile xslt )
        {
            this.xslt = xslt;
            return this;
        }

        public Builder xsltParams( final Map<String, Object> xsltParams )
        {
            this.xsltParams = xsltParams;
            return this;
        }

        public Builder xsltParam( final String paramName, final Object paramValue )
        {
            if ( this.xsltParams == null )
            {
                this.xsltParams = new HashMap<>();
            }
            this.xsltParams.put( paramName, paramValue );
            return this;
        }

        public Builder nodeImportListener( final NodeImportListener nodeImportListener )
        {
            this.nodeImportListener = nodeImportListener;
            return this;
        }

        public Builder versionAttributesResolver( final VersionAttributesResolver versionAttributesResolver )
        {
            this.versionAttributesResolver = versionAttributesResolver;
            return this;
        }

        public NodeImporter build()
        {
            return new NodeImporter( this );
        }
    }

}
