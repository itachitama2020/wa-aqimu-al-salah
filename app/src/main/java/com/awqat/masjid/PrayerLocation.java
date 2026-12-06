package com.awqat.masjid;

import android.annotation.SuppressLint;
import android.content.Context;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;

final class PrayerLocation {
    private static final long FIX_AGE_NANOS = TimeUnit.MINUTES.toNanos(1);
    private static final long GPS_WAIT_MS = 6_000;
    private static final long FIX_TIMEOUT_MS = 18_000;
    private static final long NAME_TIMEOUT_MS = 8_000;
    private static final int AREA_ACCURACY_METERS = 1_000;
    private static final int MAX_ADDRESSES = 3;
    private static final Pattern AREA_NAME = Pattern.compile("\\p{L}[\\p{L}\\p{M}\\p{Nd}\\p{Zs}'’().\\p{Pd}]{0,79}");
    private static final Pattern CONTACT_OR_STREET = Pattern.compile(
            "(?:^|[^\\p{L}\\p{M}])(?:street|avenue|boulevard|phone|شارع|زقاق|عمارة|هاتف)(?:$|[^\\p{L}\\p{M}])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final int MAX_AREA_DIGITS = 4;
    private static final ThreadPoolExecutor LEGACY_GEOCODER = new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.DiscardOldestPolicy());

    static final class Result {
        final double latitude;
        final double longitude;
        final ZoneId zone;
        final String area;

        Result(Location fix, ZoneId zone, String area) {
            latitude = fix.getLatitude();
            longitude = fix.getLongitude();
            this.zone = zone;
            this.area = area;
        }
    }

    private final Context context;
    private final LocationManager manager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Request active;

    PrayerLocation(Context context) {
        this.context = context.getApplicationContext();
        manager = this.context.getSystemService(LocationManager.class);
    }

    boolean start(boolean precise, Locale locale, Consumer<Result> callback) {
        cancel();
        if (manager == null) return false;
        active = new Request(precise, locale, callback);
        return active.start();
    }

    void cancel() {
        if (active == null) return;
        Request previous = active;
        active = null;
        previous.stopFixUpdates();
        handler.removeCallbacks(previous.nameDeadline);
    }

    private final class Request implements LocationListener {
        private final boolean precise;
        private final Locale locale;
        private final Consumer<Result> callback;
        private boolean listening;
        private boolean waitingForGps;
        private Location fallback;
        private Location fix;
        private ZoneId zone;
        private final Runnable fixDeadline = () -> {
            if (fallback == null) complete(null);
            else acceptFix(fallback);
        };
        private final Runnable gpsDeadline = () -> {
            waitingForGps = false;
            if (fallback != null) acceptFix(fallback);
        };
        private final Runnable nameDeadline = () -> complete(null);

        Request(boolean precise, Locale locale, Consumer<Result> callback) {
            this.precise = precise;
            this.locale = locale;
            this.callback = callback;
        }

        boolean start() {
            boolean gps = precise && enabled(LocationManager.GPS_PROVIDER);
            boolean network = enabled(LocationManager.NETWORK_PROVIDER);
            Location cachedGps = gps ? recent(LocationManager.GPS_PROVIDER) : null;
            if (canNameNeighborhood(cachedGps)) {
                acceptFix(cachedGps);
                return true;
            }
            fallback = cachedGps;
            if (network) keepFallback(recent(LocationManager.NETWORK_PROVIDER));
            waitingForGps = gps && listen(LocationManager.GPS_PROVIDER);
            if (!waitingForGps && fallback != null) {
                acceptFix(fallback);
                return true;
            }
            if (network) listen(LocationManager.NETWORK_PROVIDER);
            if (!listening) {
                cancel();
                return false;
            }
            if (waitingForGps) handler.postDelayed(gpsDeadline, GPS_WAIT_MS);
            handler.postDelayed(fixDeadline, FIX_TIMEOUT_MS);
            return true;
        }

        @Override public void onLocationChanged(Location location) {
            if (active != this || fix != null || !isRecent(location)) return;
            if (LocationManager.GPS_PROVIDER.equals(location.getProvider()) && canNameNeighborhood(location)) {
                acceptFix(location);
                return;
            }
            keepFallback(location);
            if (!waitingForGps) acceptFix(fallback);
        }

        @Override public void onProviderDisabled(String provider) {
            if (LocationManager.GPS_PROVIDER.equals(provider) && active == this && fix == null) gpsDeadline.run();
        }

        @Override public void onProviderEnabled(String provider) {}

        @Override public void onStatusChanged(String provider, int status, Bundle extras) {}

        private void keepFallback(Location location) {
            if (location == null) return;
            if (fallback == null || accuracy(location) < accuracy(fallback)) fallback = new Location(location);
        }

        @SuppressLint("MissingPermission")
        private boolean listen(String provider) {
            try {
                manager.requestLocationUpdates(provider, 1_000, 0, this, handler.getLooper());
                listening = true;
                return true;
            } catch (SecurityException | IllegalArgumentException unavailable) {
                return false;
            }
        }

        private void stopFixUpdates() {
            handler.removeCallbacks(gpsDeadline);
            handler.removeCallbacks(fixDeadline);
            if (!listening) return;
            listening = false;
            try {
                manager.removeUpdates(this);
            } catch (SecurityException revoked) {
                // The permission can be revoked while a fix is in progress.
            }
        }

        private boolean canNameNeighborhood(Location location) {
            return precise && location != null && accuracy(location) <= AREA_ACCURACY_METERS;
        }

        private void acceptFix(Location location) {
            stopFixUpdates();
            fix = new Location(location);
            zone = ZoneId.systemDefault();
            handler.postDelayed(nameDeadline, NAME_TIMEOUT_MS);
            WeakReference<Request> owner = new WeakReference<>(this);
            Handler delivery = handler;
            boolean allowNeighborhood = canNameNeighborhood(fix);
            lookup(fix, locale, addresses -> {
                String name = areaName(addresses, allowNeighborhood);
                delivery.post(() -> {
                    Request request = owner.get();
                    if (request != null) request.complete(name);
                });
            });
        }

        private void complete(String name) {
            if (active != this) return;
            cancel();
            callback.accept(fix == null ? null : new Result(fix, zone, name));
        }
    }

    private boolean enabled(String provider) {
        try {
            return manager.isProviderEnabled(provider);
        } catch (SecurityException | IllegalArgumentException unavailable) {
            return false;
        }
    }

    @SuppressLint("MissingPermission")
    private Location recent(String provider) {
        try {
            Location cached = manager.getLastKnownLocation(provider);
            return isRecent(cached) ? cached : null;
        } catch (SecurityException | IllegalArgumentException unavailable) {
            return null;
        }
    }

    private static boolean isRecent(Location location) {
        if (location == null) return false;
        long age = SystemClock.elapsedRealtimeNanos() - location.getElapsedRealtimeNanos();
        return age >= 0 && age <= FIX_AGE_NANOS && Double.isFinite(location.getLatitude())
                && Double.isFinite(location.getLongitude()) && Math.abs(location.getLatitude()) <= 90
                && Math.abs(location.getLongitude()) <= 180;
    }

    private static float accuracy(Location location) {
        return location.hasAccuracy() && location.getAccuracy() > 0 ? location.getAccuracy() : Float.POSITIVE_INFINITY;
    }

    private void lookup(Location location, Locale locale, Consumer<List<Address>> callback) {
        try {
            if (Geocoder.isPresent()) {
                Geocoder geocoder = new Geocoder(context, locale);
                double latitude = location.getLatitude();
                double longitude = location.getLongitude();
                if (Build.VERSION.SDK_INT >= 33) {
                    geocoder.getFromLocation(latitude, longitude, MAX_ADDRESSES, new Geocoder.GeocodeListener() {
                        @Override public void onGeocode(List<Address> addresses) { callback.accept(addresses); }
                        @Override public void onError(String errorMessage) { callback.accept(Collections.emptyList()); }
                    });
                } else {
                    LEGACY_GEOCODER.execute(() -> lookupLegacy(geocoder, latitude, longitude, callback));
                }
                return;
            }
        } catch (RuntimeException unavailable) {
            // The system provider is optional and may stop responding.
        }
        callback.accept(Collections.emptyList());
    }

    @SuppressWarnings("deprecation")
    private static void lookupLegacy(Geocoder geocoder, double latitude, double longitude,
                                     Consumer<List<Address>> callback) {
        List<Address> addresses;
        try {
            addresses = geocoder.getFromLocation(latitude, longitude, MAX_ADDRESSES);
        } catch (IOException | RuntimeException unavailable) {
            addresses = Collections.emptyList();
        }
        callback.accept(addresses);
    }

    static String areaName(List<Address> addresses, boolean allowNeighborhood) {
        if (addresses == null) return null;
        String neighborhood = allowNeighborhood ? label(addresses, Address::getSubLocality) : null;
        if (neighborhood != null) return neighborhood;
        String city = label(addresses, Address::getLocality);
        if (city != null) return city;
        String district = label(addresses, Address::getSubAdminArea);
        return district != null ? district : label(addresses, Address::getAdminArea);
    }

    private static String label(List<Address> addresses, Function<Address, String> field) {
        for (Address address : addresses) {
            if (address == null) continue;
            String candidate = field.apply(address);
            if (candidate == null) continue;
            candidate = candidate.trim();
            if (AREA_NAME.matcher(candidate).matches() && !CONTACT_OR_STREET.matcher(candidate).find()
                    && candidate.codePoints().filter(Character::isDigit).count() <= MAX_AREA_DIGITS
                    && !candidate.equalsIgnoreCase(address.getThoroughfare())
                    && !candidate.equalsIgnoreCase(address.getSubThoroughfare())) return candidate;
        }
        return null;
    }
}
