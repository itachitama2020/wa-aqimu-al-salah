package com.awqat.masjid;

import android.location.Location;

final class QiblaBearing {
    private static final double KAABA_LATITUDE = 21.4225;
    private static final double KAABA_LONGITUDE = 39.8262;

    private QiblaBearing() {}

    static double from(double latitude, double longitude) {
        if (!Double.isFinite(latitude) || latitude < -90 || latitude > 90
                || !Double.isFinite(longitude) || longitude < -180 || longitude > 180) {
            return Double.NaN;
        }

        double origin = Math.toRadians(latitude);
        double destination = Math.toRadians(KAABA_LATITUDE);
        double longitudeDelta = Math.toRadians(KAABA_LONGITUDE - longitude);
        double east = Math.sin(longitudeDelta) * Math.cos(destination);
        double north = Math.cos(origin) * Math.sin(destination)
                - Math.sin(origin) * Math.cos(destination) * Math.cos(longitudeDelta);
        double orientation = Math.hypot(east, north);
        if (orientation < 1e-10) return Double.NaN;

        double cosineOfArc = Math.sin(origin) * Math.sin(destination)
                + Math.cos(origin) * Math.cos(destination) * Math.cos(longitudeDelta);
        // The iterative ellipsoidal inverse can fail to converge very close to the antipode.
        // Preserve the spherical reference there rather than using an unconverged bearing.
        if (cosineOfArc < 0 && orientation < Math.sin(Math.toRadians(0.75))) {
            return normalize(Math.toDegrees(Math.atan2(east, north)));
        }
        float[] distanceAndBearing = new float[2];
        Location.distanceBetween(latitude, longitude, KAABA_LATITUDE, KAABA_LONGITUDE, distanceAndBearing);
        return normalize(distanceAndBearing[1]);
    }

    static double normalize(double degrees) {
        return (degrees % 360 + 360) % 360;
    }

    static double difference(double to, double from) {
        return normalize(to - from + 180) - 180;
    }
}
