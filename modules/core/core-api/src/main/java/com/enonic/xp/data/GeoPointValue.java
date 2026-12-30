package com.enonic.xp.data;

import com.enonic.xp.util.GeoPoint;

final class GeoPointValue
    extends Value
{
    GeoPointValue( final GeoPoint value )
    {
        super( ValueTypes.GEO_POINT, value );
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
