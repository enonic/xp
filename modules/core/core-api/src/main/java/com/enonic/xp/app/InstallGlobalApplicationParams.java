package com.enonic.xp.app;

import com.google.common.io.ByteSource;

import static java.util.Objects.requireNonNull;

/**
 * Parameters of {@link ApplicationService#installGlobalApplication(InstallGlobalApplicationParams)}.
 */
public final class InstallGlobalApplicationParams
{
    private final ByteSource byteSource;

    private final boolean force;

    private InstallGlobalApplicationParams( final Builder builder )
    {
        this.byteSource = builder.byteSource;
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
     * @return the jar of the application
     */
    public ByteSource getByteSource()
    {
        return byteSource;
    }

    /**
     * @return {@code true} to install over an application the installation is refused for otherwise, see
     * {@link ApplicationConflictException}
     */
    public boolean isForce()
    {
        return force;
    }

    /**
     * Builder of {@link InstallGlobalApplicationParams}.
     */
    public static final class Builder
    {
        private ByteSource byteSource;

        private boolean force;

        private Builder()
        {
        }

        /**
         * @param byteSource the jar of the application, required
         * @return this builder
         */
        public Builder byteSource( final ByteSource byteSource )
        {
            this.byteSource = byteSource;
            return this;
        }

        /**
         * @param force {@code true} to install over an application the installation is refused for otherwise, see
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
        public InstallGlobalApplicationParams build()
        {
            requireNonNull( byteSource, "byteSource is required" );
            return new InstallGlobalApplicationParams( this );
        }
    }
}
