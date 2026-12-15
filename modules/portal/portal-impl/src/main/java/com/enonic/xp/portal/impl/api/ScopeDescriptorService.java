package com.enonic.xp.portal.impl.api;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.security.token.Scopes;

/**
 * Provides the scopes that applications define in their scopes descriptor ({@code apis/scopes.yml}).
 */
@NullMarked
public interface ScopeDescriptorService
{
    /**
     * Returns the scopes that an application defines, in the order of its descriptor.
     *
     * @param application the application key
     * @return the scopes, or an empty list if the application has no scopes descriptor or the descriptor is invalid
     */
    Scopes getByApplication( ApplicationKey application );
}
