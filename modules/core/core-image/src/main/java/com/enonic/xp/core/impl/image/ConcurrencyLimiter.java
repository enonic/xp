package com.enonic.xp.core.impl.image;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import com.enonic.xp.exception.ThrottlingException;

/**
 * Bounds the number of image operations running at once.
 * <p>
 * Up to {@code maxRunning} operations run concurrently, further callers wait for a free slot.
 * Callers that don't get a slot within {@code maxWait} are rejected with {@link ThrottlingException}.
 */
public class ConcurrencyLimiter
{
    private final Semaphore running;

    private final long maxWaitNanos;

    public ConcurrencyLimiter( final int maxRunning, final Duration maxWait )
    {
        if ( maxRunning < 1 || maxWait.isNegative() )
        {
            throw new IllegalArgumentException( "Invalid limits: maxRunning " + maxRunning + ", maxWait " + maxWait );
        }
        this.running = new Semaphore( maxRunning, true );
        this.maxWaitNanos = maxWait.toNanos();
    }

    public void acquire()
    {
        final boolean acquired;
        try
        {
            acquired = running.tryAcquire( maxWaitNanos, TimeUnit.NANOSECONDS );
        }
        catch ( InterruptedException e )
        {
            Thread.currentThread().interrupt();
            throw new ThrottlingException( "Interrupted while waiting for image operation slot" );
        }

        if ( !acquired )
        {
            throw new ThrottlingException( "Too many concurrent image operations" );
        }
    }

    public void release()
    {
        running.release();
    }

    int waitingCount()
    {
        return running.getQueueLength();
    }
}
