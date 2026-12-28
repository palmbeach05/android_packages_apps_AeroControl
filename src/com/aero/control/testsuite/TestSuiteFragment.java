package com.aero.control.testsuite;

import android.app.ActionBar;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceFragment;
import android.preference.PreferenceManager;
import android.preference.PreferenceScreen;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import com.aero.control.R;
import com.aero.control.helpers.ThemeHelper;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fragment for running CPU benchmarks using the LINPACK test. Provides options
 * to run the benchmark on a single core or all cores and displays the results
 * in MFLOPS.
 */
public class TestSuiteFragment extends PreferenceFragment {
    private static final int WARMUP_RUNS = 5;
    private static final long BENCHMARK_DURATION_MS = 5000L;
    private static final String PREF_USE_ALL_CPUS = "linpack_use_all_cpus";
    private static final String LOG_TAG = TestSuiteFragment.class.getName();
    private static final AtomicBoolean sBenchmarkRunning = new AtomicBoolean(false);

    private ActionBar mActionBar;
    private PreferenceScreen root;
    private RunBenchmark mRunBenchmark;

    @Override // android.preference.PreferenceFragment, android.app.Fragment
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
        addPreferencesFromResource(R.layout.testsuite_fragment);
        this.root = getPreferenceScreen();
        if (Runtime.getRuntime().availableProcessors() <= 1) {
            Preference useAllCpusPreference = this.root.findPreference(PREF_USE_ALL_CPUS);
            if (useAllCpusPreference != null) {
                PreferenceCategory category =
                        (PreferenceCategory) this.root.findPreference("testsuite_settings");
                if (category != null) {
                    category.removePreference(useAllCpusPreference);
                } else {
                    this.root.removePreference(useAllCpusPreference);
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 21) {
            this.mActionBar = getActivity().getActionBar();
            this.mActionBar.setTitle(getText(R.string.slider_test_suite_settings));
        } else {
            TextView mActionBarTitle = (TextView) getActivity().findViewById(getResources().getIdentifier("action_bar_title", "id", "android"));
            mActionBarTitle.setText(R.string.slider_test_suite_settings);
        }
        loadSettings();
    }

    public void loadSettings() {
        Preference lpPreference = this.root.findPreference("linpack_test");
        lpPreference.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() { // from class: com.aero.control.testsuite.TestSuiteFragment.1
            @Override // android.preference.Preference.OnPreferenceClickListener
            public boolean onPreferenceClick(Preference preference) {
                startBenchmark();
                return false;
            }
        });
    }

    private void startBenchmark() {
        if (!sBenchmarkRunning.compareAndSet(false, true)) {
            Log.e(LOG_TAG, "Benchmark already running, ignoring request");
            return;
        }
        boolean useAllCpus = PreferenceManager.getDefaultSharedPreferences(getActivity()).getBoolean(PREF_USE_ALL_CPUS, false);
        int availableProcessors = Runtime.getRuntime().availableProcessors();
        int workerCount = useAllCpus ? Math.max(1, availableProcessors) : Math.max(1, availableProcessors - 1);
        this.mRunBenchmark = new RunBenchmark(workerCount, useAllCpus, availableProcessors);
        this.mRunBenchmark.execute(new Void[0]);
    }

    private int getLinpackDialogTheme() {
        String theme = ThemeHelper.getTheme(getActivity());
        if (ThemeHelper.THEME_LIGHT.equals(theme)) {
            return R.style.AeroDialog_Light_Alert_Linpack;
        }
        if (ThemeHelper.THEME_DARK.equals(theme)) {
            return R.style.AeroDialog_Dark_Alert_Linpack;
        }
        // The System theme inherits the platform dialog theme, which follows the
        // platform colors (and night mode) on its own.
        return 0;
    }

    @Override // android.app.Fragment
    public void onDestroyView() {
        if (this.mRunBenchmark != null) {
            this.mRunBenchmark.cancel(true);
            this.mRunBenchmark = null;
        }
        super.onDestroyView();
    }

    private static double runWorker(Linpack lp, AsyncTask<?, ?, ?> task,
            CountDownLatch workersReady, CountDownLatch startSignal,
            AtomicLong targetElapsedRealtimeMs, AtomicBoolean stopWorkers) {
        try {
            for (int i = 0; i < WARMUP_RUNS && !task.isCancelled()
                    && !Thread.currentThread().isInterrupted() && !stopWorkers.get(); i++) {
                lp.run_benchmark();
            }
            if (task.isCancelled() || Thread.currentThread().isInterrupted()
                    || stopWorkers.get()) {
                return 0.0d;
            }
            lp.resetBenchmark();
        } finally {
            workersReady.countDown();
        }
        try {
            startSignal.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0.0d;
        }
        if (task.isCancelled() || Thread.currentThread().isInterrupted()
                || stopWorkers.get()) {
            return 0.0d;
        }
        long target = targetElapsedRealtimeMs.get();
        boolean measured = false;
        while (SystemClock.elapsedRealtime() < target && !task.isCancelled()
                && !Thread.currentThread().isInterrupted() && !stopWorkers.get()) {
            lp.run_benchmark();
            measured = true;
        }
        return measured ? lp.getMFlops() : 0.0d;
    }

    private class RunBenchmark extends AsyncTask<Void, Void, Double> {
        AlertDialog progressDialog;
        private String modeText;
        private final int workerCount;
        private final boolean useAllCpus;
        private final int availableProcessors;
        private final AtomicReference<RuntimeException> workerFailure =
                new AtomicReference<>();

        private RunBenchmark(int workerCount, boolean useAllCpus, int availableProcessors) {
            this.workerCount = workerCount;
            this.useAllCpus = useAllCpus;
            this.availableProcessors = availableProcessors;
        }

        private String getModeText() {
            int modeResource;
            if (this.useAllCpus) {
                modeResource = this.availableProcessors == 1
                        ? R.string.testsuite_mode_all_cpus_single_cpu
                        : R.string.testsuite_mode_all_cpus;
            } else {
                modeResource = this.availableProcessors == 1
                        ? R.string.testsuite_mode_responsive_single_cpu
                        : R.string.testsuite_mode_responsive;
            }
            return TestSuiteFragment.this.getString(modeResource);
        }

        @Override // android.os.AsyncTask
        protected void onPreExecute() {
            super.onPreExecute();
            this.modeText = getModeText();
            int dialogTheme = TestSuiteFragment.this.getLinpackDialogTheme();
            AlertDialog.Builder builder = dialogTheme == 0
                    ? new AlertDialog.Builder(TestSuiteFragment.this.getActivity())
                    : new AlertDialog.Builder(TestSuiteFragment.this.getActivity(), dialogTheme);
            View progressView = LayoutInflater.from(TestSuiteFragment.this.getActivity())
                    .inflate(R.layout.linpack_progress_dialog, null);
            this.progressDialog = builder
                    .setTitle(R.string.testsuite_linpack_running)
                    .setView(progressView)
                    .setCancelable(false)
                    .setNegativeButton(R.string.cancel, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            RunBenchmark.this.cancel(true);
                        }
                    })
                    .create();
            this.progressDialog.show();
        }

        @Override // android.os.AsyncTask
        public Double doInBackground(Void... params) {
            final double[] results = new double[this.workerCount];
            final CountDownLatch latch = new CountDownLatch(this.workerCount);
            final CountDownLatch workersReady = new CountDownLatch(this.workerCount);
            final CountDownLatch startSignal = new CountDownLatch(1);
            final AtomicLong targetElapsedRealtimeMs = new AtomicLong();
            final AtomicBoolean stopWorkers = new AtomicBoolean(false);
            final Thread[] workers = new Thread[this.workerCount];
            for (int i = 0; i < this.workerCount; i++) {
                final int slot = i;
                Thread mWorker = new Thread(new Runnable() { // from class: com.aero.control.testsuite.TestSuiteFragment.2
                    @Override // java.lang.Runnable
                    public void run() {
                        try {
                            results[slot] = runWorker(new Linpack(), RunBenchmark.this,
                                    workersReady, startSignal, targetElapsedRealtimeMs,
                                    stopWorkers);
                        } catch (CancellationException e) {
                            if (!RunBenchmark.this.isCancelled()) {
                                recordWorkerFailure(e, stopWorkers);
                            }
                        } catch (RuntimeException e) {
                            recordWorkerFailure(e, stopWorkers);
                        } finally {
                            latch.countDown();
                        }
                    }
                });
                workers[i] = mWorker;
                mWorker.start();
            }
            Log.e(LOG_TAG, "Running now!");
            try {
                workersReady.await();
                targetElapsedRealtimeMs.set(
                        SystemClock.elapsedRealtime() + BENCHMARK_DURATION_MS);
                startSignal.countDown();
                latch.await();
            } catch (InterruptedException e) {
                startSignal.countDown();
                for (Thread worker : workers) {
                    worker.interrupt();
                }
                for (Thread worker : workers) {
                    while (worker.isAlive()) {
                        try {
                            worker.join();
                        } catch (InterruptedException ie) {
                            // Keep joining; restore interruption after all workers have exited.
                        }
                    }
                }
                Thread.currentThread().interrupt();
                return null;
            }
            if (this.workerFailure.get() != null) {
                return null;
            }
            double mflops = 0.0d;
            for (double result : results) {
                mflops += result;
            }
            Log.i(LOG_TAG, "Stopped the test. Mode: " + this.modeText + ", CPUs: " + this.workerCount + ", Total MFlop sum: " + mflops);
            return Double.valueOf(mflops);
        }

        private void recordWorkerFailure(RuntimeException failure, AtomicBoolean stopWorkers) {
            if (this.workerFailure.compareAndSet(null, failure)) {
                Log.e(LOG_TAG, "Linpack worker failed", failure);
            }
            stopWorkers.set(true);
        }

        @Override // android.os.AsyncTask
        public void onPostExecute(Double result) {
            super.onPostExecute(result);
            sBenchmarkRunning.set(false);
            if (this.progressDialog != null && this.progressDialog.isShowing()) {
                this.progressDialog.dismiss();
            }
            if (!TestSuiteFragment.this.isAdded() || TestSuiteFragment.this.getActivity() == null) {
                return;
            }
            if (this.workerFailure.get() != null || result == null) {
                if (this.workerFailure.get() == null) {
                    Log.e(LOG_TAG, "Linpack benchmark completed without a result");
                }
                Toast.makeText(TestSuiteFragment.this.getActivity(),
                        R.string.hardware_operation_failed, Toast.LENGTH_LONG).show();
                return;
            }
            int dialogTheme = TestSuiteFragment.this.getLinpackDialogTheme();
            AlertDialog.Builder builder = dialogTheme == 0
                    ? new AlertDialog.Builder(TestSuiteFragment.this.getActivity())
                    : new AlertDialog.Builder(TestSuiteFragment.this.getActivity(), dialogTheme);
            builder.setTitle(R.string.testsuite_result_title);
            builder.setMessage(TestSuiteFragment.this.getString(
                    R.string.testsuite_result_message,
                    String.valueOf(result), this.modeText, Integer.valueOf(this.workerCount)));
            builder.show();
        }

        @Override // android.os.AsyncTask
        protected void onCancelled() {
            super.onCancelled();
            sBenchmarkRunning.set(false);
            if (this.progressDialog != null && this.progressDialog.isShowing()) {
                this.progressDialog.dismiss();
            }
        }
    }
}
