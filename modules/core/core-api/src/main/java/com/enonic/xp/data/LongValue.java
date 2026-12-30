package com.enonic.xp.data;

final class LongValue
    extends Value
{
    LongValue( final Long value )
    {
        super( ValueTypes.LONG, value );
    }

    @Override
    public Value copy( final PropertyTree tree )
    {
        return this;
    }
}
