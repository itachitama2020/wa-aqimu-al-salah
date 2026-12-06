package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.hardware.SensorManager;
import android.view.Surface;

import org.junit.Test;

public class QiblaHeadingTest {
    @Test public void knownBearingsUseTrueNorthAtTheSelectedLocation() {
        assertEquals(199.8, QiblaBearing.from(33.3152, 44.3661), 0.1);
        assertEquals(243.8, QiblaBearing.from(24.7136, 46.6753), 0.1);
        assertEquals(119.0, QiblaBearing.from(51.5072, -0.1276), 0.1);
        assertEquals(58.5, QiblaBearing.from(40.7128, -74.0060), 0.1);
        assertTrue(Double.isNaN(QiblaBearing.from(21.4225, 39.8262)));
    }

    @Test public void displayRotationsFollowTheCurrentTopEdgeWithoutMirroring() {
        float[] north = {1, 0, 0, 0, 1, 0, 0, 0, 1};
        assertEquals(5, QiblaHeading.fromMagneticMatrix(north, Surface.ROTATION_0, 5), 0.01);
        assertEquals(95, QiblaHeading.fromMagneticMatrix(north, Surface.ROTATION_90, 5), 0.01);
        assertEquals(185, QiblaHeading.fromMagneticMatrix(north, Surface.ROTATION_180, 5), 0.01);
        assertEquals(275, QiblaHeading.fromMagneticMatrix(north, Surface.ROTATION_270, 5), 0.01);
        float[] east = {0, 1, 0, -1, 0, 0, 0, 0, 1};
        assertEquals(82, QiblaHeading.fromMagneticMatrix(east, Surface.ROTATION_0, -8), 0.01);
    }

    @Test public void faceDownAndSteeplyTiltedPhonesHaveNoLiveDirection() {
        float[] faceDown = {1, 0, 0, 0, -1, 0, 0, 0, -1};
        float[] diagonalTilt = {.75f, .25f, .612f, .25f, .75f, -.612f, -.612f, .612f, .5f};
        assertTrue(Double.isNaN(QiblaHeading.fromMagneticMatrix(faceDown, Surface.ROTATION_0, 0)));
        assertTrue(Double.isNaN(QiblaHeading.fromMagneticMatrix(diagonalTilt, Surface.ROTATION_90, 0)));
    }

    @Test public void onlyReliableQuaternionsDriveTheDialAndSmoothingCrossesNorth() {
        assertTrue(QiblaHeading.reliableVector(new float[]{0, 0, 0, 1, -1}, SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM));
        assertFalse(QiblaHeading.reliableVector(new float[]{0, 0, 0, 1, 0}, SensorManager.SENSOR_STATUS_ACCURACY_LOW));
        assertFalse(QiblaHeading.reliableVector(new float[]{0, 0, 0, 1, .4f}, SensorManager.SENSOR_STATUS_ACCURACY_HIGH));
        assertFalse(QiblaHeading.reliableVector(new float[]{0, 0, 0, Float.NaN}, SensorManager.SENSOR_STATUS_ACCURACY_HIGH));
        assertEquals(359.44, QiblaHeading.smooth(359, 1), 0.01);
    }
}
