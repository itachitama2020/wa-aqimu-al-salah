package com.awqat.masjid;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Android plays notification sounds itself and does not send the app a completion callback. */
final class NotificationSoundExpiry {
    private static final Executor READER = Executors.newSingleThreadExecutor();
    private static final long UNKNOWN_MS = 5000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable close;
    private final long posted;
    private final long deadline;
    private long duration = UNKNOWN_MS;
    private boolean cancelled;

    NotificationSoundExpiry(AdhanScreen screen, Bundle data) {
        posted = data.getLong("soundPostedAt");
        deadline = data.getLong("alertDeadline", Long.MAX_VALUE);
        close = screen::finish;
        Context app = screen.getApplicationContext();
        Uri sound = Uri.parse(data.getString("screenSound"));
        WeakReference<NotificationSoundExpiry> owner = new WeakReference<>(this);
        Handler handler = main;
        READER.execute(() -> {
            long length = readDuration(app, sound);
            handler.post(() -> {
                NotificationSoundExpiry current = owner.get();
                if (current == null || current.cancelled) return;
                current.duration = length;
                current.refresh();
            });
        });
    }

    static long remaining(long posted, long length, long now) {
        if (posted < 0 || now < posted || length <= 0) return 0;
        return Math.max(0, length - (now - posted));
    }

    void refresh() {
        main.removeCallbacks(close);
        long left = remaining(posted, duration, SystemClock.elapsedRealtime());
        left = Math.min(left, deadline - System.currentTimeMillis());
        if (left <= 0) close.run();
        else main.postDelayed(close, left);
    }

    void cancel() {
        cancelled = true;
        main.removeCallbacks(close);
    }

    private static long readDuration(Context context, Uri sound) {
        // Read metadata only. Never start another player or modify interruption policy.
        try {
            int type = RingtoneManager.getDefaultType(sound);
            Uri actual = type < 0 ? sound : RingtoneManager.getActualDefaultRingtoneUri(context, type);
            if (actual == null) return 0;
            try (var file = context.getContentResolver().openAssetFileDescriptor(actual, "r")) {
                if (file == null) return UNKNOWN_MS;
                MediaMetadataRetriever reader = new MediaMetadataRetriever();
                try {
                    if (file.getDeclaredLength() < 0) reader.setDataSource(file.getFileDescriptor());
                    else reader.setDataSource(file.getFileDescriptor(), file.getStartOffset(), file.getDeclaredLength());
                    long length = Long.parseLong(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                    return length > 0 ? length : UNKNOWN_MS;
                } finally {
                    reader.release(); // close() is unavailable on Android 8 and 9.
                }
            }
        } catch (RuntimeException | java.io.IOException unavailable) {
            return UNKNOWN_MS;
        }
    }
}
