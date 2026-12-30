package com.enonic.xp.data;

final class BooleanValue
    extends Value
{
    BooleanValue( final Boolean value )
    {
        super( ValueTypes.BOOLEAN, value );
    }

    @Override
    Value copy( final PropertyTree tree )
    {
        return this;
    }
}
