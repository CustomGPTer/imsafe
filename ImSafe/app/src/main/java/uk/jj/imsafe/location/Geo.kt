// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.location

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object Geo {
    private const val EARTH_RADIUS_M = 6_371_000.0

    private fun rad(d: Double) = d * PI / 180.0

    /** Straight-line distance in metres. */
    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = rad(lat2 - lat1)
        val dLon = rad(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(rad(lat1)) * cos(rad(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val y = sin(rad(lon2 - lon1)) * cos(rad(lat2))
        val x = cos(rad(lat1)) * sin(rad(lat2)) - sin(rad(lat1)) * cos(rad(lat2)) * cos(rad(lon2 - lon1))
        return atan2(y, x)
    }

    /**
     * How far a point is from the straight line between start and end, in metres.
     * Before the start or past the end it's the distance to that end.
     */
    fun distanceFromPath(
        startLat: Double, startLon: Double, endLat: Double, endLon: Double, lat: Double, lon: Double,
    ): Double {
        val d13 = distance(startLat, startLon, lat, lon) / EARTH_RADIUS_M
        val total = distance(startLat, startLon, endLat, endLon)
        if (total < 1.0) return d13 * EARTH_RADIUS_M
        val t13 = bearing(startLat, startLon, lat, lon)
        val t12 = bearing(startLat, startLon, endLat, endLon)
        val cross = asin((sin(d13) * sin(t13 - t12)).coerceIn(-1.0, 1.0))
        val along = acosSafe(cos(d13) / cos(cross)) * EARTH_RADIUS_M
        val forward = cos(t13 - t12) >= 0
        return when {
            !forward -> d13 * EARTH_RADIUS_M
            along > total -> distance(endLat, endLon, lat, lon)
            else -> abs(cross) * EARTH_RADIUS_M
        }
    }

    private fun acosSafe(x: Double) = kotlin.math.acos(x.coerceIn(-1.0, 1.0))

    /**
     * Walking minutes for a straight-line distance: streets add about 30%,
     * then the chosen walking speed. Always at least 5 minutes.
     */
    fun walkingMinutes(straightMetres: Double, metresPerSecond: Double): Int {
        val seconds = straightMetres * 1.3 / metresPerSecond
        return maxOf(5, ceil(seconds / 60.0).toInt())
    }
}
