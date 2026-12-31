package com.awqat.masjid;

import android.os.Bundle;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.EnumMap;
import java.util.Map;

import static com.awqat.masjid.PresetReminders.Anchor;
import static com.awqat.masjid.PresetReminders.MAX_OFFSET;

/** Separate sunrise alerts. The old single preset is input to migration only. */
final class SunriseAlerts {
    enum Slot {
        BEFORE("sunriseBefore", R.string.sunrise_alert_before),
        AT("sunriseAt", R.string.sunrise_alert_at),
        AFTER("sunriseAfter", R.string.sunrise_alert_after);

        final String key;
        final int title;

        Slot(String key, int title) {
            this.key = key;
            this.title = title;
        }

        int offset(int minutes) {
            int duration = Math.max(1, Math.min(MAX_OFFSET, minutes));
            return this == AT ? 0 : this == BEFORE ? -duration : duration;
        }
    }

    record Rule(Slot slot, boolean enabled, Anchor anchor, int offset, int clock, int days,
                String sound, boolean popup, AlertOptions alertOptions) {
        Rule {
            if (slot != Slot.AT) anchor = Anchor.SUNRISE;
            offset = Math.max(-MAX_OFFSET, Math.min(MAX_OFFSET, offset));
            if (anchor == Anchor.SUNRISE) offset = slot.offset(Math.abs(offset));
            clock = Math.max(0, Math.min(1439, clock));
            days &= PresetReminders.ALL_WEEKDAYS;
        }

        int minutes() { return Math.abs(offset); }

        // Snoozes keep the original occurrence even when the reminder crossed midnight.
        long deadline(long origin) {
            return slot == Slot.BEFORE ? origin + minutes() * 60_000L : 0L;
        }

        Rule withEnabled(boolean v) {
            return new Rule(slot, v, anchor, offset, clock, days, sound, popup, alertOptions);
        }
        Rule withMinutes(int v) {
            return new Rule(slot, enabled, Anchor.SUNRISE, slot.offset(v), clock, days, sound, popup, alertOptions);
        }
        Rule withSound(String v) {
            return new Rule(slot, enabled, anchor, offset, clock, days, v, popup, alertOptions);
        }
        Rule withPopup(boolean v) {
            return new Rule(slot, enabled, anchor, offset, clock, days, sound, v, alertOptions);
        }
        Rule withDays(int v) {
            return new Rule(slot, enabled, anchor, offset, clock, v, sound, popup, alertOptions);
        }
        Rule withAlertOptions(AlertOptions v) {
            return new Rule(slot, enabled, anchor, offset, clock, days, sound, popup, v);
        }
        Rule withAnchor(Anchor v) {
            return new Rule(slot, enabled, v, offset, clock, days, sound, popup, alertOptions);
        }
        Rule withClock(int v) {
            return new Rule(slot, enabled, anchor, offset, v, days, sound, popup, alertOptions);
        }

        ZonedDateTime time(LocalDate day, AppSettings settings, Map<PrayerEngine.Prayer, ZonedDateTime> times) {
            if (!enabled || (days & PresetReminders.dayBit(day.getDayOfWeek())) == 0) return null;
            if (anchor == Anchor.CLOCK) return day.atTime(clock / 60, clock % 60).atZone(settings.zone());
            ZonedDateTime value = times.get(anchor.prayer);
            return value == null ? null : value.plusMinutes(offset);
        }

        String encode() {
            try {
                return new JSONObject().put("enabled", enabled).put("anchor", anchor.name()).put("offset", offset)
                        .put("clock", clock).put("days", days).put("sound", sound).put("popup", popup)
                        .put("alert", alertOptions.json()).toString();
            } catch (JSONException impossible) {
                throw new IllegalStateException("Unable to encode sunrise settings", impossible);
            }
        }
    }

    private SunriseAlerts() {}

    static Slot legacySlot(AppSettings settings) {
        var old = settings.presetDaily.get(PresetReminders.Kind.SUNRISE);
        if (old.anchor() != Anchor.SUNRISE || old.offset() == 0) return Slot.AT;
        return old.offset() < 0 ? Slot.BEFORE : Slot.AFTER;
    }

    static String key(AppSettings settings, LocalDate day, Slot slot) {
        // A pending snooze and a delivery already recorded by the previous version keep their identity.
        return day + "/sunrise" + (slot == legacySlot(settings) ? "" : "/" + slot.name());
    }

    static boolean isEvent(String key) {
        return key != null && key.startsWith("/sunrise", 10) && key.charAt(4) == '-' && key.charAt(7) == '-';
    }

    static Rule current(AppSettings settings, Bundle event, long origin) {
        String key = event.getString("key");
        if (!isEvent(key)) return null;
        try {
            LocalDate day = LocalDate.parse(key.substring(0, 10));
            Slot slot = event.containsKey("sunriseSlot") ? Slot.valueOf(event.getString("sunriseSlot", ""))
                    : legacySlot(settings);
            if (!key.equals(key(settings, day, slot))) return null;
            Rule rule = settings.sunrise(slot);
            ZonedDateTime at = rule.time(day, settings, settings.prayerTimes(day));
            return at != null && at.toInstant().toEpochMilli() == origin ? rule : null;
        } catch (java.time.DateTimeException | IllegalArgumentException malformed) {
            return null;
        }
    }

    static EnumMap<Slot, Rule> load(AppSettings settings, AppSettings.Values values) {
        var rules = new EnumMap<Slot, Rule>(Slot.class);
        var old = settings.presetDaily.get(PresetReminders.Kind.SUNRISE);
        for (Slot slot : Slot.values()) {
            Rule rule = decode(slot, values.getString(slot.key, ""));
            if (rule == null && values.get(slot.key) == null && slot == legacySlot(settings)) {
                String sound = switch (old.sound().type()) {
                    case SILENT -> AppSettings.IQAMA_NO_SOUND;
                    case CUSTOM -> old.sound().custom();
                    default -> "builtin:" + old.sound().type().name();
                };
                rule = new Rule(slot, old.enabled() && settings.otherNotifications, old.anchor(), old.offset(),
                        old.clock(), old.days(), sound, settings.popupReminders, old.alertOptions());
            }
            if (rule == null) rule = new Rule(slot, false, Anchor.SUNRISE, slot.offset(10), 420,
                    PresetReminders.ALL_WEEKDAYS, CueSounds.EARLY_DEFAULT, true, AlertOptions.LEGACY);
            rules.put(slot, rule);
        }
        return rules;
    }

    static void snapshot(AppSettings settings, Bundle values) {
        for (Slot slot : Slot.values()) values.putString(slot.key, settings.sunrise(slot).encode());
    }

    static Slot forKey(String key) {
        for (Slot slot : Slot.values()) if (slot.key.equals(key)) return slot;
        return null;
    }

    static Rule decode(Slot slot, Object raw) {
        if (!(raw instanceof String encoded) || encoded.isEmpty() || encoded.length() > 4096) return null;
        try {
            JSONObject data = new JSONObject(encoded);
            if (!(data.get("enabled") instanceof Boolean enabled) || !(data.get("popup") instanceof Boolean popup)
                    || !(data.get("sound") instanceof String sound) || sound.isEmpty()
                    || !(data.get("offset") instanceof Integer offset) || !(data.get("clock") instanceof Integer clock)
                    || !(data.get("days") instanceof Integer days)) return null;
            Anchor anchor = Anchor.valueOf(data.getString("anchor"));
            JSONObject alert = data.getJSONObject("alert");
            if (!AlertOptions.validStored(alert.toString())) return null;
            Rule rule = new Rule(slot, enabled, anchor, offset, clock, days, sound, popup, AlertOptions.fromJson(alert));
            return rule.offset == offset && rule.clock == clock && rule.days == days && rule.anchor == anchor ? rule : null;
        } catch (JSONException | IllegalArgumentException malformed) {
            return null;
        }
    }

    static String remapAudio(String encoded, BackupData.AudioNames names) throws JSONException, IOException {
        JSONObject data = new JSONObject(encoded);
        String sound = data.getString("sound");
        if (CueSounds.BUILT_IN.containsKey(sound)) return encoded;
        String mapped = ReminderAudio.validCustomSound(sound) ? "" : names.translate(sound);
        return data.put("sound", mapped.isEmpty() ? CueSounds.EARLY_DEFAULT : mapped).toString();
    }
}
