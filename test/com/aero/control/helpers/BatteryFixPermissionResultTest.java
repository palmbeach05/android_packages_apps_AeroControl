package com.aero.control.helpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class BatteryFixPermissionResultTest {
    @Test
    public void reportsMissingDaemonOwnershipAsPartialSuccess() {
        OperationResult result = BatteryFixController.classifyPermissionRepairResult(
                OperationResult.failed("mode restored\n"
                        + BatteryFixController.OWNERSHIP_NOT_RESTORED_MARKER));

        assertEquals(OperationResult.Status.PARTIAL, result.getStatus());
    }

    @Test
    public void preservesOtherPermissionRepairResults() {
        OperationResult failure = OperationResult.failed("chmod failed");
        OperationResult success = OperationResult.ok();

        assertSame(failure,
                BatteryFixController.classifyPermissionRepairResult(failure));
        assertSame(success,
                BatteryFixController.classifyPermissionRepairResult(success));
    }
}
