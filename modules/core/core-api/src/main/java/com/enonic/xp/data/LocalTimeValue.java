package com.enonic.xp.data;

import java.time.LocalTime;

final class LocalTimeValue
    extends Value
{
    LocalTimeValue( final LocalTime value )
    {
        super( ValueTypes.LOCAL_TIME, value );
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
