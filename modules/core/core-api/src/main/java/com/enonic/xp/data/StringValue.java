package com.enonic.xp.data;

final class StringValue
    extends Value
{
    StringValue( final String value )
    {
        super( ValueTypes.STRING, value );
    }

    @Override
    public Value copy( final PropertyTree tree )
    {
        return this;
    }
}
