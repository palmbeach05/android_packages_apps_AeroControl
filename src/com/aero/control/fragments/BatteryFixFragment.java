package com.aero.control.fragments;

import android.app.AlertDialog;
import android.app.Fragment;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ListView;
import android.widget.Toast;
import com.aero.control.AeroActivity;
import com.aero.control.R;
import com.aero.control.adapter.AeroAdapter;
import com.aero.control.adapter.AeroData;
import com.aero.control.helpers.BatteryFixController;
import com.aero.control.helpers.OperationResult;
import com.aero.control.helpers.SysfsResult;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Battery calibration page for Motorola devices with the "battd" daemon,
 * rendered with the same cards as the Overview.
 *
 * The battery readings use the standard battery card, showing the state, the
 * voltage and the percentages the system reports and battd computed, like
 * AtrixBatteryFix's system monitor (without its power source, current,
 * temperature and system uptime rows). Each fix ported from AtrixBatteryFix is a
 * tappable card: recalibrating the battery (dropping the cached battd data),
 * repairing the daemon's permissions, restarting the daemon and deleting
 * batterystats.bin. Deleting calibration or battery-stat data asks for
 * confirmation and reboots automatically; all actions run off the main thread.
 */
public class BatteryFixFragment extends Fragment {
    private static final long STATUS_REFRESH_INTERVAL_MS = 3000L;
    private static final int ACTION_RECALIBRATE = 1;
    private static final int ACTION_FIX_PERMISSIONS = 2;
    private static final int ACTION_RESTART = 3;
    private static final int ACTION_DELETE_BATTERY_STATS = 4;
    // Replaced fragments can outlive their root-shell operations.
    private static final AtomicBoolean ACTION_RUNNING = new AtomicBoolean();

    private final Handler mStatusRefreshHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean mStatusRefreshRunning = new AtomicBoolean();
    private final Runnable mStatusRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (!BatteryFixFragment.this.mResumed) {
                return;
            }
            BatteryFixFragment.this.refreshStatus();
            BatteryFixFragment.this.mStatusRefreshHandler.postDelayed(
                    this, STATUS_REFRESH_INTERVAL_MS);
        }
    };
    private ListView mList;
    private AeroAdapter mAdapter;
    private AeroData mStatusCard;
    private final List<AeroData> mCards = new ArrayList<>();
    private volatile int mViewGeneration;
    private volatile boolean mResumed;
    private boolean mConfirmationPending;
    private AlertDialog mConfirmationDialog;

    @Override // android.app.Fragment
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
            Bundle savedInstanceState) {
        this.mViewGeneration++;
        ViewGroup root = (ViewGroup) inflater.inflate(R.layout.overviewlist_item, null);
        this.mList = (ListView) root.findViewById(R.id.listView1);
        buildCards();
        this.mAdapter = new AeroAdapter(getActivity(), R.layout.overviewlist_item, this.mCards);
        this.mList.setAdapter(this.mAdapter);
        this.mList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override // android.widget.AdapterView.OnItemClickListener
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                AeroData item = BatteryFixFragment.this.mAdapter.getItem(position);
                if (item == null || item.actionReading == null) {
                    return;
                }
                BatteryFixFragment.this.requestAction(item.actionReading.id);
            }
        });
        return root;
    }

    @Override // android.app.Fragment
    public void onResume() {
        super.onResume();
        this.mResumed = true;
        refreshStatus();
        this.mStatusRefreshHandler.removeCallbacks(this.mStatusRefreshRunnable);
        this.mStatusRefreshHandler.postDelayed(
                this.mStatusRefreshRunnable, STATUS_REFRESH_INTERVAL_MS);
    }

    @Override // android.app.Fragment
    public void onPause() {
        this.mResumed = false;
        this.mStatusRefreshHandler.removeCallbacks(this.mStatusRefreshRunnable);
        super.onPause();
    }

    @Override // android.app.Fragment
    public void onDestroyView() {
        this.mResumed = false;
        this.mStatusRefreshHandler.removeCallbacks(this.mStatusRefreshRunnable);
        this.mConfirmationPending = false;
        if (this.mConfirmationDialog != null) {
            AlertDialog dialog = this.mConfirmationDialog;
            this.mConfirmationDialog = null;
            dialog.dismiss();
        }
        super.onDestroyView();
        this.mViewGeneration++;
        this.mAdapter = null;
        this.mList = null;
    }

    /** Builds the section headers, the battery card and the action cards. */
    private void buildCards() {
        BatteryFixController controller = AeroActivity.hardware.batteryFix();
        String unavailable = getString(R.string.unavailable);
        this.mCards.clear();
        this.mCards.add(AeroData.section(getString(R.string.overview_section_battery)));
        this.mStatusCard = AeroData.batteryCard(new AeroData.BatteryReading(
                null, unavailable, unavailable, null, null,
                unavailable, unavailable));
        this.mCards.add(this.mStatusCard);
        this.mCards.add(AeroData.section(getString(R.string.battery_fix_section_actions)));
        if (!controller.isSupported()) {
            this.mCards.add(AeroData.standardCard(
                    getString(R.string.slider_battery_fix),
                    getString(R.string.battery_fix_unsupported)));
            return;
        }
        this.mCards.add(AeroData.actionCard(ACTION_RECALIBRATE,
                getString(R.string.battery_fix_recalibrate),
                getString(R.string.battery_fix_recalibrate_summary)));
        this.mCards.add(AeroData.actionCard(ACTION_FIX_PERMISSIONS,
                getString(R.string.battery_fix_permissions),
                getString(R.string.battery_fix_permissions_summary)));
        this.mCards.add(AeroData.actionCard(ACTION_RESTART,
                getString(R.string.battery_fix_restart),
                getString(R.string.battery_fix_restart_summary)));
        this.mCards.add(AeroData.actionCard(ACTION_DELETE_BATTERY_STATS,
                getString(R.string.battery_fix_battstats),
                getString(R.string.battery_fix_battstats_summary)));
    }

    /** Asks for confirmation, then runs the requested fix. */
    private void requestAction(final int action) {
        if (this.mConfirmationPending) {
            return;
        }
        if (ACTION_RUNNING.get()) {
            if (getActivity() != null) {
                Toast.makeText(getActivity(), R.string.battery_fix_action_in_progress,
                        Toast.LENGTH_SHORT).show();
            }
            return;
        }
        int confirm = confirmMessage(action);
        if (confirm == 0) {
            runAction(action);
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(getActivity())
                .setTitle(R.string.warning)
                .setMessage(confirm)
                .setPositiveButton(confirmButton(),
                        new DialogInterface.OnClickListener() {
                            @Override // android.content.DialogInterface.OnClickListener
                            public void onClick(DialogInterface dialog, int which) {
                                runAction(action);
                            }
                        })
                .setNegativeButton(R.string.cancel, null)
                .create();
        this.mConfirmationPending = true;
        this.mConfirmationDialog = dialog;
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dismissed) {
                if (BatteryFixFragment.this.mConfirmationDialog == dismissed) {
                    BatteryFixFragment.this.mConfirmationDialog = null;
                    BatteryFixFragment.this.mConfirmationPending = false;
                }
            }
        });
        dialog.show();
    }

    private int confirmMessage(int action) {
        switch (action) {
            case ACTION_RECALIBRATE:
                return R.string.battery_fix_recalibrate_confirm;
            case ACTION_DELETE_BATTERY_STATS:
                return R.string.battery_fix_battstats_confirm;
            default:
                return 0;
        }
    }

    private int confirmButton() {
        return R.string.delete;
    }

    private int doneMessage(int action) {
        if (action == ACTION_RECALIBRATE || action == ACTION_DELETE_BATTERY_STATS) {
            return R.string.battery_fix_recalibrate_done;
        }
        return 0;
    }

    /** Runs a fix on a background thread, then reports the outcome on the UI thread. */
    private void runAction(final int action) {
        final AeroActivity activity = (AeroActivity) getActivity();
        if (activity == null) {
            return;
        }
        if (!ACTION_RUNNING.compareAndSet(false, true)) {
            Toast.makeText(activity, R.string.battery_fix_action_in_progress,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final int generation = this.mViewGeneration;
        final BatteryFixController controller = AeroActivity.hardware.batteryFix();
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final OperationResult result;
                try {
                    result = perform(controller, action);
                } finally {
                    ACTION_RUNNING.set(false);
                }
                final int successMessage = doneMessage(action);
                activity.runOnUiThread(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        if (generation != BatteryFixFragment.this.mViewGeneration
                                || !BatteryFixFragment.this.isAdded()) {
                            return;
                        }
                        Toast.makeText(activity, resultMessage(result, successMessage),
                                Toast.LENGTH_LONG).show();
                        if (result.isSuccess()
                                && action != ACTION_RECALIBRATE
                                && action != ACTION_DELETE_BATTERY_STATS) {
                            refreshStatus();
                        }
                    }
                });
            }
        }).start();
    }

    private OperationResult perform(BatteryFixController controller, int action) {
        switch (action) {
            case ACTION_RECALIBRATE:
                return controller.recalibrate();
            case ACTION_FIX_PERMISSIONS:
                return controller.fixPermissions();
            case ACTION_RESTART:
                return controller.restartBattd();
            case ACTION_DELETE_BATTERY_STATS:
                return controller.deleteBatteryStats();
            default:
                return OperationResult.failed("Unknown battery action");
        }
    }

    /**
     * Builds the message reported for a finished action, including partial
     * success and failures reported by the root shell.
     */
    private String resultMessage(OperationResult result, int successMessage) {
        if (result.getStatus() == OperationResult.Status.PARTIAL) {
            return getString(R.string.battery_fix_permissions_partial);
        }
        if (result.isSuccess()) {
            return getString(successMessage != 0
                    ? successMessage : R.string.successful);
        }
        String reason = result.getMessage();
        if (reason != null) {
            String trimmed = reason.trim();
            int end = trimmed.indexOf('\n');
            if (end >= 0) {
                trimmed = trimmed.substring(0, end).trim();
            }
            if (trimmed.length() > 0) {
                return getString(R.string.battery_fix_failed) + "\n" + trimmed;
            }
        }
        return getString(R.string.battery_fix_failed);
    }

    /** Reloads the live battery readings on a background thread. */
    private void refreshStatus() {
        final AeroActivity activity = (AeroActivity) getActivity();
        if (activity == null || !this.mResumed
                || !this.mStatusRefreshRunning.compareAndSet(false, true)) {
            return;
        }
        final int generation = this.mViewGeneration;
        final String shownPercentage = readSystemBatteryPercentage(activity);
        final BatteryFixController controller = AeroActivity.hardware.batteryFix();
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final BatteryFixController.BatteryReadings readings;
                try {
                    if (generation != BatteryFixFragment.this.mViewGeneration
                            || !BatteryFixFragment.this.mResumed) {
                        return;
                    }
                    readings = controller.readBatteryReadings();
                } finally {
                    BatteryFixFragment.this.mStatusRefreshRunning.set(false);
                }
                activity.runOnUiThread(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        if (generation != BatteryFixFragment.this.mViewGeneration
                                || !BatteryFixFragment.this.mResumed
                                || BatteryFixFragment.this.mStatusCard == null) {
                            return;
                        }
                        BatteryFixFragment.this.mStatusCard.batteryReading =
                                new AeroData.BatteryReading(
                                        null,
                                        valueOrUnavailable(readings.status),
                                        formatElectrical(readings.voltage, 1000L, " mV"),
                                        null,
                                        null,
                                        shownPercentage,
                                        formatPercentage(readings.capacity));
                        if (BatteryFixFragment.this.mAdapter != null) {
                            BatteryFixFragment.this.mAdapter.notifyDataSetChanged();
                        }
                    }
                });
            }
        }).start();
    }

    private String readSystemBatteryPercentage(AeroActivity activity) {
        Intent batteryStatus = activity.registerReceiver(
                null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (batteryStatus == null) {
            return getString(R.string.unavailable);
        }
        int level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        String percentage = formatSystemBatteryPercentage(level, scale);
        return percentage == null ? getString(R.string.unavailable) : percentage;
    }

    static String formatSystemBatteryPercentage(int level, int scale) {
        if (level < 0 || scale <= 0 || level > scale) {
            return null;
        }
        return Math.round(level * 100f / scale) + "%";
    }

    private String formatPercentage(SysfsResult<String> result) {
        if (!result.isSuccess()) {
            return getString(R.string.unavailable);
        }
        return result.getValue() + "%";
    }

    private String valueOrUnavailable(SysfsResult<String> result) {
        return result.isSuccess() ? result.getValue() : getString(R.string.unavailable);
    }

    /** Converts a raw microvolt/microamp reading into a display value. */
    private String formatElectrical(SysfsResult<String> result, long divisor, String unit) {
        if (!result.isSuccess()) {
            return getString(R.string.unavailable);
        }
        try {
            long value = Long.parseLong(result.getValue().trim());
            return BigDecimal.valueOf(value)
                    .divide(BigDecimal.valueOf(divisor))
                    .stripTrailingZeros().toPlainString() + unit;
        } catch (NumberFormatException e) {
            return getString(R.string.unavailable);
        } catch (ArithmeticException e) {
            return getString(R.string.unavailable);
        }
    }
}
