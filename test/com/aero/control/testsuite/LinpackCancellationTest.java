package com.aero.control.testsuite;

import java.util.concurrent.CancellationException;
import org.junit.Test;

public class LinpackCancellationTest {
    @Test(expected = CancellationException.class)
    public void abortsBenchmarkWhenThreadIsAlreadyInterrupted() {
        Thread.currentThread().interrupt();
        try {
            new Linpack().run_benchmark();
        } finally {
            Thread.interrupted();
        }
    }
}
