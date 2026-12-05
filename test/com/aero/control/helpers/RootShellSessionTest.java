package com.aero.control.helpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;

public class RootShellSessionTest {
    @Test
    public void recoveryDelayGrowsAndIsCapped() {
        assertEquals(1000L, RootShellSession.recoveryDelayMs(1));
        assertEquals(2000L, RootShellSession.recoveryDelayMs(2));
        assertEquals(30000L, RootShellSession.recoveryDelayMs(6));
        assertEquals(30000L, RootShellSession.recoveryDelayMs(20));
    }

    @Test
    public void waitsUntilRecoveryDeadline() {
        long startedAt = System.nanoTime();
        long retryAt = startedAt + 20L * 1000000L;

        assertTrue(RootShellSession.waitForRecoveryUntil(retryAt));
        assertTrue(System.nanoTime() - startedAt >= 10L * 1000000L);
    }

    @Test
    public void interruptedRecoveryWaitIsCancelled() throws InterruptedException {
        final AtomicBoolean result = new AtomicBoolean(true);
        final AtomicBoolean interrupted = new AtomicBoolean(false);
        Thread waiter = new Thread(new Runnable() {
            @Override
            public void run() {
                result.set(RootShellSession.waitForRecoveryUntil(
                        System.nanoTime() + 30000L * 1000000L));
                interrupted.set(Thread.currentThread().isInterrupted());
            }
        });
        waiter.start();
        Thread.sleep(20L);
        waiter.interrupt();
        waiter.join(1000L);

        assertFalse(waiter.isAlive());
        assertFalse(result.get());
        assertTrue(interrupted.get());
    }
}
