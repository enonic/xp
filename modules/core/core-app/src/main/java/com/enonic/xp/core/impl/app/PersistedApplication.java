package com.enonic.xp.core.impl.app;

import java.time.Instant;
import java.util.Set;

import org.osgi.framework.VersionRange;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.enonic.xp.app.Application;
import com.enonic.xp.app.ApplicationDescriptor;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.config.ConfigBuilder;
import com.enonic.xp.config.Configuration;
import com.enonic.xp.node.Node;
import com.enonic.xp.schema.SchemaNodePropertyNames;
import com.enonic.xp.util.Version;

/**
 * The application served from its node on this cluster node: the codeless application, existing as nodes only, installed from a
 * jar without a manifest or created through {@link com.enonic.xp.app.ApplicationDescriptorService#createOrUpdate}, and the
 * application whose bundle is not installed here because the application filter of this cluster node excludes it. Either has a
 * persisted descriptor, and a schema once its cms descriptor is persisted, but no bundle here, hence no code, class loader or
 * configuration. The codeless application is always started, there is nothing to start or stop; the excluded application reports
 * the started state of the cluster, kept on its node. The version and system version range are the ones the persisted descriptor
 * declares, there is no manifest to read them from. The service creating it says whether this cluster node runs the application:
 * the codeless application the filter accepts does, the excluded application never.
 */
final class PersistedApplication
    implements Application
{
    private static final Logger LOG = LoggerFactory.getLogger( PersistedApplication.class );

    private static final Configuration EMPTY_CONFIG = ConfigBuilder.create().build();

    private final ApplicationKey key;

    private final ApplicationTimes times;

    private final Version version;

    private final VersionRange systemVersion;

    private final boolean codeless;

    private final boolean started;

    private final boolean onThisNode;

    PersistedApplication( final Node applicationNode, final boolean onThisNode )
    {
        this.onThisNode = onThisNode;
        this.key = ApplicationKey.from( applicationNode.name().toString() );
        this.codeless = !ApplicationHelper.hasBundle( applicationNode );
        this.started = this.codeless || Boolean.TRUE.equals( applicationNode.data().getBoolean( ApplicationPropertyNames.STARTED ) );
        this.times = ApplicationHelper.times( applicationNode ).orElseThrow();

        final ApplicationDescriptor descriptor = readDescriptor( applicationNode, this.key );
        this.version = descriptor != null
            ? Version.parseVersion( ApplicationHelper.toBundleVersion( "version", descriptor.getVersion() ).toString() )
            : Version.emptyVersion;
        this.systemVersion = descriptor != null ? systemVersionRange( descriptor ) : null;
    }

    // a descriptor that cannot be parsed declares no versions: it is reported where the descriptor itself is read
    private static ApplicationDescriptor readDescriptor( final Node applicationNode, final ApplicationKey key )
    {
        final String yaml = applicationNode.data().getString( SchemaNodePropertyNames.DESCRIPTOR );
        if ( yaml == null )
        {
            return null;
        }
        try
        {
            return YmlApplicationDescriptorParser.parse( yaml, key ).build();
        }
        catch ( final Exception e )
        {
            LOG.debug( "Unable to read the versions of application {} from its persisted descriptor", key, e );
            return null;
        }
    }

    private static VersionRange systemVersionRange( final ApplicationDescriptor descriptor )
    {
        return ApplicationHelper.toSystemVersionRange( descriptor.getMinSystemVersion(), descriptor.getMaxSystemVersion() );
    }

    @Override
    public ApplicationKey getKey()
    {
        return this.key;
    }

    @Override
    public Version getVersion()
    {
        return this.version;
    }

    @Override
    public String getSystemVersion()
    {
        return this.systemVersion != null ? this.systemVersion.toString() : null;
    }

    @Override
    public String getMaxSystemVersion()
    {
        return this.systemVersion != null && this.systemVersion.getRight() != null ? this.systemVersion.getRight().toString() : null;
    }

    @Override
    public String getMinSystemVersion()
    {
        return this.systemVersion != null ? this.systemVersion.getLeft().toString() : null;
    }

    @Override
    public ClassLoader getClassLoader()
    {
        return null;
    }

    @Override
    public Instant getInstalledTime()
    {
        return this.times.installed();
    }

    @Override
    public Instant getModifiedTime()
    {
        return this.times.modified();
    }

    @Override
    public Set<String> getCapabilities()
    {
        return Set.of();
    }

    @Override
    public boolean isStarted()
    {
        return this.started;
    }

    @Override
    public Configuration getConfig()
    {
        return EMPTY_CONFIG;
    }

    @Override
    public boolean isSystem()
    {
        return false;
    }

    @Override
    public boolean isLocal()
    {
        return false;
    }

    @Override
    public boolean isCodeless()
    {
        return this.codeless;
    }

    @Override
    public boolean isOnThisNode()
    {
        return this.onThisNode;
    }
}
