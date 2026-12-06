package com.awqat.masjid;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

final class MoonEngine {
    private static final double MOON_RADIUS_EARTH_RADII = 0.27251;
    private static final double MOONSET_ALTITUDE = -0.83;
    private static final int SIX_HOURS = 21_600;

    enum Visibility {
        NAKED_EYE, OPTICS_OR_EYE, OPTICS, UNLIKELY, BEFORE_CONJUNCTION, BELOW_HORIZON, UNAVAILABLE, OLD_MOON
    }

    static final class Phase {
        final double angle;
        final double light;

        Phase(double angle, double light) {
            this.angle = angle;
            this.light = light;
        }
    }

    static final class Observation {
        final ZonedDateTime sunset;
        final ZonedDateTime moonset;
        final ZonedDateTime best;
        final double altitude;
        final double elongation;
        final double score;
        final Visibility visibility;

        Observation(ZonedDateTime sunset, ZonedDateTime moonset, ZonedDateTime best,
                    double altitude, double elongation, double score, Visibility visibility) {
            this.sunset = sunset;
            this.moonset = moonset;
            this.best = best;
            this.altitude = altitude;
            this.elongation = elongation;
            this.score = score;
            this.visibility = visibility;
        }
    }

    private MoonEngine() {}

    static Phase phase(Instant instant) {
        Sky sky = new Sky(instant.getEpochSecond());
        double angle = normalize(sky.moonLongitude - sky.sunLongitude);
        return new Phase(angle, (1 - cos(sky.moonLatitude) * cos(angle)) / 2);
    }

    static Instant conjunction(Instant instant, boolean next) {
        long from = instant.getEpochSecond();
        double atFrom = signedPhases(from);
        for (int i = 0; i < 132; i++) {
            long toward = from + (next ? SIX_HOURS : -SIX_HOURS);
            double atToward = signedPhases(toward);
            if (Math.abs(atFrom) < 10 && Math.abs(atToward) < 10
                    && (next ? atFrom <= 0 && atToward > 0 : atFrom >= 0 && atToward < 0)) {
                long start = Math.min(from, toward);
                long end = Math.max(from, toward);
                while (end - start > 1) {
                    long middle = start + (end - start) / 2;
                    if (signedPhases(middle) < 0) start = middle;
                    else end = middle;
                }
                return Instant.ofEpochSecond(end);
            }
            from = toward;
            atFrom = atToward;
        }
        return null;
    }

    static Observation observe(LocalDate date, double latitude, double longitude, ZoneId zone) {
        ZonedDateTime sunset = PrayerEngine.solarCrossing(date, latitude, longitude, zone, -0.833, true);
        if (sunset == null) return unavailable(null, null, Visibility.UNAVAILABLE);
        long at = sunset.toEpochSecond();
        Sky sky = new Sky(at);
        Topocentric sunsetSky = new Topocentric(sky, latitude, longitude);
        double angle = normalize(sky.moonLongitude - sky.sunLongitude);
        boolean above = sunsetSky.moonAltitude > MOONSET_ALTITUDE;
        long set = above ? moonset(at, latitude, longitude) : 0;
        ZonedDateTime moonset = set == 0 ? null : Instant.ofEpochSecond(set).atZone(zone);
        if (angle > 300) return unavailable(sunset, moonset, Visibility.BEFORE_CONJUNCTION);
        if (angle > 90) return unavailable(sunset, moonset, Visibility.OLD_MOON);
        if (!above) return unavailable(sunset, null, Visibility.BELOW_HORIZON);
        if (set == 0) return unavailable(sunset, null, Visibility.UNAVAILABLE);
        long best = at + (set - at) * 4 / 9;
        Topocentric bestSky = new Topocentric(new Sky(best), latitude, longitude);
        double elongation = Math.toDegrees(Math.acos(bound(bestSky.moon.dot(bestSky.sun))));
        double width = Math.toDegrees(Math.asin(MOON_RADIUS_EARTH_RADII / bestSky.moonDistance))
                * 60 * (1 - cos(elongation));
        double arc = bestSky.moonAltitude - bestSky.sunAltitude;
        double score = arc - (7.1651 + width * (-6.3226 + width * (0.7319 - 0.1018 * width)));
        Visibility visibility = score >= 5.65 ? Visibility.NAKED_EYE
            : score >= 2 ? Visibility.OPTICS_OR_EYE : score >= -0.96 ? Visibility.OPTICS : Visibility.UNLIKELY;
        return new Observation(sunset, moonset, Instant.ofEpochSecond(best).atZone(zone),
                bestSky.moonAltitude, elongation, score, visibility);
    }

    private static Observation unavailable(ZonedDateTime sunset, ZonedDateTime moonset, Visibility visibility) {
        return new Observation(sunset, moonset, null, Double.NaN, Double.NaN, Double.NaN, visibility);
    }

    private static long moonset(long sunset, double latitude, double longitude) {
        long previous = sunset;
        for (int i = 1; i <= 72; i++) {
            long at = sunset + i * 900L;
            if (aboveHorizon(at, latitude, longitude)) {
                previous = at;
                continue;
            }
            while (at - previous > 1) {
                long middle = previous + (at - previous) / 2;
                if (aboveHorizon(middle, latitude, longitude)) previous = middle;
                else at = middle;
            }
            return at;
        }
        return 0;
    }

    private static boolean aboveHorizon(long epochSecond, double latitude, double longitude) {
        return new Topocentric(new Sky(epochSecond), latitude, longitude).moonAltitude > MOONSET_ALTITUDE;
    }

    private static double signedPhases(long time) {
        Sky sky = new Sky(time);
        return normalize(sky.moonLongitude - sky.sunLongitude + 180) - 180;
    }

    // Low-precision Astronomical Almanac lunar equations reproduced in NASA/S-672, Simpson.
    // Solar approximation: https://aa.usno.navy.mil/faq/sun_approx
    static final class Sky {
        final double moonLongitude;
        final double moonLatitude;
        final double sunLongitude;
        final double parallax;
        final double tilt;
        final double sidereal;

        Sky(long second) {
            double days = second / 86400.0 - 10957.5;
            double t = days / 36525;
            moonLongitude = 218.32 + 481267.883 * t + 6.29 * sin(477198.85 * t + 134.9)
                - 1.27 * sin(-413335.38 * t + 259.2) + 0.66 * sin(890534.23 * t + 235.7)
                + 0.21 * sin(954397.70 * t + 269.9) - 0.19 * sin(35999.05 * t + 357.5)
                - 0.11 * sin(966404.05 * t + 186.6);
            moonLatitude = 5.13 * sin(483202.03 * t + 93.3)
                + 0.28 * sin(960400.87 * t + 228.2) - 0.28 * sin(6003.18 * t + 318.3)
                - 0.17 * sin(-407332.20 * t + 217.6);
            parallax = 0.9508 + 0.0518 * cos(477198.85 * t + 134.9) + 0.0095 * cos(-413335.38 * t + 259.2)
                + 0.0078 * cos(890534.23 * t + 235.7) + 0.0028 * cos(954397.70 * t + 269.9);
            double anomaly = 357.529 + 0.98560028 * days;
            sunLongitude = 280.459 + 0.98564736 * days + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly);
            tilt = 23.439 - 0.00000036 * days;
            sidereal = 280.46061837 + 360.98564736629 * days + 0.000387933 * t * t;
        }
    }

    private static final class Topocentric {
        final Vector moon;
        final Vector sun;
        final double moonDistance;
        final double moonAltitude;
        final double sunAltitude;

        Topocentric(Sky sky, double latitude, double longitude) {
            double meridian = sky.sidereal + longitude;
            Vector zenith = new Vector(cos(latitude) * cos(meridian), cos(latitude) * sin(meridian), sin(latitude));
            double reducedLatitude = Math.atan2(0.99664719 * sin(latitude), cos(latitude));
            Vector observer = new Vector(Math.cos(reducedLatitude) * cos(meridian),
                Math.cos(reducedLatitude) * sin(meridian), 0.99664719 * Math.sin(reducedLatitude));
            Vector moonGeocentric = equatorial(sky.moonLongitude, sky.moonLatitude, sky.tilt);
            Vector displaced = moonGeocentric.scale(1 / sin(sky.parallax)).minus(observer);
            moonDistance = Math.sqrt(displaced.dot(displaced));
            moon = displaced.scale(1 / moonDistance);
            sun = equatorial(sky.sunLongitude, 0, sky.tilt);
            moonAltitude = Math.toDegrees(Math.asin(bound(moon.dot(zenith))));
            sunAltitude = Math.toDegrees(Math.asin(bound(sun.dot(zenith))));
        }
    }

    private static Vector equatorial(double longitude, double latitude, double tilt) {
        double x = cos(latitude) * cos(longitude);
        double y = cos(latitude) * sin(longitude);
        double z = sin(latitude);
        return new Vector(x, cos(tilt) * y - sin(tilt) * z, sin(tilt) * y + cos(tilt) * z);
    }

    private static final class Vector {
        final double x;
        final double y;
        final double z;

        Vector(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
        Vector minus(Vector other) { return new Vector(x - other.x, y - other.y, z - other.z); }
        Vector scale(double amount) { return new Vector(x * amount, y * amount, z * amount); }
        double dot(Vector other) { return x * other.x + y * other.y + z * other.z; }
    }

    private static double bound(double number) {
        return Math.max(-1, Math.min(1, number));
    }

    private static double normalize(double angle) {
        return (angle % 360 + 360) % 360;
    }

    private static double sin(double angle) {
        return Math.sin(Math.toRadians(angle % 360));
    }

    private static double cos(double angle) {
        return Math.cos(Math.toRadians(angle % 360));
    }
}
