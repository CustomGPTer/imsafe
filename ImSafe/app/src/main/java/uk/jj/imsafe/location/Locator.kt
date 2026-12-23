// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import uk.jj.imsafe.system.Need

data class Fix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMetres: Float?,
    /** Wall-clock time the fix was taken. */
    val time: Long,
) {
    fun ageMillis(now: Long = System.currentTimeMillis()) = (now - time).coerceAtLeast(0)
}

/** How much of the phone's location ImSafe is allowed to use. The same answer everywhere in the app. */
enum class LocationAccess { PRECISE, APPROXIMATE, DENIED }

object Locator {
    fun access(context: Context): LocationAccess = when {
        Need.LOCATION.granted(context) -> LocationAccess.PRECISE
        androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED -> LocationAccess.APPROXIMATE
        else -> LocationAccess.DENIED
    }

    fun hasPermission(context: Context) = access(context) != LocationAccess.DENIED

    fun locationSwitchedOn(context: Context): Boolean {
        val lm = context.getSystemService(LocationManager::class.java) ?: return false
        return lm.isLocationEnabled
    }

    /** A fresh, accurate fix; null if none could be found within [timeoutMs]. */
    @SuppressLint("MissingPermission")
    suspend fun current(context: Context, timeoutMs: Long): Fix? {
        if (!hasPermission(context)) return null
        val client = LocationServices.getFusedLocationProviderClient(context)
        val cts = CancellationTokenSource()
        val request = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setMaxUpdateAgeMillis(20_000)
            .setDurationMillis(timeoutMs)
            .build()
        val loc = try {
            withTimeoutOrNull(timeoutMs + 1_000) { client.getCurrentLocation(request, cts.token).await() }
        } catch (_: Exception) {
            null
        } finally {
            cts.cancel()
        }
        return loc?.toFix()
    }

    /** The last place the phone knew about, however old. */
    @SuppressLint("MissingPermission")
    suspend fun lastKnown(context: Context): Fix? {
        if (!hasPermission(context)) return null
        return try {
            LocationServices.getFusedLocationProviderClient(context).lastLocation.await()?.toFix()
        } catch (_: Exception) {
            null
        }
    }

    private fun Location.toFix(): Fix {
        // Work out the real time of the fix from the phone's clock that doesn't jump.
        val ageMs = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000L
        val wall = System.currentTimeMillis() - ageMs.coerceAtLeast(0)
        return Fix(latitude, longitude, if (hasAccuracy()) accuracy else null, wall)
    }
}
