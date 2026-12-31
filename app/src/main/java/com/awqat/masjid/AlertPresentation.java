package com.awqat.masjid;

import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;

import java.lang.ref.WeakReference;

/** Main-thread coordination between playback, system notifications and the ordinary alarm activity. */
final class AlertPresentation {
    private static WeakReference<AdhanScreen> visible = new WeakReference<>(null);

    private AlertPresentation() {}

    static Intent screen(Context context, String key, String title, String body,
                         int prayer, int moves, Bundle timed) {
        String id = timed == null ? key : timed.getString("token");
        Uri uri = new Uri.Builder().scheme(timed == null ? "awqat-screen" : "awqat-alert")
                .authority(context.getPackageName()).appendPath(id).build();
        Intent intent = new Intent(context, AdhanScreen.class).setData(uri)
                .putExtra("title", title).putExtra("body", body)
                .putExtra("playbackScreen", context instanceof AdhanService)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (timed == null) {
            return intent.putExtra("alertKind", "adhan").putExtra("prayer", prayer)
                    .putExtra("stopMoves", moves).putExtra("key", key);
        }
        if (timed.containsKey("stopMoves")) intent.putExtra("stopMoves", timed.getInt("stopMoves"));
        return intent.putExtra(TimedAlerts.SERVICE_DATA, timed)
                .putExtra("alertKind", timed.getString("alertKind", "reminder"))
                .putExtra("prayer", timed.getInt("prayer", -1));
    }

    // Locked devices use the system full-screen notification. On an unlocked device
    // Android usually displays only a banner unless the user granted special access.
    static void show(Context context, String key, String title, String body,
                     int prayer, int moves, Bundle timed) {
        if (key == null || timed != null && (!timed.getBoolean("useScreen", true)
                || !TimedAlerts.isCurrent(context, timed))) return;
        try {
            PowerManager power = context.getSystemService(PowerManager.class);
            KeyguardManager lock = context.getSystemService(KeyguardManager.class);
            if (power == null || !power.isInteractive() || lock == null || lock.isKeyguardLocked()
                    || !Settings.canDrawOverlays(context)) return;
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager == null || !manager.areNotificationsEnabled()) return;
            var channel = manager.getNotificationChannel(timed == null
                    ? AlertScheduler.POPUP_CHANNEL : TimedAlerts.ALARM_CHANNEL);
            if (channel == null || channel.getImportance() < NotificationManager.IMPORTANCE_HIGH) return;
            if (timed != null) {
                var base = manager.getNotificationChannel(TimedAlerts.CHANNEL);
                if (base == null || base.getImportance() < NotificationManager.IMPORTANCE_DEFAULT) return;
            }
            context.startActivity(screen(context, key, title, body, prayer, moves, timed));
        } catch (SecurityException | IllegalStateException | android.content.ActivityNotFoundException denied) {
            Log.i("PrayerAlerts", "Alarm screen available through its notification", denied);
        }
    }

    static void attach(AdhanScreen screen) {
        visible = new WeakReference<>(screen);
    }

    static void detach(AdhanScreen screen) {
        if (visible.get() == screen) visible.clear();
    }

    static void close(String key, Bundle timed) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> close(key, timed));
            return;
        }
        AdhanScreen screen = visible.get();
        if (screen == null || screen.isFinishing()) return;
        Intent intent = screen.getIntent();
        Bundle active = intent.getBundleExtra(TimedAlerts.SERVICE_DATA);
        if (timed == null) {
            if (active != null || key == null || !key.equals(intent.getStringExtra("key"))) return;
        } else if (active == null || timed.getString("token") == null
                || !timed.getString("token").equals(active.getString("token"))) return;
        screen.finish();
    }
}
