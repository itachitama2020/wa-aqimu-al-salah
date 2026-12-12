package com.awqat.masjid;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.concurrent.TimeUnit;

public final class AutoUpdateJob extends JobService {
    private static final int JOB_ID = 0x41575154;
    private static final long INTERVAL_MS = TimeUnit.DAYS.toMillis(1);
    private static final long FLEX_MS = TimeUnit.HOURS.toMillis(2);
    private static final String ENABLED = "enabled";
    private static final String RELEASE_ALERTS = "release_alerts";

    private final Handler main = new Handler(Looper.getMainLooper());
    private JobParameters active;

    static boolean enabled(Context context) {
        return preferences(context).getBoolean(ENABLED, false);
    }

    static boolean setEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(ENABLED, enabled).apply();
        return reconcile(context);
    }

    static boolean alertsEnabled(Context context) {
        return preferences(context).getBoolean(RELEASE_ALERTS, false);
    }

    static boolean setAlertsEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(RELEASE_ALERTS, enabled).apply();
        if (!enabled) AppUpdateNotice.clearAvailability(context);
        return reconcile(context);
    }

    static boolean checksEnabled(Context context) {
        return enabled(context) || alertsEnabled(context);
    }

    private static boolean reconcile(Context context) {
        if (checksEnabled(context)) return ensureScheduled(context);

        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler != null) scheduler.cancel(JOB_ID);
        return true;
    }

    static boolean ensureScheduled(Context context) {
        if (!checksEnabled(context)) return false;
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return false;
        JobInfo pending = scheduler.getPendingJob(JOB_ID);
        if (pending != null && pending.getIntervalMillis() == INTERVAL_MS && pending.getFlexMillis() == FLEX_MS) return true;

        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, AutoUpdateJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(INTERVAL_MS, FLEX_MS)
                .setPersisted(true)
                .build();
        try {
            return scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS;
        } catch (SecurityException | IllegalStateException unavailable) {
            Log.w("AutoUpdateJob", "Cannot schedule update checks", unavailable);
            return false;
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("auto_update", Context.MODE_PRIVATE);
    }

    @Override public boolean onStartJob(JobParameters parameters) {
        if (parameters.getJobId() != JOB_ID || !checksEnabled(this) || active != null) return false;

        active = parameters;
        boolean started = AppUpdateInstall.get(this).checkAutomatically(() -> main.post(() -> {
            if (active != parameters) return;
            active = null;
            jobFinished(parameters, false);
        }));
        if (!started) active = null;
        return started;
    }

    @Override public boolean onStopJob(JobParameters parameters) {
        if (parameters.getJobId() == JOB_ID) stopCheck();
        return false;
    }

    @Override public void onDestroy() {
        stopCheck();
        super.onDestroy();
    }

    private void stopCheck() {
        if (active == null) return;
        active = null;
        AppUpdateInstall.get(this).cancelAutomaticCheck();
    }
}
