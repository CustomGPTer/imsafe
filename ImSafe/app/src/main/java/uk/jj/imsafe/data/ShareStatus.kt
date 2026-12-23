// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.data

import uk.jj.imsafe.sms.SmsOutlook
import uk.jj.imsafe.sms.SmsSender

enum class Tone { GOOD, WAITING, WARN, BAD }

/** Says what has really happened to a photo's link and location, from the upload and from each text. */
object ShareStatus {
    private fun gone(m: OutgoingSms) = m.state == SmsState.SENT || m.state == SmsState.DELIVERED

    private fun of(s: Share, kind: SmsKind, all: List<OutgoingSms>) = all.filter { it.shareId == s.id && it.kind == kind }

    /** Uploading the photo is only half of it: the link counts as sent when the texts with it have gone. */
    fun link(s: Share, all: List<OutgoingSms>, now: Long = System.currentTimeMillis()): Pair<String, Tone> = when (s.linkState) {
        LinkState.NOT_USED -> "" to Tone.WAITING
        LinkState.WAITING -> (s.linkError ?: "Waiting to upload") to Tone.WAITING
        LinkState.UPLOADING -> "Uploading…" to Tone.WAITING
        LinkState.NEEDS_SIGN_IN -> "Sign in to Google again" to Tone.BAD
        LinkState.FAILED -> (s.linkError ?: "Couldn't upload") to Tone.BAD
        LinkState.CANCELLED -> (s.linkError ?: "Stopped") to Tone.WARN
        LinkState.TEST -> "Practice, not uploaded" to Tone.WARN
        LinkState.SENT -> {
            val round = s.linkRequestedAt ?: s.createdAt
            val msgs = of(s, SmsKind.PHOTO_LINK, all).filter { it.createdAt >= round && it.state != SmsState.CANCELLED }
            val n = msgs.count { gone(it) }
            when {
                msgs.isEmpty() -> "Uploaded, but no one to send it to" to Tone.WARN
                n == msgs.size -> "Link sent" to Tone.GOOD
                msgs.any { it.state == SmsState.NO_PERMISSION } -> "Uploaded. Texts aren't allowed" to Tone.BAD
                msgs.any { SmsSender.outlook(it, now) == SmsOutlook.RETRYING } ->
                    (if (n > 0) "Link sent to $n of ${msgs.size}, still trying" else "Uploaded, sending the link…") to Tone.WAITING
                else -> (if (n > 0) "Link sent to $n of ${msgs.size}" else "Uploaded, but the link text didn't go") to Tone.WARN
            }
        }
    }

    /** True only when texts with coordinates in them have gone to everyone who got the message. */
    fun locationReached(s: Share, all: List<OutgoingSms>): Boolean {
        val kind = if (s.kind == ShareKind.TAXI) SmsKind.TAXI else SmsKind.PHOTO
        val msgs = if (s.locationInText) of(s, kind, all) else of(s, SmsKind.LOCATION_FOLLOW_UP, all)
        return msgs.isNotEmpty() && msgs.all { gone(it) }
    }

    /** How old the position was when the message was sent, once that's worth mentioning. */
    fun oldMinutes(s: Share): Int? = s.fixTime?.let { ((s.createdAt - it) / 60_000L).toInt() }?.takeIf { it >= 2 }
}
