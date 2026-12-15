package com.enonic.xp.security.token;

import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.annotation.PublicApi;
import com.enonic.xp.app.ApplicationKey;

import static java.util.Objects.requireNonNull;

/**
 * A scope that a grant or an access token carries: the scope identifier and the application the identifier was
 * approved as a scope of. An identifier approved as the scope of one application is a scope of that application only,
 * also where another application defines the same identifier. The scopes of XP belong to
 * {@link ApplicationKey#SYSTEM}. A scope of a token that another issuer issued has no application.
 */
@PublicApi
@NullMarked
public final class GrantedScope
{
    private final String id;

    private final @Nullable ApplicationKey application;

    private GrantedScope( final String id, final @Nullable ApplicationKey application )
    {
        this.id = requireNonNull( id, "id is required" );
        this.application = application;
    }

    /**
     * Returns a scope that has no application.
     *
     * @param id the scope identifier
     * @return the scope
     */
    public static GrantedScope of( final String id )
    {
        return new GrantedScope( id, null );
    }

    /**
     * Returns a scope of the specified application.
     *
     * @param id          the scope identifier
     * @param application the application the identifier is a scope of; {@link ApplicationKey#SYSTEM} for a scope of XP
     * @return the scope
     */
    public static GrantedScope of( final String id, final ApplicationKey application )
    {
        return new GrantedScope( id, requireNonNull( application, "application is required" ) );
    }

    /**
     * Returns the scope identifier.
     *
     * @return the scope identifier
     */
    public String getId()
    {
        return id;
    }

    /**
     * Returns the application the identifier is a scope of.
     *
     * @return the application, or empty for a scope of a token that another issuer issued
     */
    public Optional<ApplicationKey> getApplication()
    {
        return Optional.ofNullable( application );
    }

    @Override
    public boolean equals( final Object o )
    {
        return this == o || o instanceof GrantedScope that && id.equals( that.id ) && Objects.equals( application, that.application );
    }

    @Override
    public int hashCode()
    {
        return Objects.hash( id, application );
    }

    @Override
    public String toString()
    {
        return application == null ? id : application + ":" + id;
    }
}
