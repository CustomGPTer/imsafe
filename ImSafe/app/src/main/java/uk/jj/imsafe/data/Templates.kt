// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Everything a message template can be filled with. Any value may be missing. */
data class MessageValues(
    val name: String,
    val contactFirstName: String = "",
    val time: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMetres: Float? = null,
    val fixAgeMillis: Long? = null,
    val battery: Int? = null,
    val plate: String? = null,
    val photoWillFollow: Boolean = false,
    val link: String? = null,
    val due: Long? = null,
    val destination: String? = null,
    val reason: String? = null,
)

data class Token(val key: String, val label: String, val explanation: String)

object Templates {
    const val DEFAULT_PHOTO =
        "ImSafe: {name} sent you their location at {time}. {location} {battery} {photonote}"
    const val DEFAULT_TAXI =
        "ImSafe: {name} is getting into a taxi at {time}. {plate} {location} {battery} {photonote}"
    const val DEFAULT_PHOTO_LINK =
        "ImSafe: photo from {name}, taken at {time}: {link}"
    const val DEFAULT_INVITE =
        "Hi {contact}, {name} has added you as a safety contact in the ImSafe app. " +
            "If {name} ever needs help, you'll get a text from this number with their location, " +
            "and you may get a call. Please reply YES to accept, or NO if you'd rather not."
    const val DEFAULT_SET_OFF =
        "ImSafe: {name} is walking {dest} and should be there by {due}. If they don't check in, you'll get an alert. {location}"
    const val DEFAULT_HOME_SAFE =
        "ImSafe: {name} has arrived safely ({time})."
    const val DEFAULT_ALERT =
        "ImSafe ALERT: {name} {reason} at {time}. {location} {battery} Please ring them now. If you can't reach them and think they're in danger, call 999."
    const val DEFAULT_UPDATE =
        "ImSafe ALERT update: {name}'s latest location at {time}. {location} {battery}"
    const val DEFAULT_ALL_CLEAR =
        "ImSafe: {name} has cancelled the alert and says they're OK ({time})."
    const val DEFAULT_DURESS =
        "ImSafe HIDDEN ALERT: {name} entered their danger PIN at {time}. They may be being made to cancel. Don't ring or text them in case it gives them away. {location} If you can't reach them safely, call 999."
    const val DEFAULT_BATTERY =
        "ImSafe: {name} is on a walk (due {due}) and their battery is nearly flat. {location} If you don't hear from them, try ringing."

    /** What {reason} says for each way an alert can start. */
    fun reasonText(r: Reason): String = when (r) {
        Reason.TIME_UP -> "didn't check in after their walk"
        Reason.STOPPED -> "stopped moving and didn't answer a check"
        Reason.OFF_ROUTE -> "went off their route and didn't answer a check"
        Reason.HOLD_RELEASED -> "let go of the screen and didn't enter their PIN"
        Reason.MANUAL -> "pressed their alert button"
        Reason.PANIC -> "used their panic trigger and didn't cancel it"
        Reason.CHECK_IN -> "missed a lone-working check-in"
        Reason.FALL -> "may have had a fall and didn't answer a check"
        Reason.LOST_LOCATION -> "didn't answer a check after their phone lost its location"
    }

    const val LOCATION_FOLLOW_UP =
        "ImSafe: {name}'s location for the message sent at {time}. {location}"

    val tokens = listOf(
        Token("name", "Your name", "The name you set in Settings."),
        Token("contact", "Their name", "The contact's first name. Used in the invite."),
        Token("time", "Time", "The time it was sent, e.g. 22:41."),
        Token("location", "Location", "A map link and how accurate it is. If the phone has no fix yet it says the location will follow."),
        Token("battery", "Battery", "Your battery level, e.g. Battery 41%."),
        Token("plate", "Plate", "The number plate read in taxi mode. Left out if none was read."),
        Token("photonote", "Photo note", "Says a photo link will follow. Left out if Google Drive isn't connected."),
        Token("link", "Photo link", "The Google Drive link to the photo."),
        Token("due", "Due time", "When you should arrive, e.g. 23:15."),
        Token("dest", "Where to", "Where you're walking, e.g. to Home. Says \"home\" if no place was picked."),
        Token("reason", "Why", "Why the alert started, e.g. didn't check in after their walk."),
    )

    fun mapLink(lat: Double, lon: Double): String =
        "https://maps.google.com/?q=" + String.format(Locale.UK, "%.5f,%.5f", lat, lon)

    fun clock(time: Long): String = SimpleDateFormat("HH:mm", Locale.UK).format(Date(time))

    fun locationPhrase(v: MessageValues): String {
        val lat = v.latitude
        val lon = v.longitude
        if (lat == null || lon == null) {
            return "Location not found yet. If it's found, it will follow in another text."
        }
        val sb = StringBuilder("Location: ").append(mapLink(lat, lon))
        val details = mutableListOf<String>()
        v.accuracyMetres?.let { acc ->
            val m = acc.roundToInt().coerceAtLeast(1)
            details += if (m > 100) "rough, within about $m m" else "accurate to about $m m"
        }
        v.fixAgeMillis?.let { age ->
            val minutes = (age / 60_000L).toInt()
            if (minutes >= 2) details += "from $minutes min earlier"
        }
        if (details.isNotEmpty()) sb.append(" (").append(details.joinToString(", ")).append(")")
        sb.append('.')
        return sb.toString()
    }

    fun render(template: String, v: MessageValues): String {
        val values = mapOf(
            "name" to v.name.ifBlank { "Your contact" },
            "contact" to v.contactFirstName,
            "time" to clock(v.time),
            "location" to locationPhrase(v),
            "battery" to (v.battery?.let { "Battery $it%." } ?: ""),
            "plate" to (v.plate?.takeIf { it.isNotBlank() }?.let { "Plate: $it." } ?: ""),
            "photonote" to (if (v.photoWillFollow) "A photo link will follow." else ""),
            "link" to (v.link ?: ""),
            "due" to (v.due?.let { clock(it) } ?: ""),
            "dest" to (v.destination?.takeIf { it.isNotBlank() }?.let { "to $it" } ?: "home"),
            "reason" to (v.reason ?: "needs help"),
        )
        var out = template
        for ((k, value) in values) out = out.replace("{$k}", value)
        // Tidy up the gaps left by empty values.
        out = out.replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex(" +([.,!?])"), "$1")
            .replace(Regex("\\( *\\)"), "")
            .trim()
        return out
    }

    /** Placeholders in [template] that aren't known tokens. */
    fun unknownTokens(template: String): List<String> =
        Regex("\\{([^{}]*)\\}").findAll(template).map { it.groupValues[1] }
            .filter { key -> tokens.none { it.key == key } }
            .distinct().toList()
}
