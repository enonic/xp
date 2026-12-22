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
     * Tells if a member is a lazy value that is still unread: its value is produced when it is first read, and it has
     * been neither read nor assigned. Asking leaves the member unread.
     *
     * @param key the key of the member
     * @return true if the member is a lazy value that is still unread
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
