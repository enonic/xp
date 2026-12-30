package com.enonic.xp.data;

import com.enonic.xp.util.Link;

final class LinkValue
    extends Value
{
    LinkValue( final Link value )
    {
        super( ValueTypes.LINK, value );
    }

    @Override
    Value copy( final PropertyTree tree )
    {
        return this;
    }

    @Override
    Object toJsonValue()
    {
        return asString();
    }
}
