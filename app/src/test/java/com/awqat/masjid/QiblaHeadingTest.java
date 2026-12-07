package com.awqat.masjid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.hardware.SensorManager;
import android.view.Surface;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class QiblaHeadingTest {
    @Test public void knownBearingsUseTrueNorthAtTheSelectedLocation() {
        assertEquals(199.90900275, QiblaBearing.from(33.3152, 44.3661), 0.001);
        assertEquals(243.93142295, QiblaBearing.from(24.7136, 46.6753), 0.001);
        assertEquals(118.86843705, QiblaBearing.from(51.5072, -0.1276), 0.001);
        assertEquals(58.39603058, QiblaBearing.from(40.7128, -74.0060), 0.001);
    }

    @Test public void compassArrowMatchesFourGeodesicsFromEveryHeading() {
        // Independently calculated with GeographicLib 2.1, WGS84 inverse to 21.4225, 39.8262.
        assertMatchesGeodesic("أم قصر", 222.23704239);
        assertMatchesGeodesic("مقديشو", 344.88049029);
        assertMatchesGeodesic("صنعاء", 326.12179793);
        assertMatchesGeodesic("دمشق", 164.47264742);
    }

    private static void assertMatchesGeodesic(String name, double expectedBearing) {
        CityCatalog.City city = CityCatalog.CITIES.stream().filter(place -> name.equals(place.name))
                .findFirst().orElseThrow();
        double bearing = QiblaBearing.from(city.latitude, city.longitude);
        assertEquals(name, expectedBearing, bearing, 0.001);
        for (int facing = 0; facing < 360; facing += 90) {
            double magneticHeading = Math.toRadians(facing - 5);
            float sin = (float) Math.sin(magneticHeading);
            float cos = (float) Math.cos(magneticHeading);
            float[] matrix = {cos, sin, 0, -sin, cos, 0, 0, 0, 1};
            double heading = QiblaHeading.fromMagneticMatrix(matrix, Surface.ROTATION_0, 5);
            double predicted = expectedBearing - facing;
            if (predicted >= 180) predicted -= 360;
            if (predicted < -180) predicted += 360;
            assertEquals(name + " facing " + facing, predicted, QiblaHeading.arrowAngle(bearing, heading), 0.001);
        }
    }

    @Test public void coincidentAndAntipodalCoordinatesDoNotShowAnArbitraryArrow() {
        assertTrue(Double.isNaN(QiblaBearing.from(21.4225, 39.8262)));
        assertTrue(Double.isNaN(QiblaBearing.from(-21.4225, -140.1738)));
        assertTrue(Double.isFinite(QiblaBearing.from(-21.4, -140.1738)));
        assertTrue(Double.isNaN(QiblaBearing.from(100, 0)));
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
