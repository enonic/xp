package com.enonic.xp.app;

import com.enonic.xp.exception.BaseException;

/**
 * Thrown when an application is refused by {@link ApplicationService#installGlobalApplication(InstallGlobalApplicationParams)}
 * because of what is installed or where: the jar is not an application or cannot be read, is a system application, declares in
 * its descriptor a version or system version range other than its manifest, or ships an invalid schema; a local application of
 * the same key exists on this cluster node; the application filter of this cluster node excludes the application. The message
 * tells which.
 */
public final class ApplicationInstallException
    extends BaseException
{
    /**
     * @param message why the application is refused
     */
    public ApplicationInstallException( final String message )
    {
        super( message );
    }

    /**
     * @param message why the application is refused
     * @param cause   the failure to read or parse the jar
     */
    public ApplicationInstallException( final String message, final Throwable cause )
    {
        super( cause, message );
    }
}
