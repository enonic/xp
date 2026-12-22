package com.enonic.xp.lib.portal.request;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import com.enonic.xp.portal.PortalRequest;
import com.enonic.xp.script.bean.BeanContext;
import com.enonic.xp.script.bean.ScriptBean;

import static java.util.Objects.requireNonNull;

@NullMarked
public final class RequestBodyHandler
    implements ScriptBean
{
    private PortalRequest request;

    private @Nullable Double maxSize;

    public void setMaxSize( final @Nullable Double maxSize )
    {
        this.maxSize = maxSize;
    }

    public @Nullable String getBody()
    {
        final Double limit = this.maxSize;
        if ( limit == null )
        {
            return this.request.getBodyAsString();
        }
        return this.request.getBody( limit.longValue() ).map( Object::toString ).orElse( null );
    }

    @Override
    public void initialize( final BeanContext context )
    {
        this.request = requireNonNull( context.getBinding( PortalRequest.class ).get(), "no request bound" );
    }
}
