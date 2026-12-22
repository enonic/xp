package com.enonic.xp.script.impl.util;

import java.util.function.Function;
import java.util.function.Supplier;

public interface JavascriptHelper<T>
{
    T newJsArray();

    T newJsObject();

    void defineDataProperty( Object object, String key, Object value );

    void defineLazyProperty( Object object, String key, Supplier<Object> value );

    boolean isLazyPropertyUnread( Object object, String key );

    Object newFunction( Function<?, ?> function);

    T parseJson( String text );

    Object eval(String script);

    ObjectConverter objectConverter();
}
