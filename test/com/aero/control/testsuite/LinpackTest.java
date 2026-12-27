package com.aero.control.testsuite;

import org.junit.Test;

public class LinpackTest {
    @Test(expected = IllegalStateException.class)
    public void rejectsMflopsWhenNoBenchmarkRunHasCompleted() {
        new Linpack().getMFlops();
    }
}
