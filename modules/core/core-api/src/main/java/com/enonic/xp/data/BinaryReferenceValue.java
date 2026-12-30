package com.enonic.xp.data;

import com.enonic.xp.util.BinaryReference;

final class BinaryReferenceValue
    extends Value
{
    BinaryReferenceValue( final BinaryReference value )
    {
        super( ValueTypes.BINARY_REFERENCE, value );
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
