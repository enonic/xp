package com.enonic.xp.data;

import java.time.LocalDateTime;

final class LocalDateTimeValue
    extends Value
{
    LocalDateTimeValue( final LocalDateTime value )
    {
        super( ValueTypes.LOCAL_DATE_TIME, value );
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
