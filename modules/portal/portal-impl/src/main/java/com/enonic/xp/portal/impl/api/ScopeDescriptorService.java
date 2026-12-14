package com.enonic.xp.portal.impl.api;

import org.jspecify.annotations.NullMarked;

import com.enonic.xp.app.ApplicationKey;
import com.enonic.xp.security.token.Scopes;

/**
 * The scopes applications define, each in its scopes descriptor, {@code apis/scopes.yml}.
 */
@NullMarked
public interface ScopeDescriptorService
{
    /**
     * The scopes an application defines, in the order of its descriptor; none when it has no descriptor or the
     * descriptor is not valid.
     */
    Scopes getByApplication( ApplicationKey application );
}
