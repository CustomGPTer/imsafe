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
import uk.jj.imsafe.data.ContactStatus
import uk.jj.imsafe.data.OutgoingSms
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.system.Need
import uk.jj.imsafe.system.Notify
import java.util.UUID
import java.util.concurrent.TimeUnit

/** What will happen next to a text that hasn't gone. */
enum class SmsOutlook { RETRYING, NEEDS_PERMISSION, GAVE_UP, NONE }

object SmsSender {
    const val ACTION_SENT = "uk.jj.imsafe.action.SMS_SENT"
    const val ACTION_DELIVERED = "uk.jj.imsafe.action.SMS_DELIVERED"
    const val EXTRA_ID = "id"
    const val EXTRA_ATTEMPT = "attempt"
    const val EXTRA_PART = "part"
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
        attemptLimit = MAX_ATTEMPTS,
    )

    /** Saves the message first, so nothing is lost if the phone dies, then tries to send it. */
    fun queue(context: Context, msg: OutgoingSms, practice: Boolean = ImSafeApp.graph.settings.value.testMode()) {
        // Practice belongs to the walk or photo it started with, so a real alert stays real and a
        // practice never turns into one. Everything is shown as it would be, but only invites really go.
        if (msg.kind != SmsKind.INVITE && practice) {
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
        if (msg.state == SmsState.SENT || msg.state == SmsState.DELIVERED || msg.state == SmsState.TEST || msg.state == SmsState.CANCELLED) return
        // Things may have changed since it was written, so check again right before it goes.
        val stop = noLongerWanted(msg)
        if (stop != null) {
            outbox.edit(id) { it.copy(state = SmsState.CANCELLED, superseded = true, lastError = stop, updatedAt = System.currentTimeMillis()) }
            return
        }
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
                state = SmsState.SENDING, parts = parts.size, attempts = attempt,
                sentParts = emptySet(), failedParts = emptySet(), deliveredParts = emptySet(),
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
            it.copy(state = if (it.superseded) SmsState.CANCELLED else SmsState.FAILED, lastError = reason, updatedAt = System.currentTimeMillis())
        }
        scheduleRetry(context, 30, TimeUnit.SECONDS)
    }

    /**
     * Why a message must not go any more, or null if it should. The contact has to be the same
     * person, on the same number, who still wants to hear from the user.
     */
    fun noLongerWanted(m: OutgoingSms): String? {
        if (m.superseded) return "No longer needed"
        val id = m.contactId ?: return null
        val c = ImSafeApp.graph.contacts.get(id) ?: return "No longer one of your contacts"
        return when {
            c.number != m.number -> "Their number has changed"
            m.kind == SmsKind.INVITE -> null
            c.status == ContactStatus.DECLINED -> "They said no to ImSafe messages"
            m.aboutAPhoto() && !c.getsPhotoAndTaxi -> "They no longer get photo and taxi messages"
            else -> null
        }
    }

    private fun OutgoingSms.aboutAPhoto() = kind == SmsKind.PHOTO || kind == SmsKind.TAXI || kind == SmsKind.PHOTO_LINK ||
        (kind == SmsKind.LOCATION_FOLLOW_UP && shareId?.startsWith("walk-") != true)

    /** The one place that decides whether ImSafe will try a message again by itself. */
    fun outlook(m: OutgoingSms, now: Long): SmsOutlook = when (m.state) {
        SmsState.QUEUED, SmsState.SENDING, SmsState.FAILED ->
            if (!m.superseded && now - m.createdAt < GIVE_UP_AFTER_MS && m.attempts < m.attemptLimit) SmsOutlook.RETRYING else SmsOutlook.GAVE_UP
        SmsState.NO_PERMISSION -> if (now - m.createdAt < GIVE_UP_AFTER_MS) SmsOutlook.NEEDS_PERMISSION else SmsOutlook.GAVE_UP
        else -> SmsOutlook.NONE
    }

    /** Messages that should be (re)sent now. */
    fun dueForRetry(all: List<OutgoingSms>, now: Long): List<OutgoingSms> = all.filter { m ->
        val stuckSending = m.state == SmsState.SENDING && now - m.updatedAt > 3 * 60_000L
        outlook(m, now) == SmsOutlook.RETRYING && (m.state == SmsState.QUEUED || m.state == SmsState.FAILED || stuckSending)
    }

    /** Messages that are still on their way and need watching. */
    fun stillPending(all: List<OutgoingSms>, now: Long): Boolean = all.any { outlook(it, now) == SmsOutlook.RETRYING }

    /** "Try again" on a message ImSafe has stopped trying: only while what it says is still true. */
    fun canTryAgain(m: OutgoingSms, now: Long) =
        m.state == SmsState.FAILED && !m.superseded && now - m.createdAt < GIVE_UP_AFTER_MS && outlook(m, now) == SmsOutlook.GAVE_UP && noLongerWanted(m) == null

    fun tryAgain(context: Context, id: String) {
        ImSafeApp.graph.outbox.edit(id) { it.copy(attemptLimit = it.attempts + MAX_ATTEMPTS) }
        send(context, id)
    }

    /** Folds one report about one part into the message. Each part counts once, however often it's reported. */
    fun withReport(m: OutgoingSms, part: Int, delivered: Boolean, ok: Boolean, reason: String?, now: Long): OutgoingSms {
        val sent = if (ok) m.sentParts + part else m.sentParts
        val arrived = if (ok && delivered) m.deliveredParts + part else m.deliveredParts
        // A part that has arrived has certainly gone, whatever else is reported about it.
        val failed = when {
            ok && delivered -> m.failedParts - part
            !ok && !delivered && part !in arrived -> m.failedParts + part
            else -> m.failedParts
        }
        val state = when {
            // One missing part can hold the location, so the whole text counts as not sent.
            failed.isNotEmpty() -> if (m.superseded) SmsState.CANCELLED else SmsState.FAILED
            arrived.size >= m.parts -> SmsState.DELIVERED
            sent.size >= m.parts -> SmsState.SENT
            else -> SmsState.SENDING
        }
        return m.copy(
            sentParts = sent, deliveredParts = arrived, failedParts = failed, state = state, everSent = m.everSent || ok,
            lastError = if (failed.isEmpty()) null else reason ?: m.lastError, updatedAt = now,
        )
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
            .putExtra(EXTRA_PART, part)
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
