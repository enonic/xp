package com.enonic.xp.app;

import com.google.common.io.ByteSource;


public interface ApplicationService
{
    Application getInstalledApplication( ApplicationKey key );

    Application get( ApplicationKey key );

    Applications getInstalledApplications();

    Applications list();

    boolean isLocalApplication( ApplicationKey key );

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
     * With {@link InstallGlobalApplicationParams#isForce()} such an application is installed over all the same. The installation is
     * refused with {@link ApplicationInstallException} when the jar is not an application that can be installed cluster-wide, or
     * when this cluster node has a local application of the same key or excludes the application by its application filter.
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
