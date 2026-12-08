package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.time.Instant;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public final class CompactWidgetSettingsTest {
    @Test public void quietStatesShareSpeakerGlyphsAndNeverUsePhoneIcon() {
        assertEquals("speaker", Ui.quietModeGlyph(AppSettings.MuteMode.OFF));
        assertEquals("speaker-muted-vibrate", Ui.quietModeGlyph(AppSettings.MuteMode.VIBRATE));
        assertEquals("speaker-muted", Ui.quietModeGlyph(AppSettings.MuteMode.SILENT));
    }

    @Test public void launcherCanFinishWidgetSetupWithoutChangingAnyOptions() {
        Context context = RuntimeEnvironment.getApplication();
        int id = 53;
        AppWidgetProviderInfo info = new AppWidgetProviderInfo();
        info.provider = new ComponentName(context, PrayerWidget.Clock.class);
        info.initialLayout = R.layout.prayer_focus_widget;
        Shadows.shadowOf(AppWidgetManager.getInstance(context)).addBoundWidget(id, info);
        Intent configure = new Intent(context, PrayerWidgetSettingsActivity.class)
                .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);

        try (var controller = Robolectric.buildActivity(PrayerWidgetSettingsActivity.class, configure).setup()) {
            Activity activity = controller.get();
            View done = visibleText(activity.findViewById(android.R.id.content), activity.getString(R.string.widget_settings_done));
            assertNotNull(done);
            assertTrue(done.performClick());
            assertEquals(Activity.RESULT_OK, Shadows.shadowOf(activity).getResultCode());
            assertEquals(id, Shadows.shadowOf(activity).getResultIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0));
        }
    }

    @Test public void everyCompactWidgetRendersAndCanClearAnExistingTapAction() {
        Context context = RuntimeEnvironment.getApplication();
        AppSettings settings = new AppSettings(context);
        Instant now = Instant.parse("2026-12-08T09:10:00Z");
        Class<?>[] providers = {PrayerWidget.class, PrayerWidget.Countdown.class, PrayerWidget.Clock.class,
                PrayerWidget.Iqama.class, PrayerWidget.Date.class, PrayerWidget.Qibla.class};
        for (Class<?> provider : providers) {
            WidgetInteractionSettings.save(context, WidgetInteractionSettings.TapAction.SETTINGS);
            var rendered = PrayerWidget.views(context, provider, settings, now)
                    .apply(context, new FrameLayout(context));
            View root = rendered.findViewById(R.id.widget_root);
            assertNotNull(provider.getSimpleName(), root);
            assertTrue(provider.getSimpleName(), root.hasOnClickListeners());
            assertEquals(View.VISIBLE, rendered.findViewById(R.id.widget_hijri_date).getVisibility());
            WidgetInteractionSettings.save(context, WidgetInteractionSettings.TapAction.NONE);
            PrayerWidget.views(context, provider, settings, now).reapply(context, rendered);
            assertFalse(provider.getSimpleName(), root.hasOnClickListeners());
        }
    }

    private static View visibleText(View view, String label) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof TextView text && label.contentEquals(text.getText())) return view;
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                View found = visibleText(group.getChildAt(index), label);
                if (found != null) return found;
            }
        }
        return null;
    }
}
