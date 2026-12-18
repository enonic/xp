package com.enonic.xp.core.impl.app;

public @interface SchemaConfig
{
    boolean auditlog_enabled() default true;

    boolean globalApplications_allowModificationInProd() default false;
}
