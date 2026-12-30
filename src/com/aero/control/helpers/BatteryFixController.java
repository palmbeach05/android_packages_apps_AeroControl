package com.aero.control.helpers;

import java.io.File;

/**
 * Root-backed maintenance operations for the Motorola battery daemon ("battd").
 *
 * Ported from ravilov's AtrixBatteryFix and adapted to the Android versions
 * this app covers:
 *
 *   https://github.com/ravilov/AtrixBatteryFix
 *   http://forum.xda-developers.com/showthread.php?t=1832470
 *
 * The fixes themselves are the same on 4.0-4.4 and 5.0-7.1.2; what changes
 * is how battd and its files are found and repaired:
 *
 * - The daemon's process name is only a scan hint; ownership changes and
 *   termination require /proc to identify /system/bin/battd as its executable.
 *   This avoids depending on ps output, whose columns and applet differ
 *   between toolbox (4.x) and toybox (5.0+).
 * - chown takes the numeric uid, so it doesn't depend on the daemon's user
 *   name being resolvable by the app's shell.
 * - /system is remounted read-write with both the toolbox and toybox mount
 *   flag spellings, and is restored only if it had to be remounted.
 * - The service restart falls back to the start/stop commands if setprop
 *   ctl.* is refused.
 * - The data directory is /data/battd on the Atrix family; selected Motorola
 *   layouts use /data/tmp/battd. Both paths are checked throughout the
 *   Android 4.0-7.1.2 support range.
 * - Some trees declare battd oneshot and start it only in charge-only mode,
 *   so the repairs don't require it to be running: the mode bits are always
 *   restored, and ownership is restored whenever the daemon can be found.
 * - The persistent battd tuning files in /pds/public/battd belong to init
 *   (it chowns them to the daemon's group on every boot), so they are
 *   deliberately left alone here.
 * - The stale data files are removed by their cc_data/cc_data_old/powerup
 *   prefixes, which also catches the suffixed copies some ROMs leave behind
 *   (the wildcard deletion posted for CM10.1 in the AtrixBatteryFix thread).
 *
 * Every operation is fixed: no user-supplied string ever reaches the root
 * shell, and the paths are all absolute.
 */
public final class BatteryFixController {
    private static final String BATTD_DIRECTORY = "/data/battd";
    /** Alternate battd data path checked across Android 4.0 through 7.1.2. */
    private static final String BATTD_TMP_DIRECTORY = "/data/tmp/battd";
    private static final String BATTD_BINARY = "/system/bin/battd";
    private static final String BATTD_BINARY_WRITE_TEST = "/system/bin/.aero_battd_test";
    private static final String BATTERYSTATS_FILE = "/data/system/batterystats.bin";
    private static final String POWER_SUPPLY_DIRECTORY = "/sys/class/power_supply/battery";
    private static final String BATTD_SERVICE = "battd";
    private static final String REBOOT_BINARY = "/system/bin/reboot";
    private static final String BATTERY_READ_FAILURE_MARKER =
            "__AERO_BATTERY_READ_FAILED__";
    static final String OWNERSHIP_NOT_RESTORED_MARKER =
            "__AERO_BATTD_OWNERSHIP_NOT_RESTORED__";

    private static final long FILE_OPERATION_TIMEOUT_MS = 5000L;
    // The restart script can wait 10 seconds in each of three phases.
    private static final long SERVICE_TIMEOUT_MS = 35000L;

    private final RootShellSession session;

    BatteryFixController(RootShellSession session) {
        if (session == null) {
            throw new IllegalArgumentException("Root shell session is required");
        }
        this.session = session;
    }

    /**
     * Returns whether this device has the Motorola battery daemon this page
     * exists to repair. Plain file checks, so this needs no root access.
     */
    public boolean isSupported() {
        return isDeviceSupported();
    }

    /** Checks all supported battd locations without requiring root access. */
    public static boolean isDeviceSupported() {
        try {
            return new File(BATTD_DIRECTORY).exists()
                    || new File(BATTD_TMP_DIRECTORY).exists()
                    || new File(BATTD_BINARY).exists();
        } catch (SecurityException e) {
            return false;
        }
    }

    /** Reads the battery status fields in one root-shell request. */
    public BatteryReadings readBatteryReadings() {
        String command = "( read_value() { value=$(cat \"$1\" 2>/dev/null) "
                + "|| { printf '%s\\n' " + quote(BATTERY_READ_FAILURE_MARKER)
                + "; return; }; printf 'OK\\n%s\\n' \"$value\"; }; "
                + "read_value " + quote(POWER_SUPPLY_DIRECTORY + "/capacity") + "; "
                + "read_value " + quote(POWER_SUPPLY_DIRECTORY + "/status") + "; "
                + "read_value " + quote(POWER_SUPPLY_DIRECTORY + "/voltage_now") + " )";
        return parseBatteryReadingsOutput(session.execute(command));
    }

    static BatteryReadings parseBatteryReadingsOutput(String output) {
        if (output == null || output.trim().length() == 0) {
            return failedBatteryReadings();
        }
        String[] lines = output.trim().split("\\r?\\n");
        int[] line = {0};
        return new BatteryReadings(
                parseBatteryValue(lines, line, "capacity"),
                parseBatteryValue(lines, line, "status"),
                parseBatteryValue(lines, line, "voltage_now"));
    }

    private static SysfsResult<String> parseBatteryValue(
            String[] lines, int[] line, String name) {
        if (line[0] >= lines.length) {
            return batteryReadFailure(name);
        }
        String marker = lines[line[0]++];
        if (BATTERY_READ_FAILURE_MARKER.equals(marker)) {
            return batteryReadFailure(name);
        }
        if (!"OK".equals(marker) || line[0] >= lines.length) {
            return batteryReadFailure(name);
        }
        String value = lines[line[0]++].trim();
        if (value.length() == 0) {
            return batteryReadFailure(name);
        }
        return SysfsResult.success(value);
    }

    private static BatteryReadings failedBatteryReadings() {
        return new BatteryReadings(
                batteryReadFailure("capacity"),
                batteryReadFailure("status"),
                batteryReadFailure("voltage_now"));
    }

    private static SysfsResult<String> batteryReadFailure(String name) {
        return SysfsResult.failure(
                "Unable to read " + POWER_SUPPLY_DIRECTORY + "/" + name);
    }

    public static final class BatteryReadings {
        public final SysfsResult<String> capacity;
        public final SysfsResult<String> status;
        public final SysfsResult<String> voltage;

        private BatteryReadings(SysfsResult<String> capacity,
                SysfsResult<String> status, SysfsResult<String> voltage) {
            this.capacity = capacity;
            this.status = status;
            this.voltage = voltage;
        }
    }

    /** Deletes cached battd calibration data and reboots to apply a fresh calibration. */
    public OperationResult recalibrate() {
        String command = "( found=; for d in " + quote(BATTD_DIRECTORY) + " "
                + quote(BATTD_TMP_DIRECTORY) + "; do "
                + "test -d \"$d\" || continue; found=yes; "
                + "rm -f \"$d/cc_data\"* \"$d/powerup\"* "
                + "|| { echo \"Cannot delete the battery data in $d\"; exit 1; }; "
                + "done; "
                + "[ -n \"$found\" ] || { echo 'No battd data directory found'; exit 1; } )";
        return session.executeOperation(
                command + " && " + rebootCommand(), FILE_OPERATION_TIMEOUT_MS);
    }

    /**
     * Restores ownership and permissions of the battd daemon, its binary and
     * its data files, using the uid and gid of the running daemon.
     *
     * The mode bits are always restored. Ownership is only restored when the
     * daemon is running, because otherwise there is no uid to take it from.
     * Reports partial success when the daemon cannot be identified.
     */
    public OperationResult fixPermissions() {
        String command = "( " + battdProcessIdentityFunction()
                + "u=; g=; for d in /proc/[0-9]*; do "
                + "battd_process \"$d\" || continue; pu=; pg=; "
                + "while read k v; do "
                + "case \"$k\" in "
                + "Uid:) set -- $v; pu=$1;; "
                + "Gid:) set -- $v; pg=$1;; "
                + "esac; "
                + "done < \"$d/status\"; "
                + "if [ -n \"$pu\" ] && [ -n \"$pg\" ]; then "
                + "u=$pu; g=$pg; break; fi; done; "
                + "partial=; [ -n \"$u\" ] || partial=1; "
                + "chown_tree() { "
                + "[ ! -L \"$1\" ] || { echo \"Refusing to change owner through symlink $1\"; return 1; }; "
                // Toolbox chown on Android 4.0 only accepts USER.GROUP; 4.1+
                // and toybox accept both the dot and the colon.
                + "owner_error=$(chown \"$u.$g\" \"$1\" 2>&1) "
                + "|| { echo \"Cannot change owner of $1 to $u:$g: $owner_error\"; return 1; }; "
                + "if [ -d \"$1\" ]; then "
                + "set -- \"$1\"/* \"$1\"/.[!.]* \"$1\"/..?*; "
                + "while [ \"$#\" -gt 0 ]; do entry=$1; shift; "
                + "[ -e \"$entry\" ] || [ -L \"$entry\" ] || continue; "
                + "chown_tree \"$entry\" || return 1; done; fi; }; "
                + "fixed=; "
                + "for d in " + quote(BATTD_DIRECTORY) + " "
                + quote(BATTD_TMP_DIRECTORY) + "; do "
                + "if [ -d \"$d\" ]; then "
                + "if [ -n \"$u\" ]; then "
                + "chown_tree \"$d\" || exit 1; fi; "
                + "chmod 02770 \"$d\" "
                + "|| { echo \"Cannot change the mode of $d\"; exit 1; }; "
                + "fixed=yes; fi; done; "
                + "if [ -e " + quote(BATTD_BINARY) + " ]; then "
                + "probe=" + quote(BATTD_BINARY_WRITE_TEST) + ".$$; "
                + "while [ -e \"$probe\" ]; do probe=\"$probe.x\"; done; "
                + "if ( set -C; : > \"$probe\" ) 2>/dev/null; then "
                + "rm -f \"$probe\" "
                + "|| { echo 'Cannot remove the battd write-test file'; exit 1; }; "
                + "else mount -o remount,rw /system >/dev/null 2>&1 "
                + "|| mount -o rw,remount /system "
                + "|| { echo 'Cannot remount /system read-write'; exit 1; }; mounted=1; fi; "
                + "binary_error=; "
                + "if [ -n \"$u\" ]; then "
                + "owner_error=$(chown \"$u.$g\" " + quote(BATTD_BINARY) + " 2>&1) "
                + "|| binary_error=\"Cannot change the owner of the battd binary to $u:$g: $owner_error\"; fi; "
                + "if [ -z \"$binary_error\" ]; then "
                + "chmod 0755 " + quote(BATTD_BINARY) + " "
                + "|| binary_error='Cannot change the mode of the battd binary'; fi; "
                + "if [ -n \"$mounted\" ]; then "
                + "mount -o remount,ro /system >/dev/null 2>&1 "
                + "|| mount -o ro,remount /system >/dev/null 2>&1 "
                + "|| { if [ -n \"$binary_error\" ]; then "
                + "echo \"$binary_error; cannot remount /system read-only\"; "
                + "else echo 'Cannot remount /system read-only'; fi; exit 1; }; fi; "
                + "if [ -n \"$binary_error\" ]; then echo \"$binary_error\"; exit 1; fi; "
                + "fixed=yes; fi; "
                + "[ -n \"$fixed\" ] || { echo 'No battd binary or data found'; exit 1; }; "
                + "[ -z \"$partial\" ] || { printf '%s\\n' "
                + quote(OWNERSHIP_NOT_RESTORED_MARKER) + "; exit 1; } )";
        return classifyPermissionRepairResult(
                session.executeOperation(command, FILE_OPERATION_TIMEOUT_MS));
    }

    static OperationResult classifyPermissionRepairResult(OperationResult result) {
        if (result.getStatus() == OperationResult.Status.FAILED
                && result.getMessage() != null
                && result.getMessage().contains(OWNERSHIP_NOT_RESTORED_MARKER)) {
            return OperationResult.partial(OWNERSHIP_NOT_RESTORED_MARKER);
        }
        return result;
    }

    /**
     * Restarts the battd init service without rebooting the device, so it
     * re-reads its data files from scratch.
     *
     * The service is declared oneshot on the Motorola trees, so a daemon that
     * forked away from init keeps running after the service is stopped. Any
     * surviving daemon is terminated before the service is started again, and
     * the restart counts as successful once either init reports the service
     * running or the new daemon process exists. A service that init has not
     * started yet (some trees only start it in charge-only mode) is started
     * here instead of being reported as missing.
     */
    public OperationResult restartBattd() {
        String service = BATTD_SERVICE;
        String command = "( " + battdProcessIdentityFunction()
                + "alive() { for d in /proc/[0-9]*; do "
                + "battd_process \"$d\" && return 0; "
                + "done; return 1; }; "
                + "killd() { for d in /proc/[0-9]*; do "
                + "if battd_process \"$d\"; then "
                + "kill \"${d#/proc/}\" 2>/dev/null || :; fi; done; }; "
                + "if [ \"$(getprop init.svc." + service + ")\" = running ]; then "
                + "setprop ctl.stop " + service + " >/dev/null 2>&1 "
                + "|| stop " + service + "; "
                + "i=10; while [ \"$i\" -gt 0 ] "
                + "&& [ \"$(getprop init.svc." + service + ")\" = running ]; "
                + "do sleep 1; i=$((i-1)); done; fi; "
                + "i=10; while [ \"$i\" -gt 0 ] && alive; do killd; "
                + "sleep 1; i=$((i-1)); done; "
                + "alive && { echo 'battd is still running after being stopped'; exit 1; }; "
                + "setprop ctl.start " + service + " >/dev/null 2>&1 "
                + "|| start " + service + "; "
                + "i=10; while [ \"$i\" -gt 0 ]; do "
                + "if [ \"$(getprop init.svc." + service + ")\" = running ] || alive; "
                + "then exit 0; fi; "
                + "sleep 1; i=$((i-1)); done; "
                + "echo 'battd did not start'; exit 1 )";
        return session.executeOperation(command, SERVICE_TIMEOUT_MS);
    }

    /**
     * Identifies battd by its executable path, including a removed binary, or,
     * when battd runs through a shell wrapper, by the script argument in the
     * command line.
     *
     * The executable check uses toolbox ls, which works on Android 4.0 where
     * readlink is not available. The command line is split on its NUL
     * separators with the shell's read; the mksh shipped on Android 4.0 lacks
     * the -d option, so shell wrappers are only recognized from Android 4.1.
     */
    private String battdProcessIdentityFunction() {
        return "battd_process() { "
                + "n=; read n 2>/dev/null < \"$1/comm\" || :; "
                + "link=$(ls -l \"$1/exe\" 2>/dev/null) || return 1; "
                + "case \"$link\" in *' -> " + BATTD_BINARY
                + "'|*' -> " + BATTD_BINARY + " (deleted)') return 0;; esac; "
                + "[ \"$n\" = " + quote("sh") + " ] || return 1; "
                + "while read -r -d '' arg; do [ \"$arg\" = " + quote(BATTD_BINARY)
                + " ] && return 0; done 2>/dev/null < \"$1/cmdline\"; return 1; }; ";
    }

    /** Deletes Android's battery statistics and reboots so the framework rebuilds them. */
    public OperationResult deleteBatteryStats() {
        return session.executeOperation(
                "rm -f " + quote(BATTERYSTATS_FILE) + " && " + rebootCommand(),
                FILE_OPERATION_TIMEOUT_MS);
    }

    private String rebootCommand() {
        return "test -x " + quote(REBOOT_BINARY) + " && ( "
                + quote(REBOOT_BINARY) + " >/dev/null 2>&1 & )";
    }

    private static String quote(String value) {
        return RootShellSession.escapeShellArg(value);
    }
}
