package com.enonic.xp.core.impl.image;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.enonic.xp.exception.ThrottlingException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(10)
class ConcurrencyLimiterTest
{
    private ExecutorService executor;

    @BeforeEach
    void setUp()
    {
        executor = Executors.newCachedThreadPool();
    }

    @AfterEach
    void tearDown()
    {
        executor.shutdownNow();
    }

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

        final Future<?> waiting = executor.submit( () -> {
            limiter.acquire();
            limiter.release();
        } );
        awaitWaiting( limiter, 1 );

        // one running, one waiting: rejected right away, without blocking
        assertThrows( ThrottlingException.class, limiter::acquire );

        limiter.release();
        waiting.get( 5, TimeUnit.SECONDS );

        // everything released: can acquire again
        limiter.acquire();
        limiter.release();
    }

    @Test
    void waitingCallerProceedsAfterRelease()
        throws Exception
    {
        final ConcurrencyLimiter limiter = new ConcurrencyLimiter( 1, 2 );
        limiter.acquire();

        final Future<?> waiting = executor.submit( () -> {
            limiter.acquire();
            limiter.release();
        } );
        awaitWaiting( limiter, 1 );
        assertFalse( waiting.isDone() );

        limiter.release();
        waiting.get( 5, TimeUnit.SECONDS );
    }

    @Test
    void interruptedWaitReleasesAdmission()
        throws Exception
    {
        final ConcurrencyLimiter limiter = new ConcurrencyLimiter( 1, 2 );
        limiter.acquire();

        final CountDownLatch interruptedDone = new CountDownLatch( 1 );
        final Future<?> interrupted = executor.submit( () -> {
            try
            {
                assertThrows( ThrottlingException.class, limiter::acquire );
            }
            finally
            {
                interruptedDone.countDown();
            }
        } );
        awaitWaiting( limiter, 1 );
        interrupted.cancel( true );
        interruptedDone.await();

        // interrupted waiter gave its admission back: one more caller may wait
        final Future<?> waiting = executor.submit( () -> {
            limiter.acquire();
            limiter.release();
        } );
        awaitWaiting( limiter, 1 );

        limiter.release();
        waiting.get( 5, TimeUnit.SECONDS );
        assertTrue( waiting.isDone() );
    }

    private static void awaitWaiting( final ConcurrencyLimiter limiter, final int expected )
        throws InterruptedException
    {
        while ( limiter.waitingCount() != expected )
        {
            Thread.sleep( 5 );
        }
    }
}
