package com.enonic.xp.data;

import java.time.LocalDate;

final class LocalDateValue
    extends Value
{
    LocalDateValue( final LocalDate value )
    {
        super( ValueTypes.LOCAL_DATE, value );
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
