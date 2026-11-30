package com.enonic.xp.web.dispatch;

import java.util.List;

public final class DispatchConstants
{
    public static final String VIRTUAL_HOST_PREFIX = "@";

    /**
     * The web endpoint connector. The value is the legacy connector name, kept until XP 9.0.
     */
    public static final String WEB_CONNECTOR = "xp";

    /**
     * The management endpoint connector. The value is the legacy connector name, kept until XP 9.0.
     */
    public static final String MANAGEMENT_CONNECTOR = "api";

    /**
     * The statistics endpoint connector. The value is the legacy connector name, kept until XP 9.0.
     */
    public static final String STATISTICS_CONNECTOR = "status";

    /**
     * @deprecated Use {@link #WEB_CONNECTOR}.
     */
    @Deprecated
    public static final String XP_CONNECTOR = WEB_CONNECTOR;

    /**
     * @deprecated Use {@link #MANAGEMENT_CONNECTOR}.
     */
    @Deprecated
    public static final String API_CONNECTOR = MANAGEMENT_CONNECTOR;

    /**
     * @deprecated Use {@link #STATISTICS_CONNECTOR}.
     */
    @Deprecated
    public static final String STATUS_CONNECTOR = STATISTICS_CONNECTOR;

    public static final List<String> CONNECTORS = List.of( WEB_CONNECTOR, MANAGEMENT_CONNECTOR, STATISTICS_CONNECTOR );

    public static final String CONNECTOR_PROPERTY = "connector";

    public static final String CONNECTOR_ATTRIBUTE = "com.enonic.xp.web.dispatch.connector";

    /**
     * The servlet context attribute holding the port the web connector listens on, an
     * {@link Integer}, on every connector; absent when the web connector is off.
     */
    public static final String WEB_PORT_ATTRIBUTE = "com.enonic.xp.web.dispatch.webPort";

    /**
     * The request attribute set to {@link Boolean#TRUE} on a request whose host, scheme, port or
     * client address was taken from forwarded headers, as sent by a reverse proxy; absent on a
     * request that came without them.
     */
    public static final String FORWARDED_ATTRIBUTE = "com.enonic.xp.web.dispatch.forwarded";

    private DispatchConstants()
    {
    }
}
