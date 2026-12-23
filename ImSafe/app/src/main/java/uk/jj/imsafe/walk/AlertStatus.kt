// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.walk

import android.content.Context
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.Contact
import uk.jj.imsafe.data.Journey
import uk.jj.imsafe.data.OutgoingSms
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.data.reachable
import uk.jj.imsafe.sms.SmsOutlook
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.system.Need

/** What has really happened to an alert, worked out from each text and call, never assumed. */
data class AlertSummary(
    val headline: String,
    val detail: String,
    /** A few words for the notification. */
    val short: String,
    val rows: List<Row>,
) {
    data class Row(val name: String, val status: String, val good: Boolean)
}

object AlertStatus {
    private val alertKinds = setOf(SmsKind.ALERT, SmsKind.UPDATE)

    private fun OutgoingSms.arrivedOrLeft() = state == SmsState.SENT || state == SmsState.DELIVERED || everSent

    /** The alert texts for [j]'s latest alert. */
    private fun texts(j: Journey, all: List<OutgoingSms>) = all.filter {
        it.shareId == WalkEngine.shareId(j) && it.kind in alertKinds && it.createdAt >= (j.alertStartedAt ?: 0L)
    }

    /** Contacts who may have seen a text or had a call about this alert. */
    fun reached(j: Journey, all: List<OutgoingSms>): Set<String> =
        all.filter { it.shareId == WalkEngine.shareId(j) && it.kind in alertKinds }
            .filter { it.arrivedOrLeft() || it.state == SmsState.TEST || (it.state == SmsState.SENDING && it.attempts > 0) }
            .mapNotNull { it.contactId }.toSet() + j.calledContacts

    fun rowText(m: OutgoingSms, now: Long): String = when (m.state) {
        SmsState.DELIVERED -> "Delivered"
        SmsState.SENT -> "Sent"
        SmsState.SENDING, SmsState.QUEUED -> "Sending"
        SmsState.FAILED -> if (SmsSender.outlook(m, now) == SmsOutlook.RETRYING) "Not sent yet, trying again" else "Didn't send"
        SmsState.NO_PERMISSION -> "Texts not allowed"
        SmsState.TEST -> "Test - not sent"
        SmsState.CANCELLED -> "Not sent"
    }

    fun now(context: Context, j: Journey): AlertSummary = of(
        j, ImSafeApp.graph.contacts.all.reachable(), ImSafeApp.graph.outbox.all,
        smsAllowed = Need.SEND_SMS.granted(context), callsOn = ImSafeApp.graph.settings.value.callDuringAlert,
        callsAllowed = Caller.canCall(context),
    )

    fun of(
        j: Journey, contacts: List<Contact>, all: List<OutgoingSms>,
        smsAllowed: Boolean, callsOn: Boolean, callsAllowed: Boolean, now: Long = System.currentTimeMillis(),
    ): AlertSummary {
        val msgs = texts(j, all)
        val latest = msgs.groupBy { it.contactId }.mapNotNull { (_, l) -> l.maxByOrNull { it.createdAt } }
        val rows = latest.map { m -> AlertSummary.Row(m.contactName, rowText(m, now), m.state == SmsState.SENT || m.state == SmsState.DELIVERED) }
        val ids = msgs.mapNotNull { it.contactId }.toSet()
        val told = ids.count { id -> msgs.any { it.contactId == id && it.arrivedOrLeft() } }
        val total = maxOf(ids.size, contacts.size)

        if (j.alertExpiredAt != null) return AlertSummary(
            "Alert has stopped repeating",
            "Alerts stop after ${WalkEngine.ALERT_MAX_HOURS} hours. Your contacts haven't been told you're OK. If you still need help, start a new alert.",
            "Alert stopped after ${WalkEngine.ALERT_MAX_HOURS} hours", rows,
        )
        if (j.test) return AlertSummary(
            "Practice alert", "In a real alert your contacts would be texted and rung now. Nothing is really sent.", "Practice alert", rows,
        )
        val calls = when {
            !callsOn || contacts.isEmpty() -> ""
            j.calledContacts.isNotEmpty() -> " ImSafe is ringing them in turn."
            !callsAllowed -> " Calls aren't allowed, so nobody is being rung."
            j.callFailures > 0 -> " Calls couldn't be started."
            else -> ""
        }
        return when {
            contacts.isEmpty() && msgs.isEmpty() -> AlertSummary(
                "There's no one to alert", "You have no contacts who can be told. If you're in danger, call 999.", "No one to alert", rows,
            )
            msgs.isEmpty() -> AlertSummary(
                "Alerting your contacts…", "Finding your location first, so the text can say where you are. It goes within 20 seconds either way.",
                "Alerting your contacts", rows,
            )
            told > 0 && told >= total -> AlertSummary("Your contacts have been alerted", calls.trim(), "Your contacts have been alerted", rows)
            told > 0 -> AlertSummary("$told of $total contacts alerted", "The rest haven't been reached yet.$calls", "$told of $total contacts alerted", rows)
            !smsAllowed || latest.all { it.state == SmsState.NO_PERMISSION } -> AlertSummary(
                "Your contacts haven't been told", "ImSafe isn't allowed to send texts.$calls If you're in danger, call 999.", "Contacts not told: texts aren't allowed", rows,
            )
            latest.all { it.state == SmsState.FAILED } -> {
                val trying = latest.any { SmsSender.outlook(it, now) == SmsOutlook.RETRYING }
                AlertSummary(
                    "Your contacts haven't been told yet",
                    (if (trying) "The texts didn't go. ImSafe keeps trying." else "The texts didn't go.") + calls + " If you're in danger, call 999.",
                    "Texts haven't gone yet", rows,
                )
            }
            else -> AlertSummary("Alerting your contacts…", "The texts are on their way.$calls", "Alerting your contacts", rows)
        }
    }

    /**
     * What to say after an alert is cancelled. [kind] is ALL_CLEAR after the PIN. After the danger
     * PIN it's DURESS: those are the texts that really went, and the words must be the same.
     */
    fun afterCancel(told: Set<String>, shareId: String, kind: SmsKind, all: List<OutgoingSms>, now: Long = System.currentTimeMillis()): String {
        if (told.isEmpty()) return "Nobody had been told yet, so nothing more was sent."
        val msgs = all.filter { it.shareId == shareId && it.kind == kind && it.contactId in told }
        val gone = msgs.count { it.arrivedOrLeft() }
        return when {
            msgs.isNotEmpty() && msgs.all { it.state == SmsState.TEST } -> "This was a practice, so nothing was really sent."
            msgs.isNotEmpty() && gone == msgs.size -> "Your contacts have been told you're OK."
            msgs.any { it.state == SmsState.NO_PERMISSION } -> "Texts aren't allowed, so your contacts haven't been told you're OK. Let them know yourself."
            msgs.any { it.state == SmsState.FAILED } && msgs.none { SmsSender.outlook(it, now) == SmsOutlook.RETRYING } ->
                "The text to say you're OK didn't go to everyone. Let them know yourself."
            msgs.any { it.state == SmsState.FAILED } -> "The text to say you're OK hasn't gone to everyone yet. ImSafe keeps trying."
            else -> "Telling your contacts you're OK…"
        }
    }
}
