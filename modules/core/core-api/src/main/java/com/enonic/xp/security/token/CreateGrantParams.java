package com.enonic.xp.security.token;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;

import com.enonic.xp.annotation.PublicApi;
import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.security.PrincipalKey;
import com.enonic.xp.security.RoleRestriction;

import static com.google.common.base.Preconditions.checkArgument;
import static java.util.Objects.requireNonNull;

/**
 * What a user approved; see {@link Grant} for each field. The caller has already checked the
 * approval against what may be granted.
 */
@PublicApi
@NullMarked
public final class CreateGrantParams
{
    private final PrincipalKey subject;

    private final String clientId;

    private final ImmutableSet<String> audience;

    private final ImmutableMap<String, ApplicationKey> scope;

    private final RoleRestriction restriction;

    private final @Nullable Duration ttl;

    private final @Nullable String keyThumbprint;

    private CreateGrantParams( final Builder builder )
    {
        this.subject = requireNonNull( builder.subject, "subject is required" );
        checkArgument( this.subject.isUser(), "subject must be a user: %s", this.subject );
        this.clientId = requireNonNull( builder.clientId, "clientId is required" );
        checkArgument( !this.clientId.isBlank(), "clientId must not be blank" );
        this.audience = builder.audience.build();
        this.scope = ImmutableMap.copyOf( builder.scope );
        this.restriction = builder.restriction;
        this.ttl = builder.ttl;
        checkArgument( ttl == null || ( !ttl.isNegative() && !ttl.isZero() ), "ttl must be positive: %s", ttl );
        this.keyThumbprint = builder.keyThumbprint;
        checkArgument( this.keyThumbprint == null || !this.keyThumbprint.isBlank(), "keyThumbprint must not be blank" );
    }

    /**
     * The user who approved the grant.
     */
    public PrincipalKey getSubject()
    {
        return subject;
    }

    /**
     * The client the grant is for, as the client named itself. Any value is accepted: XP has no
     * client registry yet.
     */
    public String getClientId()
    {
        return clientId;
    }

    /**
     * The audience names approved; empty for none.
     */
    public Set<String> getAudience()
    {
        return audience;
    }

    /**
     * The scopes approved; empty for none.
     */
    public Set<String> getScope()
    {
        return scope.keySet();
    }

    /**
     * Returns the application of each approved scope. The scopes of XP belong to {@link ApplicationKey#SYSTEM}.
     *
     * @return the application of each approved scope, by scope identifier
     */
    public Map<String, ApplicationKey> getScopeApplications()
    {
        return scope;
    }

    /**
     * The role restriction approved.
     */
    public RoleRestriction getRestriction()
    {
        return restriction;
    }

    /**
     * How long the grant lives, or null for the configured default.
     */
    public @Nullable Duration getTtl()
    {
        return ttl;
    }

    /**
     * The JWK SHA-256 thumbprint of the key to bind the grant to (RFC 9449), or null for a grant
     * any holder of its tokens can use.
     */
    public @Nullable String getKeyThumbprint()
    {
        return keyThumbprint;
    }

    /**
     * A builder; the subject is required.
     */
    public static Builder create()
    {
        return new Builder();
    }

    /**
     * Builds the params. Audiences and scopes accumulate across calls; other values replace.
     */
    public static final class Builder
    {
        private @Nullable PrincipalKey subject;

        private @Nullable String clientId;

        private final ImmutableSet.Builder<String> audience = ImmutableSet.builder();

        private final Map<String, ApplicationKey> scope = new LinkedHashMap<>();

        private RoleRestriction restriction = RoleRestriction.none();

        private @Nullable Duration ttl;

        private @Nullable String keyThumbprint;

        private Builder()
        {
        }

        /**
         * The user who approved the grant. Required, and must be a user key.
         */
        public Builder subject( final PrincipalKey subject )
        {
            this.subject = subject;
            return this;
        }

        /**
         * The client the grant is for, as it identified itself. Required and not blank.
         */
        public Builder clientId( final String clientId )
        {
            this.clientId = clientId;
            return this;
        }

        /**
         * Adds approved audience names.
         */
        public Builder audience( final Iterable<String> audience )
        {
            this.audience.addAll( audience );
            return this;
        }

        /**
         * Adds approved audience names.
         */
        public Builder audience( final String... audience )
        {
            this.audience.add( audience );
            return this;
        }

        /**
         * Adds approved scopes of XP. An identifier added before keeps its application.
         *
         * @throws IllegalArgumentException when a scope is not a {@link ScopeNames scope name}
         */
        public Builder scope( final Iterable<String> scope )
        {
            scope.forEach( s -> this.scope.putIfAbsent( ScopeNames.checkScope( s ), ApplicationKey.SYSTEM ) );
            return this;
        }

        /**
         * Adds approved scopes of XP. An identifier added before keeps its application.
         *
         * @throws IllegalArgumentException when a scope is not a {@link ScopeNames scope name}
         */
        public Builder scope( final String... scope )
        {
            return scope( List.of( scope ) );
        }

        /**
         * Adds approved scopes of applications. An identifier added before as a scope of XP becomes the scope of the
         * specified application.
         *
         * @param scopeApplications the application of each scope, by scope identifier
         * @return this builder
         * @throws IllegalArgumentException if an identifier is not a {@link ScopeNames scope name}
         */
        public Builder scopeApplications( final Map<String, ApplicationKey> scopeApplications )
        {
            scopeApplications.forEach( ( id, application ) -> this.scope.put( ScopeNames.checkScope( id ), application ) );
            return this;
        }

        /**
         * The role restriction approved; none by default.
         */
        public Builder restriction( final RoleRestriction restriction )
        {
            this.restriction = restriction;
            return this;
        }

        /**
         * How long the grant lives; null (the default) for the configured default.
         */
        public Builder ttl( final @Nullable Duration ttl )
        {
            this.ttl = ttl;
            return this;
        }

        /**
         * The JWK SHA-256 thumbprint of the key to bind the grant to; null (the default) for none.
         */
        public Builder keyThumbprint( final @Nullable String keyThumbprint )
        {
            this.keyThumbprint = keyThumbprint;
            return this;
        }

        /**
         * Builds the params.
         * 
         * @throws NullPointerException     when the subject is missing
         * @throws IllegalArgumentException when the subject is not a user or the ttl is not positive
         */
        public CreateGrantParams build()
        {
            return new CreateGrantParams( this );
        }
    }
}
