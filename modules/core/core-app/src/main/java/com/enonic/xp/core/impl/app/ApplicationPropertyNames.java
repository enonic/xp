package com.enonic.xp.core.impl.app;

class ApplicationPropertyNames
{
    static final String MAX_SYSTEM_VERSION = "maxSystemVersion";

    static final String MIN_SYSTEM_VERSION = "minSystemVersion";

    static final String VENDOR_NAME = "vendorName";

    /**
     * When the application was last installed or created, or its schema, descriptor or icon last changed through the schema and
     * descriptor APIs, whichever is later.
     */
    static final String MODIFIED_TIME = "modifiedTime";

    /**
     * When the application was last installed from a bundle or created: an install over the installed application moves it, a
     * change of the schema, descriptor or icon leaves it.
     */
    static final String INSTALLED_TIME = "installedTime";

    static final String VERSION = "version";

    static final String STARTED = "started";

    /**
     * How many times the persisted definition of the application, its descriptor and icon or its schema, was changed through the
     * schema and descriptor APIs since it was installed or created: {@code 0} as the bundle shipped it, or as the application was
     * created. Every write of it gives the application node a new version, which is what every reader checks its cached schema
     * against.
     */
    static final String SCHEMA_REVISION = "schemaRevision";
}
