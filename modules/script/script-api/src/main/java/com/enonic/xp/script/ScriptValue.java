package com.enonic.xp.script;

import java.util.List;
import java.util.Map;
import java.util.Set;


public interface ScriptValue
{
    boolean isArray();

    boolean isObject();

    boolean isValue();

    boolean isFunction();

    Object getValue();

    <T> T getValue( Class<T> type );

    Set<String> getKeys();

    boolean hasMember( String key );

    ScriptValue getMember( String key );

    /**
     * Returns whether the member with the given key is a lazy value that has not been evaluated, that is, a lazy value
     * that has been neither read nor assigned. Does not evaluate the member.
     *
     * @param key the key of the member
     * @return {@code true} if the member is an unevaluated lazy value
     */
    default boolean hasUnreadMember( final String key )
    {
        return false;
    }

    List<ScriptValue> getArray();

    <T> List<T> getArray( Class<T> type );

    List<Object> getList();

    Map<String, Object> getMap();

    ScriptValue call( Object... args );
}
