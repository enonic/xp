package com.enonic.xp.core.impl.app;

import java.time.Instant;

/**
 * The times kept on the node of an application, read together: see {@link com.enonic.xp.app.Application#getInstalledTime()} and
 * {@link com.enonic.xp.app.Application#getModifiedTime()}.
 */
public record ApplicationTimes(Instant installed, Instant modified)
{
}
