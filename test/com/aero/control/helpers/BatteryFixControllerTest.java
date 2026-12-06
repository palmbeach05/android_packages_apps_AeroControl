package com.aero.control.helpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BatteryFixControllerTest {
    @Test
    public void parsesAllBatteryReadingsFromOneShellResponse() {
        BatteryFixController.BatteryReadings readings =
                BatteryFixController.parseBatteryReadingsOutput(
                        "OK\n75\nOK\nDischarging\nOK\n4012000");

        assertTrue(readings.capacity.isSuccess());
        assertEquals("75", readings.capacity.getValue());
        assertTrue(readings.status.isSuccess());
        assertEquals("Discharging", readings.status.getValue());
        assertTrue(readings.voltage.isSuccess());
        assertEquals("4012000", readings.voltage.getValue());
    }

    @Test
    public void preservesSuccessfulReadingsWhenOneFieldCannotBeRead() {
        BatteryFixController.BatteryReadings readings =
                BatteryFixController.parseBatteryReadingsOutput(
                        "OK\n75\n__AERO_BATTERY_READ_FAILED__\nOK\n4012000");

        assertTrue(readings.capacity.isSuccess());
        assertFalse(readings.status.isSuccess());
        assertTrue(readings.voltage.isSuccess());
        assertEquals("4012000", readings.voltage.getValue());
    }

    @Test
    public void treatsMissingOrMalformedReadingsAsUnavailable() {
        BatteryFixController.BatteryReadings readings =
                BatteryFixController.parseBatteryReadingsOutput("OK\n75\nunexpected");

        assertTrue(readings.capacity.isSuccess());
        assertFalse(readings.status.isSuccess());
        assertFalse(readings.voltage.isSuccess());
        assertFalse(BatteryFixController.parseBatteryReadingsOutput(null)
                .capacity.isSuccess());
    }
}
