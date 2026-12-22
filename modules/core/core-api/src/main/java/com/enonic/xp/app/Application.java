package com.enonic.xp.app;

import java.time.Instant;
import java.util.Set;

import com.enonic.xp.config.Configuration;
import com.enonic.xp.util.Version;

/**
 * An application installed in XP.
 */
public interface Application
{
    /**
     * Returns the key identifying the application.
     *
     * @return the application key
     */
    ApplicationKey getKey();

    /**
     * Returns the version of the application.
     *
     * @return the application version
     */
    Version getVersion();

    /**
     * Returns the range of XP versions the application declares itself compatible with, for example {@code [7.0.0,8.0.0)}.
     *
     * @return the system version range, or {@code null} when the application declares none
     */
    String getSystemVersion();

    /**
     * Returns the upper bound of the XP version range the application declares itself compatible with.
     *
     * @return the maximum system version, or {@code null} when the range has no upper bound or the application declares none
     */
    String getMaxSystemVersion();

    /**
     * Returns the lower bound of the XP version range the application declares itself compatible with.
     *
     * @return the minimum system version, or {@code null} when the application declares none
     */
    String getMinSystemVersion();

    /**
     * Returns the class loader loading the classes and resources of the application.
     * <p>
     * An application without a bundle on this cluster node has none: a {@link #isCodeless() codeless} application, and an
     * application the application filter of this node excludes.
     *
     * @return the application class loader, or {@code null} when the application has no bundle on this cluster node
     */
    ClassLoader getClassLoader();

    /**
     * Returns the time the application was last installed or created.
     *
     * @return the install time
     */
    Instant getInstalledTime();

    /**
     * Returns the time the application was last installed or created, or its schema, descriptor or icon was last changed
     * through the schema and application descriptor services, whichever is later. Equal to {@link #getInstalledTime()} until
     * the first change.
     *
     * @return the modification time
     */
    Instant getModifiedTime();

    /**
     * Returns the capabilities the application declares in its manifest.
     *
     * @return the declared capabilities, empty when the application declares none
     */
    Set<String> getCapabilities();

    /**
     * Returns whether the application is started. Returns the local state if the application runs on this cluster node, or the
     * cluster-wide state if the application is excluded by this node's application filter (see {@link #isOnThisNode()}).
     * <p>
     * A started application serves its code and resources on every node that runs it.
     *
     * @return {@code true} when the application is started
     */
    boolean isStarted();

    /**
     * Returns the configuration of the application, read from its configuration file.
     *
     * @return the application configuration
     */
    Configuration getConfig();

    /**
     * Returns whether the application is a system application shipped with XP. The schema and the application descriptor
     * of a system application cannot be modified through the schema and application descriptor services.
     *
     * @return {@code true} for a system application
     */
    boolean isSystem();

    /**
     * Returns whether the application is a local application: one deployed from the deploy directory of this node only.
     * The schema and the application descriptor of a local application cannot be modified through the schema and application
     * descriptor services.
     *
     * @return {@code true} for a local application
     */
    boolean isLocal();

    /**
     * Returns whether the application is codeless: an application without code, created through
     * {@link ApplicationDescriptorService#createOrUpdate}. A codeless application is always started and can neither be started
     * nor stopped.
     *
     * @return {@code true} for a codeless application
     */
    boolean isCodeless();

    /**
     * Returns whether the application runs on this cluster node. An application the application filter of this node excludes
     * does not run here and cannot be started on this node.
     *
     * @return {@code true} when the application runs on this cluster node
     */
    boolean isOnThisNode();
}
