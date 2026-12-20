// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.AcceptedBy
import uk.jj.imsafe.data.ContactStatus
import uk.jj.imsafe.data.ReplyMeaning
import uk.jj.imsafe.data.Replies
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.system.Notify

/** Hears back from the phone about each part of each text. */
class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(SmsSender.EXTRA_ID) ?: return
        val attempt = intent.getIntExtra(SmsSender.EXTRA_ATTEMPT, -1)
        val outbox = ImSafeApp.graph.outbox
        val msg = outbox.get(id) ?: return
        // Ignore late reports from an earlier attempt.
        if (attempt != msg.attempts) return
        val now = System.currentTimeMillis()
        when (intent.action) {
            SmsSender.ACTION_SENT -> {
                if (resultCode == Activity.RESULT_OK) {
                    outbox.edit(id) {
                        val done = (it.partsSent + 1).coerceAtMost(it.parts)
                        val state = if (it.state == SmsState.DELIVERED) SmsState.DELIVERED
                        else if (done >= it.parts) SmsState.SENT else SmsState.SENDING
                        it.copy(partsSent = done, state = state, updatedAt = now)
                    }
                } else if (msg.state != SmsState.FAILED) {
                    SmsSender.markFailed(context, id, reason(resultCode))
                }
            }
            SmsSender.ACTION_DELIVERED -> {
                if (resultCode == Activity.RESULT_OK) {
                    outbox.edit(id) { it.copy(state = SmsState.DELIVERED, updatedAt = now) }
                }
            }
        }
    }

    private fun reason(code: Int): String = when (code) {
        SmsManager.RESULT_ERROR_NO_SERVICE -> "No signal"
        SmsManager.RESULT_ERROR_RADIO_OFF -> "Phone signal is off (flight mode?)"
        SmsManager.RESULT_ERROR_NULL_PDU -> "The phone couldn't build the text"
        SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> "Too many texts sent in a short time"
        SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED -> "That number can't receive texts"
        else -> "The network didn't accept the text"
    }
}

/** Keeps trying messages that didn't go, for up to a day. */
class SmsRetryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val now = System.currentTimeMillis()
        val outbox = ImSafeApp.graph.outbox
        SmsSender.dueForRetry(outbox.all, now).forEach { SmsSender.send(applicationContext, it.id) }
        return if (SmsSender.stillPending(outbox.all, System.currentTimeMillis())) Result.retry() else Result.success()
    }
}

/** Picks up YES / NO replies from contacts who have been invited. Every other text is ignored. */
class IncomingSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = try {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        } catch (_: Exception) {
            null
        } ?: return
        val app = ImSafeApp.instance
        val region = app.region()
        val contacts = app.graph.contacts
        parts.filterNotNull()
            .groupBy { it.displayOriginatingAddress ?: it.originatingAddress ?: "" }
            .forEach { (from, pieces) ->
                if (from.isBlank()) return@forEach
                val body = pieces.joinToString("") { it.displayMessageBody ?: it.messageBody ?: "" }
                val contact = contacts.byNumber(from, region) ?: return@forEach
                val waiting = contact.status == ContactStatus.WAITING || contact.status == ContactStatus.DECLINED
                if (!waiting) return@forEach
                val now = System.currentTimeMillis()
                when (Replies.meaning(body)) {
                    ReplyMeaning.YES -> {
                        contacts.markAccepted(contact.id, AcceptedBy.REPLY, now)
                        Notify.contactAnswered(context, contact.id, contact.firstName, true)
                    }
                    ReplyMeaning.NO -> if (contact.status == ContactStatus.WAITING) {
                        contacts.markDeclined(contact.id, now)
                        Notify.contactAnswered(context, contact.id, contact.firstName, false)
                    }
                    ReplyMeaning.OTHER -> Unit
                }
            }
    }
}
