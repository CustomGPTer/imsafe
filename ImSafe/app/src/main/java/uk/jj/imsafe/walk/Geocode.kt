// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.walk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import uk.jj.imsafe.BuildConfig
import java.util.concurrent.TimeUnit

data class FoundPlace(val title: String, val detail: String, val latitude: Double, val longitude: Double)

/**
 * Finding places by postcode or address. UK postcodes use postcodes.io (free, open data);
 * everything else uses OpenStreetMap's Nominatim, at no more than one request a second as its rules ask.
 */
object Geocode {
    private val json = Json { ignoreUnknownKeys = true }
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }
    private val agent = "ImSafe/${BuildConfig.VERSION_NAME} (Android; +https://torusapps.com/imsafe/)"
    private val gate = Mutex()
    private var lastNominatim = 0L

    private val postcode = Regex("^\\s*([A-Za-z]{1,2}\\d[A-Za-z\\d]?)\\s*(\\d[A-Za-z]{2})\\s*$")

    fun isPostcode(q: String) = postcode.matches(q)

    private fun get(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", agent).header("Accept-Language", "en-GB").build()
        http.newCall(req).execute().use { r -> return if (r.isSuccessful) r.body?.string() else null }
    }

    private suspend fun politely(block: () -> String?): String? = gate.withLock {
        val wait = 1_100 - (System.currentTimeMillis() - lastNominatim)
        if (wait > 0) kotlinx.coroutines.delay(wait)
        try {
            block()
        } finally {
            lastNominatim = System.currentTimeMillis()
        }
    }

    /** Up to five matches. Throws on no connection so the screen can say so. */
    suspend fun search(query: String, nearLat: Double?, nearLon: Double?): List<FoundPlace> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val m = postcode.matchEntire(q)
        if (m != null) {
            val pc = (m.groupValues[1] + m.groupValues[2]).uppercase()
            val body = get("https://api.postcodes.io/postcodes/$pc") ?: return@withContext emptyList()
            val r = json.parseToJsonElement(body).jsonObject["result"]?.jsonObject ?: return@withContext emptyList()
            val lat = r["latitude"]?.jsonPrimitive?.doubleOrNull ?: return@withContext emptyList()
            val lon = r["longitude"]?.jsonPrimitive?.doubleOrNull ?: return@withContext emptyList()
            val pretty = r["postcode"]?.jsonPrimitive?.content ?: q.uppercase()
            val area = listOfNotNull(
                r["admin_ward"]?.jsonPrimitive?.content, r["admin_district"]?.jsonPrimitive?.content,
            ).joinToString(", ")
            return@withContext listOf(FoundPlace(pretty, area, lat, lon))
        }
        val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("limit", "5")
            .addQueryParameter("addressdetails", "0")
            .apply {
                if (nearLat != null && nearLon != null) {
                    addQueryParameter("viewbox", "${nearLon - 0.5},${nearLat + 0.5},${nearLon + 0.5},${nearLat - 0.5}")
                }
            }
            .build().toString()
        val body = politely { get(url) } ?: return@withContext emptyList()
        (json.parseToJsonElement(body) as? JsonArray ?: return@withContext emptyList()).mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val lat = o["lat"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: return@mapNotNull null
            val lon = o["lon"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: return@mapNotNull null
            val full = o["display_name"]?.jsonPrimitive?.content.orEmpty()
            val parts = full.split(", ")
            FoundPlace(parts.firstOrNull().orEmpty().ifBlank { q }, parts.drop(1).take(3).joinToString(", "), lat, lon)
        }
    }

    /** A short name for a spot on the map, e.g. "12 High Street" or "Piccadilly Gardens". */
    suspend fun nameFor(lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        try {
            val url = "https://nominatim.openstreetmap.org/reverse".toHttpUrl().newBuilder()
                .addQueryParameter("lat", lat.toString())
                .addQueryParameter("lon", lon.toString())
                .addQueryParameter("format", "jsonv2")
                .addQueryParameter("zoom", "18")
                .build().toString()
            val body = politely { get(url) } ?: return@withContext null
            val o = json.parseToJsonElement(body).jsonObject
            val name = o["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            val addr = o["address"]?.jsonObject
            val road = addr?.get("road")?.jsonPrimitive?.content
            val number = addr?.get("house_number")?.jsonPrimitive?.content
            name ?: listOfNotNull(number, road).joinToString(" ").ifBlank { null }
                ?: o["display_name"]?.jsonPrimitive?.content?.split(", ")?.firstOrNull()
        } catch (_: Exception) {
            null
        }
    }
}
