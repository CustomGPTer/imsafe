// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.sms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.OutgoingSms
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.system.Need
import uk.jj.imsafe.system.Notify
import java.util.UUID
import java.util.concurrent.TimeUnit

object SmsSender {
    const val ACTION_SENT = "uk.jj.imsafe.action.SMS_SENT"
    const val ACTION_DELIVERED = "uk.jj.imsafe.action.SMS_DELIVERED"
    const val EXTRA_ID = "id"
    const val EXTRA_ATTEMPT = "attempt"
    const val MAX_ATTEMPTS = 10
    /** Messages older than this are not retried any more; they stay in history as failed. */
    const val GIVE_UP_AFTER_MS = 24L * 60 * 60 * 1000
    private const val RETRY_WORK = "sms-retry"

    fun newMessage(
        number: String,
        contactName: String,
        contactId: String?,
        body: String,
        kind: SmsKind,
        shareId: String? = null,
        now: Long = System.currentTimeMillis(),
    ) = OutgoingSms(
        id = UUID.randomUUID().toString(),
        shareId = shareId,
        contactId = contactId,
        contactName = contactName,
        number = number,
        body = body,
        kind = kind,
        createdAt = now,
        updatedAt = now,
    )

    /** Saves the message first, so nothing is lost if the phone dies, then tries to send it. */
    fun queue(context: Context, msg: OutgoingSms) {
        // Test mode: everything is shown as it would be, but only invites really go.
        if (msg.kind != SmsKind.INVITE && ImSafeApp.graph.settings.value.testMode()) {
            ImSafeApp.graph.outbox.put(msg.copy(state = SmsState.TEST))
            return
        }
        ImSafeApp.graph.outbox.put(msg)
        send(context, msg.id)
    }

    fun send(context: Context, id: String) {
        val app = context.applicationContext
        val outbox = ImSafeApp.graph.outbox
        val msg = outbox.get(id) ?: return
        if (msg.state == SmsState.SENT || msg.state == SmsState.DELIVERED || msg.state == SmsState.TEST) return
        if (!Need.SEND_SMS.granted(app)) {
            outbox.edit(id) { it.copy(state = SmsState.NO_PERMISSION, updatedAt = System.currentTimeMillis()) }
            Notify.smsNeedsPermission(app)
            return
        }
        val manager = smsManager(app)
        if (manager == null) {
            markFailed(app, id, "This phone can't send texts right now")
            return
        }
        val parts = try {
            manager.divideMessage(msg.body)
        } catch (e: Exception) {
            arrayListOf(msg.body)
        }
        val attempt = msg.attempts + 1
        outbox.edit(id) {
            it.copy(
                state = SmsState.SENDING, parts = parts.size, partsSent = 0, attempts = attempt,
                updatedAt = System.currentTimeMillis(), lastError = null,
            )
        }
        val sent = ArrayList<PendingIntent>(parts.size)
        val delivered = ArrayList<PendingIntent>(parts.size)
        for (i in parts.indices) {
            sent += statusIntent(app, ACTION_SENT, id, i, attempt)
            delivered += statusIntent(app, ACTION_DELIVERED, id, i, attempt)
        }
        try {
            if (parts.size == 1) manager.sendTextMessage(msg.number, null, parts[0], sent[0], delivered[0])
            else manager.sendMultipartTextMessage(msg.number, null, parts, sent, delivered)
        } catch (e: SecurityException) {
            outbox.edit(id) { it.copy(state = SmsState.NO_PERMISSION, updatedAt = System.currentTimeMillis()) }
            Notify.smsNeedsPermission(app)
        } catch (e: Exception) {
            markFailed(app, id, e.message ?: "Couldn't hand the text to the phone")
        }
        scheduleRetry(app, 45, TimeUnit.SECONDS)
    }

    fun markFailed(context: Context, id: String, reason: String) {
        ImSafeApp.graph.outbox.edit(id) {
            it.copy(state = SmsState.FAILED, lastError = reason, updatedAt = System.currentTimeMillis())
        }
        scheduleRetry(context, 30, TimeUnit.SECONDS)
    }

    /** Messages that should be (re)sent now. */
    fun dueForRetry(all: List<OutgoingSms>, now: Long): List<OutgoingSms> = all.filter { m ->
        val young = now - m.createdAt < GIVE_UP_AFTER_MS
        val stuckSending = m.state == SmsState.SENDING && now - m.updatedAt > 3 * 60_000L
        young && m.attempts < MAX_ATTEMPTS &&
            (m.state == SmsState.QUEUED || m.state == SmsState.FAILED || stuckSending)
    }

    /** Messages that are still on their way and need watching. */
    fun stillPending(all: List<OutgoingSms>, now: Long): Boolean = all.any { m ->
        now - m.createdAt < GIVE_UP_AFTER_MS && m.attempts < MAX_ATTEMPTS &&
            (m.state == SmsState.QUEUED || m.state == SmsState.FAILED || m.state == SmsState.SENDING)
    }

    /** Called when the user allows texts: anything waiting for permission goes now. */
    fun releaseWaiting(context: Context) {
        if (!Need.SEND_SMS.granted(context)) return
        val now = System.currentTimeMillis()
        ImSafeApp.graph.outbox.all
            .filter { it.state == SmsState.NO_PERMISSION && now - it.createdAt < GIVE_UP_AFTER_MS }
            .forEach { send(context, it.id) }
        Notify.cancel(context, Notify.ID_SMS_PROBLEM)
    }

    fun scheduleRetry(context: Context, delay: Long, unit: TimeUnit) {
        val req = OneTimeWorkRequestBuilder<SmsRetryWorker>()
            .setInitialDelay(delay, unit)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 60, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(RETRY_WORK, ExistingWorkPolicy.KEEP, req)
    }

    private fun statusIntent(context: Context, action: String, id: String, part: Int, attempt: Int): PendingIntent {
        val intent = Intent(context, SmsStatusReceiver::class.java)
            .setAction(action)
            .setData("imsafe://sms/$id/$part/$attempt".toUri())
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_ATTEMPT, attempt)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        return PendingIntent.getBroadcast(context, (id.hashCode() * 31 + part) * 31 + attempt, intent, flags)
    }

    private fun smsManager(context: Context): SmsManager? = try {
        val subId = SubscriptionManager.getDefaultSmsSubscriptionId()
        val base = context.getSystemService(SmsManager::class.java)
        if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            if (Build.VERSION.SDK_INT >= 31) base?.createForSubscriptionId(subId)
            else @Suppress("DEPRECATION") SmsManager.getSmsManagerForSubscriptionId(subId)
        } else {
            base ?: @Suppress("DEPRECATION") SmsManager.getDefault()
        }
    } catch (_: Exception) {
        null
    }
}
