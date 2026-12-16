package com.enonic.xp.web.vhost;

import java.util.Set;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * An id provider's settings on one virtual host mapping ({@code mapping.<name>.idProvider.<idp>.*}):
 * the flows it serves there, where its tokens are issued when that is elsewhere, and the audiences of other mappings
 * that it issues tokens for there. Read through
 * {@link VirtualHost#getIdProviders()}.
 */
@NullMarked
public final class VirtualHostIdProvider
{
    private final Set<String> flows;

    private final boolean allFlows;

    private final @Nullable String authorizationServer;

    private final Set<String> issuesFor;

    private VirtualHostIdProvider( final Builder builder )
    {
        this.flows = Set.copyOf( builder.flows );
        this.allFlows = builder.allFlows;
        this.authorizationServer = builder.authorizationServer;
        this.issuesFor = Set.copyOf( builder.issuesFor );
    }

    /**
     * A builder with no flows.
     */
    public static Builder create()
    {
        return new Builder();
    }

    /**
     * The flows configured for the id provider: XP's ({@link IdProviderFlow}) and any of the id
     * provider app's own. Empty means no restriction.
     */
    public Set<String> getFlows()
    {
        return flows;
    }

    /**
     * Whether the id provider serves a flow here. One of {@link IdProviderFlow#TOKEN_FLOWS} is served
     * when the flow list names it; any other flow is served unless the list leaves it out. The default
     * virtual host serves every flow.
     */
    public boolean serves( final String flow )
    {
        if ( allFlows )
        {
            return true;
        }
        return IdProviderFlow.TOKEN_FLOWS.contains( flow ) ? flows.contains( flow ) : flows.isEmpty() || flows.contains( flow );
    }

    /**
     * The authorization server (RFC 8414 issuer URL) that issues the tokens this mapping accepts for
     * the id provider, when the mapping does not issue them itself: the id provider's endpoints on
     * another mapping, {@code https://host/_/idprovider/<idp>}. Null when none is named.
     */
    public @Nullable String getAuthorizationServer()
    {
        return authorizationServer;
    }

    /**
     * Returns the audiences that the ID provider issues tokens for on this mapping in addition to the mapping itself
     * ({@code idProvider.<idp>.issuesFor}). Each is an audience that another mapping accepts, on this or another node:
     * an audience that the other mapping declares, or its URL. A URL also stands for the URLs below it.
     *
     * @return the audiences, empty if none is configured
     */
    public Set<String> getIssuesFor()
    {
        return issuesFor;
    }

    /**
     * Builds the settings, normally from the vhost configuration. Each value replaces the previous.
     */
    public static final class Builder
    {
        private Set<String> flows = Set.of();

        private boolean allFlows;

        private @Nullable String authorizationServer;

        private Set<String> issuesFor = Set.of();

        private Builder()
        {
        }

        /**
         * The flow list; empty (the default) for no restriction. See {@link #getFlows()}.
         */
        public Builder flows( final Set<String> flows )
        {
            this.flows = flows;
            return this;
        }

        /**
         * Serves every flow, {@link IdProviderFlow#TOKEN_FLOWS} included, as the default virtual host
         * does.
         */
        public Builder allFlows()
        {
            this.allFlows = true;
            return this;
        }

        /**
         * The authorization server issuing the id provider's tokens for this mapping. See
         * {@link #getAuthorizationServer()}.
         */
        public Builder authorizationServer( final @Nullable String authorizationServer )
        {
            this.authorizationServer = authorizationServer;
            return this;
        }

        /**
         * Sets the audiences of other mappings that the ID provider issues tokens for on this mapping. See
         * {@link #getIssuesFor()}.
         *
         * @param issuesFor the audiences
         * @return this builder
         */
        public Builder issuesFor( final Set<String> issuesFor )
        {
            this.issuesFor = issuesFor;
            return this;
        }

        /**
         * Builds the settings.
         */
        public VirtualHostIdProvider build()
        {
            return new VirtualHostIdProvider( this );
        }
    }
}
