package com.awqat.masjid;

import android.hardware.SensorManager;
import android.view.Surface;

final class QiblaHeading {
    private static final double MIN_UP_COMPONENT = Math.cos(Math.toRadians(45));
    private static final double MAX_HEADING_ERROR = Math.toRadians(15);
    private static final double SMOOTHING = 0.22;

    private QiblaHeading() {}

    static boolean validSample(float[] values) {
        return values.length >= 3 && Float.isFinite(values[0]) && Float.isFinite(values[1])
                && Float.isFinite(values[2]);
    }

    static boolean reliableVector(float[] values, int accuracy) {
        if (accuracy < SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM || !validSample(values)) return false;
        double lengthSquared = values[0] * (double) values[0] + values[1] * (double) values[1]
                + values[2] * (double) values[2];
        if (values.length >= 4) lengthSquared += values[3] * (double) values[3];
        if (!Double.isFinite(lengthSquared) || lengthSquared > 1.05 || (values.length >= 4 && lengthSquared < 0.95)) {
            return false;
        }
        return values.length < 5 || values[4] == -1 || (values[4] >= 0 && values[4] <= MAX_HEADING_ERROR);
    }

    static boolean faceUp(float[] rotation) {
        return rotation.length == 9 && rotation[8] >= MIN_UP_COMPONENT;
    }

    static double fromMagneticMatrix(float[] rotation, int displayRotation, double declination) {
        if (!faceUp(rotation) || !Double.isFinite(declination)) return Double.NaN;
        // A row-major device-to-world matrix projects each device axis east, north and up.
        // The physical edge at the top of the display changes when Android rotates its graphics.
        int column = displayRotation == Surface.ROTATION_90 || displayRotation == Surface.ROTATION_270 ? 0 : 1;
        int sign = displayRotation == Surface.ROTATION_180 || displayRotation == Surface.ROTATION_270 ? -1 : 1;
        double east = sign * rotation[column];
        double north = sign * rotation[3 + column];
        if (!Double.isFinite(east) || !Double.isFinite(north) || Math.hypot(east, north) < MIN_UP_COMPONENT) {
            return Double.NaN;
        }
        return QiblaBearing.normalize(Math.toDegrees(Math.atan2(east, north)) + declination);
    }

    static double smooth(double oldHeading, double newHeading) {
        if (!Double.isFinite(oldHeading)) return newHeading;
        return QiblaBearing.normalize(oldHeading + SMOOTHING * QiblaBearing.difference(newHeading, oldHeading));
    }

    static double arrowAngle(double bearing, double heading) {
        return QiblaBearing.difference(bearing, Double.isFinite(heading) ? heading : 0);
    }
}
