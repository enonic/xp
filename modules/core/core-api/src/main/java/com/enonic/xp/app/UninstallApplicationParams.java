package com.enonic.xp.app;

import static java.util.Objects.requireNonNull;

/**
 * Parameters of {@link ApplicationService#uninstallApplication(UninstallApplicationParams)}.
 */
public final class UninstallApplicationParams
{
    private final ApplicationKey key;

    private final boolean force;

    private UninstallApplicationParams( final Builder builder )
    {
        this.key = builder.key;
        this.force = builder.force;
    }

    /**
     * @return a builder of the parameters
     */
    public static Builder create()
    {
        return new Builder();
    }

    /**
     * @return the application to uninstall
     */
    public ApplicationKey getKey()
    {
        return key;
    }

    /**
     * @return {@code true} to uninstall an application the uninstallation is refused for otherwise, see
     * {@link ApplicationConflictException}
     */
    public boolean isForce()
    {
        return force;
    }

    /**
     * Builder of {@link UninstallApplicationParams}.
     */
    public static final class Builder
    {
        private ApplicationKey key;

        private boolean force;

        private Builder()
        {
        }

        /**
         * @param key the application to uninstall, required
         * @return this builder
         */
        public Builder key( final ApplicationKey key )
        {
            this.key = key;
            return this;
        }

        /**
         * @param force {@code true} to uninstall an application the uninstallation is refused for otherwise, see
         *              {@link ApplicationConflictException}; {@code false} by default
         * @return this builder
         */
        public Builder force( final boolean force )
        {
            this.force = force;
            return this;
        }

        /**
         * @return the parameters
         */
        public UninstallApplicationParams build()
        {
            requireNonNull( key, "key is required" );
            return new UninstallApplicationParams( this );
        }
    }
}
