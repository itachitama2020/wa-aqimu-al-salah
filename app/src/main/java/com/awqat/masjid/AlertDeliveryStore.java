package com.awqat.masjid;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;

/** Device-local delivery receipts. No settings, alert text, or recordings belong here. */
final class AlertDeliveryStore extends SQLiteOpenHelper {
    static final String LEGACY = "delivered_prayer_alarms";
    static final String DATABASE = LEGACY + ".db";
    static final long RETENTION = TimeUnit.DAYS.toMillis(8);
    private static final int RECENT_LIMIT = 128;
    // Read only on storage failures. Never retain an Activity or influence normal SQL claims.
    private static final Map<Context, LinkedHashMap<String, Long>> RECENT = new WeakHashMap<>();
    private static final String INSERT =
            "INSERT OR IGNORE INTO deliveries(event_key, delivered_ms) VALUES (?, ?)";

    private AlertDeliveryStore(Context context) {
        super(context, DATABASE, null, 1);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE deliveries (event_key TEXT NOT NULL PRIMARY KEY,"
                + " delivered_ms INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX deliveries_by_time ON deliveries(delivered_ms)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        throw new SQLiteException("Missing delivery migration " + from + " to " + to);
    }

    // SQLite arbitrates duplicate deliveries. Serialize the legacy hand-off and fallback
    // in this process as well. Do no database work during UI-driven rescheduling.
    static synchronized boolean claim(Context context, String key, long now) {
        if (key == null || key.isEmpty()) return false;
        SharedPreferences legacy = context.getSharedPreferences(LEGACY, Context.MODE_PRIVATE);
        Map<String, ?> prior = legacy.getAll();
        long cutoff = now - RETENTION;
        Context app = context.getApplicationContext();
        var recent = RECENT.computeIfAbsent(app == null ? context : app, unused -> new LinkedHashMap<>());
        recent.values().removeIf(time -> time < cutoff);
        boolean claimed;
        try (AlertDeliveryStore helper = new AlertDeliveryStore(context)) {
            claimed = write(helper.getWritableDatabase(), prior, key, now, cutoff);
        } catch (SQLiteException | IllegalStateException | SecurityException unavailable) {
            // Preserve alarm delivery when the device temporarily cannot write SQLite.
            // Receipts from this path are imported on the first successful retry.
            Log.w("PrayerAlerts", "Delivery database unavailable, using local receipts", unavailable);
            if (recent.containsKey(key) || prior.get(key) instanceof Long at && at >= cutoff) return false;
            legacy.edit().putLong(key, now).apply();
            remember(recent, key, now);
            return true;
        }
        if (claimed) remember(recent, key, now);
        // A crash between commit and cleanup is safe: replaying the import is idempotent.
        if (!prior.isEmpty()) legacy.edit().clear().apply();
        return claimed;
    }

    private static void remember(LinkedHashMap<String, Long> recent, String key, long now) {
        recent.remove(key);
        recent.put(key, now);
        if (recent.size() > RECENT_LIMIT) recent.remove(recent.keySet().iterator().next());
    }

    private static boolean write(SQLiteDatabase db, Map<String, ?> prior, String key, long now, long cutoff) {
        db.beginTransaction();
        try (SQLiteStatement insert = db.compileStatement(INSERT)) {
            db.delete("deliveries", "delivered_ms < ?", new String[]{Long.toString(cutoff)});
            for (var entry : prior.entrySet()) {
                if (entry.getValue() instanceof Long at && at >= cutoff && entry.getKey() != null && !entry.getKey().isEmpty()) {
                    insert.bindString(1, entry.getKey());
                    insert.bindLong(2, at);
                    insert.executeInsert();
                }
            }
            insert.bindString(1, key);
            insert.bindLong(2, now);
            boolean claimed = insert.executeInsert() != -1;
            db.setTransactionSuccessful();
            return claimed;
        } finally {
            db.endTransaction();
        }
    }
}
