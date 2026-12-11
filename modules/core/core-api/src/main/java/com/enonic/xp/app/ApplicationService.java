package com.enonic.xp.app;

import com.google.common.io.ByteSource;


public interface ApplicationService
{
    Application getInstalledApplication( ApplicationKey key );

    Application get( ApplicationKey key );

    Applications getInstalledApplications();

    Applications list();

    boolean isLocalApplication( ApplicationKey key );

    /**
     * Returns whether this cluster node runs the application: it is installed here, or the application filter of this node
     * accepts it. An application the filter excludes is listed from its node, with its descriptor and icon, but is neither
     * started nor stopped here, and a codeless one the filter excludes serves its schema on the other cluster nodes only.
     *
     * @return {@code true} when this cluster node runs the application
     */
    boolean isPermittedApplication( ApplicationKey key );

    void startApplication( ApplicationKey key );

    void stopApplication( ApplicationKey key );

    /**
     * Installs the application cluster-wide without {@code force}, see {@link #installGlobalApplication(InstallGlobalApplicationParams)}.
     *
     * @deprecated Use {@link #installGlobalApplication(InstallGlobalApplicationParams)}. Scheduled for removal.
     */
    @Deprecated
    Application installGlobalApplication( ByteSource byteSource );

    /**
     * Installs the application cluster-wide from its jar: a bundle, or a codeless application (a jar without a manifest, holding
     * the application descriptor and schema). Installed over an application of the same key, it replaces the persisted descriptor
     * and schema. The installation is refused with {@link ApplicationConflictException} when the application in place is
     * codeless, or when its schema was modified through the schema service after it was installed: the modifications are lost.
     * With {@link InstallGlobalApplicationParams#isForce()} such an application is installed over all the same.
     *
     * @return the installed application
     */
    Application installGlobalApplication( InstallGlobalApplicationParams params );

    Application installLocalApplication( ByteSource byteSource );

    /**
     * Uninstalls the application without {@code force}, see {@link #uninstallApplication(UninstallApplicationParams)}.
     *
     * @deprecated Use {@link #uninstallApplication(UninstallApplicationParams)}. Scheduled for removal.
     */
    @Deprecated
    void uninstallApplication( ApplicationKey key );

    /**
     * Uninstalls the application cluster-wide, removing its bundle and its nodes: the persisted descriptor, icon and schema.
     * The uninstallation is refused with {@link ApplicationConflictException} when the application is codeless, existing as
     * nodes only, or when its schema was modified through the schema service after it was installed: the modifications are
     * lost. With {@link UninstallApplicationParams#isForce()} such an application is uninstalled all the same.
     */
    void uninstallApplication( UninstallApplicationParams params );

    void uninstallLocalApplication( ApplicationKey key );

    void installAllStoredApplications();
}
