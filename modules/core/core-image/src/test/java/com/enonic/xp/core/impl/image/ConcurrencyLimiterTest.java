package com.enonic.xp.core.impl.image;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.enonic.xp.exception.ThrottlingException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConcurrencyLimiterTest
{
    @Test
    void invalidLimits()
    {
        assertThrows( IllegalArgumentException.class, () -> new ConcurrencyLimiter( 0, 0 ) );
        assertThrows( IllegalArgumentException.class, () -> new ConcurrencyLimiter( 2, 1 ) );
    }

    @Test
    void throttlesWhenRunningAndWaitingExceedLimit()
        throws Exception
    {
        final ConcurrencyLimiter limiter = new ConcurrencyLimiter( 1, 2 );
        limiter.acquire();

        final ExecutorService executor = Executors.newSingleThreadExecutor();
        try
        {
            final CountDownLatch started = new CountDownLatch( 1 );
            final Future<?> waiting = executor.submit( () -> {
                started.countDown();
                limiter.acquire();
                limiter.release();
            } );
            started.await();

            // second caller is waiting for a slot; give it time to get admitted
            assertWaitingBlocked( waiting );

            assertThrows( ThrottlingException.class, limiter::acquire );

            limiter.release();
            waiting.get( 5, TimeUnit.SECONDS );

            // everything released: can acquire again
            limiter.acquire();
            limiter.release();
        }
        finally
        {
            executor.shutdownNow();
        }
    }

    @Test
    void waitingCallerProceedsAfterRelease()
        throws Exception
    {
        final ConcurrencyLimiter limiter = new ConcurrencyLimiter( 1, 2 );
        limiter.acquire();

        final ExecutorService executor = Executors.newSingleThreadExecutor();
        try
        {
            final Future<?> waiting = executor.submit( () -> {
                limiter.acquire();
                limiter.release();
            } );

            assertWaitingBlocked( waiting );
            limiter.release();
            waiting.get( 5, TimeUnit.SECONDS );
            assertTrue( waiting.isDone() );
        }
        finally
        {
            executor.shutdownNow();
        }
    }

    @Test
    void interruptedWaitReleasesAdmission()
        throws Exception
    {
        final ConcurrencyLimiter limiter = new ConcurrencyLimiter( 1, 2 );
        limiter.acquire();

        final ExecutorService executor = Executors.newSingleThreadExecutor();
        final Future<?> waiting = executor.submit( limiter::acquire );
        assertWaitingBlocked( waiting );
        executor.shutdownNow();
        assertTrue( executor.awaitTermination( 5, TimeUnit.SECONDS ) );

        // interrupted waiter gave its admission back: one more caller may wait
        final ExecutorService executor2 = Executors.newSingleThreadExecutor();
        try
        {
            final Future<?> waiting2 = executor2.submit( () -> {
                limiter.acquire();
                limiter.release();
            } );
            assertWaitingBlocked( waiting2 );
            limiter.release();
            waiting2.get( 5, TimeUnit.SECONDS );
        }
        finally
        {
            executor2.shutdownNow();
        }
    }

    private static void assertWaitingBlocked( final Future<?> waiting )
        throws InterruptedException
    {
        Thread.sleep( 200 );
        assertFalse( waiting.isDone() );
    }
}
