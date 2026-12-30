package com.enonic.xp.data;

final class XmlValue
    extends Value
{
    XmlValue( final String value )
    {
        super( ValueTypes.XML, value );
    }

    @Override
    public Value copy( final PropertyTree tree )
    {
        return this;
    }
}
