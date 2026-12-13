package com.awqat.masjid;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.util.Log;

import java.util.concurrent.TimeUnit;

public final class DriveBackupJobService extends JobService {
    static final int JOB_ID = 0x41575142;
    static final long INTERVAL_MS = TimeUnit.MINUTES.toMillis(15);
    private static final String NOT_BEFORE = "notBefore";

    private final Handler main = new Handler(Looper.getMainLooper());
    private JobParameters running;

    static void schedule(Context context, long notBefore, long delay, boolean replacePending, boolean needsNetwork) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        try {
            JobInfo pending = scheduler.getPendingJob(JOB_ID);
            int network = needsNetwork ? JobInfo.NETWORK_TYPE_ANY : JobInfo.NETWORK_TYPE_NONE;
            if (!replacePending && pending != null && pending.getExtras().getLong(NOT_BEFORE) == notBefore
                    && pending.getNetworkType() == network) return;
            PersistableBundle extras = new PersistableBundle();
            extras.putLong(NOT_BEFORE, notBefore);
            JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, DriveBackupJobService.class))
                    .setExtras(extras)
                    .setMinimumLatency(Math.max(0, delay))
                    .setRequiredNetworkType(network)
                    .setBackoffCriteria(INTERVAL_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .setPersisted(true)
                    .build();
            if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) {
                Log.w("DriveBackupJob", "Android did not schedule the backup");
            }
        } catch (SecurityException | IllegalStateException unavailable) {
            Log.w("DriveBackupJob", "Cannot schedule a background backup", unavailable);
        }
    }

    static void cancel(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler != null) scheduler.cancel(JOB_ID);
    }

    @Override public boolean onStartJob(JobParameters parameters) {
        if (parameters.getJobId() != JOB_ID || running != null) return false;
        DriveBackups backups = DriveBackups.get(this);
        running = parameters;
        main.post(() -> {
            if (running != parameters) return;
            if (!backups.startAutomaticSave(() -> complete(parameters))) {
                complete(parameters);
                backups.rescheduleIncompleteAutomaticSave();
            }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters parameters) {
        if (running != parameters) return false;
        running = null;
        return DriveBackups.get(this).automaticSavePending();
    }

    private void complete(JobParameters parameters) {
        if (running != parameters) return;
        running = null;
        jobFinished(parameters, false);
    }
}
