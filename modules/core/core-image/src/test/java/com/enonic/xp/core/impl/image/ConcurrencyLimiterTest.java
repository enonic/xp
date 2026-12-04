package com.enonic.xp.core.impl.image;

import java.time.Duration;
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

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        assertThatThrownBy( () -> new ConcurrencyLimiter( 0, Duration.ZERO ) ).isInstanceOf( IllegalArgumentException.class );
        assertThatThrownBy( () -> new ConcurrencyLimiter( 1, Duration.ofSeconds( -1 ) ) ).isInstanceOf( IllegalArgumentException.class );
    }

    @Test
    void throttlesWhenNoSlotFreesUpInTime()
    {
        final ConcurrencyLimiter limiter = new ConcurrencyLimiter( 1, Duration.ofMillis( 50 ) );
        limiter.acquire();

        assertThatThrownBy( limiter::acquire ).isInstanceOf( ThrottlingException.class );

        limiter.release();
        limiter.acquire();
        limiter.release();
    }

    @Test
    void manyCallersWaitForSlot()
        throws Exception
    {
        final ConcurrencyLimiter limiter = new ConcurrencyLimiter( 1, Duration.ofSeconds( 5 ) );
        limiter.acquire();

        final int waiters = 5;
        final Future<?>[] waiting = new Future<?>[waiters];
        for ( int i = 0; i < waiters; i++ )
        {
            waiting[i] = executor.submit( () -> {
                limiter.acquire();
                limiter.release();
            } );
        }
        awaitWaiting( limiter, waiters );
        for ( Future<?> future : waiting )
        {
            assertFalse( future.isDone() );
        }

        limiter.release();
        for ( Future<?> future : waiting )
        {
            future.get( 5, TimeUnit.SECONDS );
        }
        assertEquals( 0, limiter.waitingCount() );
    }

    @Test
    void interruptedWaitIsThrottled()
        throws Exception
    {
        final ConcurrencyLimiter limiter = new ConcurrencyLimiter( 1, Duration.ofSeconds( 5 ) );
        limiter.acquire();

        final CountDownLatch interruptedDone = new CountDownLatch( 1 );
        final boolean[] throttled = new boolean[1];
        final Future<?> interrupted = executor.submit( () -> {
            try
            {
                limiter.acquire();
            }
            catch ( ThrottlingException e )
            {
                throttled[0] = Thread.currentThread().isInterrupted();
            }
            finally
            {
                interruptedDone.countDown();
            }
        } );
        awaitWaiting( limiter, 1 );
        interrupted.cancel( true );
        interruptedDone.await();

        assertTrue( throttled[0] );
        assertEquals( 0, limiter.waitingCount() );

        limiter.release();
        limiter.acquire();
        limiter.release();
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
