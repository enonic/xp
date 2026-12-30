package com.enonic.xp.data;

final class DoubleValue
    extends Value
{
    DoubleValue( final Double value )
    {
        super( ValueTypes.DOUBLE, value );
    }

    @Override
    Value copy( final PropertyTree tree )
    {
        return this;
    }
}
