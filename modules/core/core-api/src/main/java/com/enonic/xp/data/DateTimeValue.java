package com.enonic.xp.data;

import java.time.Instant;

final class DateTimeValue
    extends Value
{
    DateTimeValue( final Instant value )
    {
        super( ValueTypes.DATE_TIME, value );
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
