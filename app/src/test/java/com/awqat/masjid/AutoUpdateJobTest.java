package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class AutoUpdateJobTest {
    private Context context;
    private JobScheduler scheduler;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        scheduler = context.getSystemService(JobScheduler.class);
    }

    @Test public void freshInstallDoesNotScheduleChecks() {
        assertFalse(AutoUpdateJob.enabled(context));
        assertFalse(AutoUpdateJob.ensureScheduled(context));
        assertTrue(scheduler.getAllPendingJobs().isEmpty());
    }

    @Test public void optInSchedulesOnePersistedDailyJobRequiringNetwork() throws Exception {
        assertTrue(AutoUpdateJob.setEnabled(context, true));
        assertTrue(AutoUpdateJob.enabled(context));
        assertTrue(AutoUpdateJob.ensureScheduled(context));
        assertTrue(AutoUpdateJob.setEnabled(context, true));

        List<JobInfo> pending = scheduler.getAllPendingJobs();
        assertEquals(1, pending.size());
        JobInfo job = pending.get(0);
        ComponentName service = new ComponentName(context, AutoUpdateJob.class);
        assertEquals(service, job.getService());
        assertTrue(job.isPeriodic());
        assertTrue(job.isPersisted());
        assertEquals(TimeUnit.DAYS.toMillis(1), job.getIntervalMillis());
        assertEquals(TimeUnit.HOURS.toMillis(2), job.getFlexMillis());
        assertEquals(JobInfo.NETWORK_TYPE_ANY, job.getNetworkType());
        assertNotNull(job.getRequiredNetwork());
        var packageInfo = context.getPackageManager()
                .getPackageInfo(context.getPackageName(), PackageManager.GET_PERMISSIONS);
        assertTrue(List.of(packageInfo.requestedPermissions).contains(Manifest.permission.ACCESS_NETWORK_STATE));
        assertTrue(List.of(packageInfo.requestedPermissions).contains(Manifest.permission.RECEIVE_BOOT_COMPLETED));
        var info = context.getPackageManager().getServiceInfo(service, 0);
        assertEquals("android.permission.BIND_JOB_SERVICE", info.permission);
        assertFalse(info.exported);
    }

    @Test public void packageUpgradeReplacesThePreviousHourlyJobWithoutResettingOptIn() {
        assertTrue(AutoUpdateJob.setEnabled(context, true));
        JobInfo current = scheduler.getAllPendingJobs().get(0);
        JobInfo hourly = new JobInfo.Builder(current.getId(), current.getService())
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(TimeUnit.HOURS.toMillis(1), TimeUnit.MINUTES.toMillis(5))
                .setPersisted(true)
                .build();
        assertEquals(JobScheduler.RESULT_SUCCESS, scheduler.schedule(hourly));

        new AlertReceiver().onReceive(context, new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));

        assertTrue(AutoUpdateJob.enabled(context));
        assertEquals(1, scheduler.getAllPendingJobs().size());
        assertEquals(TimeUnit.DAYS.toMillis(1), scheduler.getPendingJob(current.getId()).getIntervalMillis());
    }

    @Test public void foregroundRecoversADeletedJobAndOptOutClearsIt() {
        assertTrue(AutoUpdateJob.setEnabled(context, true));
        int id = scheduler.getAllPendingJobs().get(0).getId();
        scheduler.cancel(id);
        assertNull(scheduler.getPendingJob(id));

        assertTrue(AutoUpdateJob.ensureScheduled(context));
        assertNotNull(scheduler.getPendingJob(id));
        assertTrue(AutoUpdateJob.setEnabled(context, false));
        assertFalse(AutoUpdateJob.enabled(context));
        assertFalse(AutoUpdateJob.ensureScheduled(context));
        assertNull(scheduler.getPendingJob(id));
    }

    @Test public void eitherOptionKeepsTheSameDailyJobScheduled() {
        assertTrue(AutoUpdateJob.setAlertsEnabled(context, true));
        assertTrue(AutoUpdateJob.alertsEnabled(context));
        assertFalse(AutoUpdateJob.enabled(context));
        int id = scheduler.getAllPendingJobs().get(0).getId();

        assertTrue(AutoUpdateJob.setEnabled(context, true));
        assertTrue(AutoUpdateJob.setEnabled(context, false));
        assertNotNull(scheduler.getPendingJob(id));
        assertEquals(1, scheduler.getAllPendingJobs().size());

        assertTrue(AutoUpdateJob.setEnabled(context, true));
        assertTrue(AutoUpdateJob.setAlertsEnabled(context, false));
        assertFalse(AutoUpdateJob.alertsEnabled(context));
        assertNotNull(scheduler.getPendingJob(id));

        assertTrue(AutoUpdateJob.setEnabled(context, false));
        assertNull(scheduler.getPendingJob(id));
    }
}
