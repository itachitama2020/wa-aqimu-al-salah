package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Context;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLocationManager;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, shadows = PrayerLocationTest.DeferredGeocoder.class)
public class PrayerLocationTest {
    private Context context;
    private ShadowLocationManager manager;

    @Before public void setup() {
        var application = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION);
        context = application;
        manager = Shadows.shadowOf(context.getSystemService(LocationManager.class));
        manager.setLocationEnabled(true);
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true);
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true);
        DeferredGeocoder.pending = null;
    }

    @Test public void areaLabelUsesAdministrativeFieldsAndNeverCopiesStreetDetails() {
        Address address = new Address(Locale.ENGLISH);
        address.setAddressLine(0, "14 Example Street, Baghdad");
        address.setFeatureName("Private home");
        address.setThoroughfare("Example Street");
        address.setSubThoroughfare("14");
        address.setPhone("+964 0000");
        assertNull(PrayerLocation.areaName(List.of(address), true));

        address.setSubLocality("Example Street");
        address.setLocality("Baghdad");
        assertEquals("Baghdad", PrayerLocation.areaName(List.of(address), true));
        address.setSubLocality("هاتف ١٢ ٣٤ ٥٦ ٧٨");
        assertEquals("Baghdad", PrayerLocation.areaName(List.of(address), true));
        address.setSubLocality("حي ٧ نيسان");
        assertEquals("حي ٧ نيسان", PrayerLocation.areaName(List.of(address), true));
        address.setSubLocality("Al Mansour");
        address.setAdminArea("Baghdad Governorate");
        assertEquals("Al Mansour", PrayerLocation.areaName(List.of(address), true));
        assertEquals("Baghdad", PrayerLocation.areaName(List.of(address), false));
        address.setLocality(null);
        assertEquals("Baghdad Governorate", PrayerLocation.areaName(List.of(address), false));
    }

    @Test public void preciseGpsHasPriorityOverAnAvailableNetworkFix() {
        manager.setLastKnownLocation(LocationManager.NETWORK_PROVIDER, fix(LocationManager.NETWORK_PROVIDER, 33.7, 3_000));
        PrayerLocation location = new PrayerLocation(context);
        AtomicReference<PrayerLocation.Result> result = new AtomicReference<>();
        assertTrue(location.start(true, Locale.ENGLISH, result::set));
        assertNull(DeferredGeocoder.pending);
        manager.simulateLocation(fix(LocationManager.GPS_PROVIDER, 33.31, 20));
        idle();
        assertNotNull(DeferredGeocoder.pending);
        assertEquals(33.31, DeferredGeocoder.latitude, 0.0001);
        assertTrue(manager.getLocationUpdateListeners().isEmpty());
        DeferredGeocoder.pending.onGeocode(List.of(baghdadAddress()));
        idle();
        assertEquals("المنصور", result.get().area);
        assertEquals(33.31, result.get().latitude, 0.0001);
        assertEquals(ZoneId.systemDefault(), result.get().zone);
    }

    @Test public void networkFixWorksWithoutFinePermissionAndUsesCityLevelName() {
        manager.setLastKnownLocation(LocationManager.NETWORK_PROVIDER, fix(LocationManager.NETWORK_PROVIDER, 33.37, 3_000));
        PrayerLocation location = new PrayerLocation(context);
        AtomicReference<PrayerLocation.Result> result = new AtomicReference<>();
        assertTrue(location.start(false, Locale.ENGLISH, result::set));
        assertNotNull(DeferredGeocoder.pending);
        assertTrue(manager.getLocationUpdateListeners(LocationManager.GPS_PROVIDER).isEmpty());
        DeferredGeocoder.pending.onGeocode(List.of(baghdadAddress()));
        idle();
        assertEquals("بغداد", result.get().area);
        assertEquals(33.37, result.get().latitude, 0.0001);
    }

    @Test public void cachedNetworkFixIsUsedWhenGpsDoesNotAnswer() {
        manager.setLastKnownLocation(LocationManager.NETWORK_PROVIDER, fix(LocationManager.NETWORK_PROVIDER, 33.37, 3_000));
        PrayerLocation location = new PrayerLocation(context);
        assertTrue(location.start(true, Locale.ENGLISH, ignored -> {}));
        assertNull(DeferredGeocoder.pending);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(7));
        assertNotNull(DeferredGeocoder.pending);
        assertEquals(33.37, DeferredGeocoder.latitude, 0.0001);
        assertTrue(manager.getLocationUpdateListeners().isEmpty());
        location.cancel();
    }

    @Test public void nameTimeoutKeepsCoordinatesAndIgnoresTheLateName() {
        manager.setLastKnownLocation(LocationManager.GPS_PROVIDER, fix(LocationManager.GPS_PROVIDER, 33.31, 20));
        PrayerLocation location = new PrayerLocation(context);
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<PrayerLocation.Result> result = new AtomicReference<>();
        assertTrue(location.start(true, Locale.ENGLISH, resolved -> {
            calls.incrementAndGet();
            result.set(resolved);
        }));
        assertNotNull(DeferredGeocoder.pending);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(9));
        assertEquals(1, calls.get());
        assertEquals(33.31, result.get().latitude, 0.0001);
        assertNull(result.get().area);
        DeferredGeocoder.pending.onGeocode(List.of(baghdadAddress()));
        idle();
        assertEquals(1, calls.get());
    }

    @Test public void firstLocationMenuItemStartsGpsAndTheNamedAreaSavesWithItsDraft() {
        manager.setLastKnownLocation(LocationManager.GPS_PROVIDER, fix(LocationManager.GPS_PROVIDER, 33.31, 20));
        try (var activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity main = activity.get();
            main.openTab(3);
            tap(main, "الموقع والحساب");
            tap(main, main.getString(R.string.location_area));
            startGps(main);
            DeferredGeocoder.pending.onGeocode(List.of(baghdadAddress()));
            idle();
            assertEquals("المنصور", main.settings.city);
            assertFalse("المنصور".equals(new AppSettings(context).city));
            tap(main, main.getString(R.string.settings_save));
            AppSettings saved = new AppSettings(context);
            assertEquals("المنصور", saved.city);
            assertEquals(33.31, saved.latitude, 0.0001);
            assertEquals(44.40, saved.longitude, 0.0001);
            assertEquals(ZoneId.systemDefault().getId(), saved.zoneId);
        }
    }

    @Test public void switchingTabAndRecreatingDropPendingAreaLookups() {
        manager.setLastKnownLocation(LocationManager.GPS_PROVIDER, fix(LocationManager.GPS_PROVIDER, 33.31, 20));
        try (var activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity main = activity.get();
            main.openTab(3);
            tap(main, "الموقع والحساب");
            tap(main, main.getString(R.string.location_area));
            startGps(main);
            Geocoder.GeocodeListener abandonedSection = DeferredGeocoder.pending;
            main.openTab(0);
            abandonedSection.onGeocode(List.of(baghdadAddress()));
            idle();
            assertFalse("المنصور".equals(main.settings.city));

            main.openTab(3);
            tap(main, "الموقع والحساب");
            tap(main, main.getString(R.string.location_area));
            startGps(main);
            Geocoder.GeocodeListener beforeRotation = DeferredGeocoder.pending;
            activity.recreate();
            beforeRotation.onGeocode(List.of(baghdadAddress()));
            idle();
            assertFalse("المنصور".equals(activity.get().settings.city));
            assertFalse("المنصور".equals(new AppSettings(context).city));
        }
    }

    private static Location fix(String provider, double latitude, float accuracy) {
        Location location = new Location(provider);
        location.setLatitude(latitude);
        location.setLongitude(44.40);
        location.setAccuracy(accuracy);
        location.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        location.setTime(System.currentTimeMillis());
        return location;
    }

    private static Address baghdadAddress() {
        Address address = new Address(Locale.forLanguageTag("ar"));
        address.setSubLocality("المنصور");
        address.setLocality("بغداد");
        return address;
    }

    private static void startGps(MainActivity main) {
        AlertDialog menu = ShadowAlertDialog.getLatestAlertDialog();
        var choices = menu.getListView();
        assertEquals(main.getString(R.string.location_choose_gps), choices.getItemAtPosition(0));
        choices.performItemClick(null, 0, choices.getItemIdAtPosition(0));
        assertNotNull(DeferredGeocoder.pending);
    }

    private static void tap(MainActivity main, String label) {
        View view = find(main.findViewById(android.R.id.content),
                child -> child instanceof TextView text && label.contentEquals(text.getText()) && action(text) != null);
        assertNotNull(label, view);
        assertTrue(action(view).performClick());
    }

    private static View action(View view) {
        for (View parent = view; parent != null; parent = parent.getParent() instanceof View next ? next : null) {
            if (parent.isEnabled() && parent.isClickable()) return parent;
        }
        return null;
    }

    private static View find(View root, Predicate<View> matcher) {
        if (matcher.test(root)) return root;
        if (root instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                View match = find(group.getChildAt(index), matcher);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Implements(Geocoder.class)
    public static class DeferredGeocoder {
        static Geocoder.GeocodeListener pending;
        static double latitude;

        @Implementation protected static boolean isPresent() { return true; }

        @Implementation protected void getFromLocation(double lat, double longitude, int maxResults,
                                                       Geocoder.GeocodeListener listener) {
            latitude = lat;
            pending = listener;
        }
    }
}
