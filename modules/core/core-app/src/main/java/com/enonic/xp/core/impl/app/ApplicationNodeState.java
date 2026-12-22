package com.enonic.xp.core.impl.app;

import java.time.Instant;

/**
 * What the node of an application tells about it, read together: when it was installed and last modified, see
 * {@link com.enonic.xp.app.Application#getInstalledTime()} and {@link com.enonic.xp.app.Application#getModifiedTime()}, and
 * whether it is started in the cluster, see {@link com.enonic.xp.app.Application#isStarted()}.
 */
public record ApplicationNodeState(Instant installed, Instant modified, boolean started)
{
}
