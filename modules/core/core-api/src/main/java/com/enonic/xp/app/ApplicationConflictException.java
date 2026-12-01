package com.enonic.xp.app;

import com.enonic.xp.exception.BaseException;

/**
 * Thrown when installing over or uninstalling an application is refused because the operation removes something that exists
 * as nodes only: the descriptor and schema of a codeless application, or the schema of an application modified after it was
 * installed. The same operation requested with {@code force} is carried out, see
 * {@link ApplicationService#installGlobalApplication(InstallGlobalApplicationParams)} and
 * {@link ApplicationService#uninstallApplication(UninstallApplicationParams)}.
 */
public final class ApplicationConflictException
    extends BaseException
{
    private final ApplicationKey key;

    /**
     * @param key     the application the operation was refused for
     * @param message what was refused and why
     */
    public ApplicationConflictException( final ApplicationKey key, final String message )
    {
        super( message );
        this.key = key;
    }

    /**
     * @return the application the operation was refused for
     */
    public ApplicationKey getKey()
    {
        return key;
    }
}
