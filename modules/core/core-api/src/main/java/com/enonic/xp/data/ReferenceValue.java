package com.enonic.xp.data;

import com.enonic.xp.util.Reference;

final class ReferenceValue
    extends Value
{
    ReferenceValue( final Reference value )
    {
        super( ValueTypes.REFERENCE, value );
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
