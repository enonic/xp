package com.enonic.xp.core.impl.image;

import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

import com.enonic.xp.exception.ThrottlingException;

/**
 * Bounds the number of image operations running at once.
 * <p>
 * Up to {@code maxRunning} operations run concurrently, further callers wait for a free slot.
 * Once {@code maxAdmitted} operations are running or waiting, new callers are rejected with {@link ThrottlingException}.
 */
public class ConcurrencyLimiter
{
    private final Semaphore running;

    private final AtomicInteger admitted = new AtomicInteger();

    private final int maxAdmitted;

    public ConcurrencyLimiter( final int maxRunning, final int maxAdmitted )
    {
        if ( maxRunning < 1 || maxAdmitted < maxRunning )
        {
            throw new IllegalArgumentException( "Invalid limits: maxRunning " + maxRunning + ", maxAdmitted " + maxAdmitted );
        }
        this.running = new Semaphore( maxRunning, true );
        this.maxAdmitted = maxAdmitted;
    }

    public void acquire()
    {
        if ( admitted.incrementAndGet() > maxAdmitted )
        {
            admitted.decrementAndGet();
            throw new ThrottlingException( "Too many concurrent image operations" );
        }

        try
        {
            running.acquire();
        }
        catch ( InterruptedException e )
        {
            admitted.decrementAndGet();
            Thread.currentThread().interrupt();
            throw new ThrottlingException( "Interrupted while waiting for image operation slot" );
        }
    }

    public void release()
    {
        running.release();
        admitted.decrementAndGet();
    }

    int waitingCount()
    {
        return running.getQueueLength();
    }
}
