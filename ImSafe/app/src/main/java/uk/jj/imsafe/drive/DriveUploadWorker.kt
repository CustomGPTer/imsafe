// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.drive

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.ContactStatus
import uk.jj.imsafe.data.LinkState
import uk.jj.imsafe.data.MessageValues
import uk.jj.imsafe.data.Share
import uk.jj.imsafe.data.ShareKind
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.data.Wording
import uk.jj.imsafe.data.reachable
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.system.Notify
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class DriveUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val shareId = inputData.getString(KEY_SHARE) ?: return Result.success()
        val graph = ImSafeApp.graph
        val share = graph.shares.get(shareId) ?: return Result.success()
        if (share.linkState == LinkState.SENT) {
            // Uploaded, but the app may have been closed before every text was made.
            share.driveLink?.let { sendLinks(applicationContext, shareId, it) }
            return Result.success()
        }
        if (!share.linkPending || share.test) return Result.success()
        stopReason(share)?.let { cancel(applicationContext, shareId, it); return Result.success() }
        val photo = share.photoPath?.let { File(it) }
        if (photo == null || !photo.exists()) {
            graph.shares.edit(shareId) { it.copy(linkState = LinkState.FAILED, linkError = "The photo is no longer on the phone") }
            return Result.success()
        }
        if (System.currentTimeMillis() - (share.linkRequestedAt ?: share.createdAt) > GIVE_UP_MS) {
            graph.shares.edit(shareId) { it.copy(linkState = LinkState.FAILED, linkError = "Gave up after a day without a connection") }
            return Result.success()
        }

        val token = when (val auth = DriveClient.authorize(applicationContext)) {
            is AuthOutcome.Token -> auth.accessToken
            is AuthOutcome.NeedsUser -> {
                whilePending(shareId) { it.copy(linkState = LinkState.NEEDS_SIGN_IN) }
                graph.settings.update { it.copy(driveNeedsSignIn = true) }
                Notify.driveNeedsSignIn(applicationContext)
                return Result.success()
            }
            is AuthOutcome.Unavailable -> {
                graph.shares.edit(shareId) { it.copy(linkError = auth.reason) }
                return if (runAttemptCount < 8) Result.retry() else fail(shareId, auth.reason)
            }
        }

        whilePending(shareId) { it.copy(linkState = LinkState.UPLOADING, linkError = null) }
        var stage = "upload"
        return try {
            // Upload once only; if sharing failed last time, just try the sharing again.
            var current = graph.shares.get(shareId) ?: return Result.success()
            if (current.driveFileId == null) {
                val folder = DriveClient.ensureFolder(token, graph.settings.value.driveFolderId)
                if (folder != graph.settings.value.driveFolderId) graph.settings.update { it.copy(driveFolderId = folder) }
                val jpeg = prepare(photo)
                val stamp = SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.UK).format(Date(share.createdAt))
                val label = if (share.kind == ShareKind.TAXI) "taxi" else "photo"
                val up = DriveClient.uploadPhoto(token, folder, "ImSafe $stamp $label.jpg", jpeg)
                current = graph.shares.edit(shareId) { it.copy(driveFileId = up.id, driveLink = up.link) } ?: return Result.success()
            }
            stage = "share"
            // The user may have switched links off or disconnected while it was uploading.
            val latest = graph.shares.get(shareId) ?: return Result.success()
            if (!latest.linkPending) return Result.success()
            stopReason(latest)?.let { cancel(applicationContext, shareId, it); return Result.success() }
            val link = DriveClient.shareByLink(token, current.driveFileId!!, current.driveLink)
            graph.shares.edit(shareId) { it.copy(driveLink = link) }
            // Every text is saved before the upload counts as finished, so none can be forgotten.
            sendLinks(applicationContext, shareId, link)
            graph.shares.edit(shareId) { it.copy(linkState = LinkState.SENT, linkError = null) }
            if (!graph.settings.value.keepPhotosOnPhone) photo.delete()
            Result.success()
        } catch (e: DriveHttpException) {
            when (e.code) {
                401 -> {
                    DriveClient.forgetToken(applicationContext, token)
                    retryOrFail(shareId, "Google asked for a fresh sign-in token")
                }
                403 -> if (stage == "share" && runAttemptCount >= 3)
                    fail(shareId, "Your Google account doesn't allow sharing by link, so the photo is only in your Drive")
                else retryOrFail(shareId, "Google Drive is busy, trying again")
                429, 500, 502, 503, 504 -> retryOrFail(shareId, "Google Drive is busy, trying again")
                else -> fail(shareId, "Google Drive refused the photo (${e.code})")
            }
        } catch (e: IOException) {
            retryOrFail(shareId, "No connection, trying again")
        } catch (e: OutOfMemoryError) {
            fail(shareId, "The photo was too large to prepare")
        }
    }

    /** Changes the share only while it's still meant to go, so stopping it can't be undone by a late result. */
    private fun whilePending(shareId: String, f: (Share) -> Share) =
        ImSafeApp.graph.shares.edit(shareId) { if (it.linkPending) f(it) else it }

    private fun retryOrFail(shareId: String, reason: String): Result {
        whilePending(shareId) { it.copy(linkState = LinkState.WAITING, linkError = reason) }
        return if (runAttemptCount < 20) Result.retry() else fail(shareId, reason)
    }

    private fun fail(shareId: String, reason: String): Result {
        whilePending(shareId) { it.copy(linkState = LinkState.FAILED, linkError = reason) }
        return Result.success()
    }

    companion object {
        /** Why a waiting photo mustn't be uploaded or shared any more, or null if it still should. */
        internal fun stopReason(share: Share): String? {
            val s = ImSafeApp.graph.settings.value
            return when {
                !s.driveConnected -> "Stopped: Google Drive was disconnected"
                !s.drivePhotoLinks -> "Stopped: photo links were switched off"
                share.account != null && s.driveEmail != null && share.account != s.driveEmail ->
                    "Stopped: a different Google account is connected now"
                else -> null
            }
        }

        private fun cancel(context: Context, shareId: String, reason: String) {
            ImSafeApp.graph.shares.edit(shareId) { it.copy(linkState = LinkState.CANCELLED, linkError = reason) }
            WorkManager.getInstance(context).cancelUniqueWork("drive-$shareId")
        }

        /** Stops every upload that hasn't finished. They only start again if the user asks for each one. */
        fun cancelAll(context: Context, reason: String) {
            ImSafeApp.graph.shares.all.filter { it.linkPending }.forEach { cancel(context, it.id, reason) }
        }

        /**
         * Texts the link to everyone who was meant to get the photo and still may: the same person, on
         * the same number, who still wants photos. Anyone who already has a link text is skipped, so
         * it's safe to run again after an interruption.
         */
        internal fun sendLinks(context: Context, shareId: String, link: String, practice: Boolean = false) {
            val graph = ImSafeApp.graph
            val share = graph.shares.get(shareId) ?: return
            val settings = graph.settings.value
            val sent = graph.outbox.forShare(shareId)
            val round = share.linkRequestedAt ?: share.createdAt
            val done = sent.filter { it.kind == SmsKind.PHOTO_LINK && it.createdAt >= round }.mapNotNull { it.contactId }.toSet()
            val msgs = share.recipients.mapNotNull { contactId ->
                val c = graph.contacts.get(contactId) ?: return@mapNotNull null
                val meant = share.recipientNumbers[contactId] ?: sent.firstOrNull { it.contactId == contactId }?.number
                if (contactId in done || c.status == ContactStatus.DECLINED || !c.getsPhotoAndTaxi || (meant != null && meant != c.number)) null
                else {
                    val body = Templates.render(
                        Wording.safe(SmsKind.PHOTO_LINK, settings.wording.photoLink),
                        MessageValues(name = settings.userName, contactFirstName = c.firstName, time = share.createdAt, link = link),
                    )
                    SmsSender.newMessage(c.number, c.name, c.id, body, SmsKind.PHOTO_LINK, shareId)
                }
            }
            if (practice) {
                msgs.forEach { SmsSender.queue(context, it, practice = true) }
                return
            }
            graph.outbox.putAll(msgs)
            msgs.forEach { SmsSender.send(context, it.id) }
        }

        /** Shows what the second text would say, with nothing uploaded and nothing sent. */
        fun showPracticeLinks(context: Context, shareId: String) =
            sendLinks(context, shareId, "https://drive.google.com/ (practice, no real link)", practice = true)

        /**
         * "Try again" on a photo that stopped. [fresh] is for one that's too old or was cancelled:
         * it's a new send, to the contacts who get photos now.
         */
        fun sendAgain(context: Context, shareId: String, fresh: Boolean) {
            val graph = ImSafeApp.graph
            val s = graph.settings.value
            graph.shares.edit(shareId) {
                val to = graph.contacts.all.reachable().filter { c -> c.getsPhotoAndTaxi }
                val moved = it.account != s.driveEmail
                it.copy(
                    linkState = LinkState.WAITING, linkError = null, linkRequestedAt = System.currentTimeMillis(), account = s.driveEmail,
                    recipients = if (fresh) to.map { c -> c.id } else it.recipients,
                    recipientNumbers = if (fresh) to.associate { c -> c.id to c.number } else it.recipientNumbers,
                    // A copy in another account can't be shared from this one.
                    driveFileId = if (moved) null else it.driveFileId, driveLink = if (moved) null else it.driveLink,
                )
            }
            WorkManager.getInstance(context).cancelUniqueWork("drive-$shareId")
            enqueue(context, shareId)
        }

        /** Whether [share] can only be sent as a new message, because its own day of tries is over or it was stopped. */
        fun needsFreshSend(share: Share, now: Long = System.currentTimeMillis()) =
            share.linkState == LinkState.CANCELLED || now - (share.linkRequestedAt ?: share.createdAt) > GIVE_UP_MS

        private const val KEY_SHARE = "share"
        private const val GIVE_UP_MS = 24L * 60 * 60 * 1000
        private const val MAX_EDGE = 2048

        fun enqueue(context: Context, shareId: String) {
            val req = OneTimeWorkRequestBuilder<DriveUploadWorker>()
                .setInputData(workDataOf(KEY_SHARE to shareId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("drive-$shareId", ExistingWorkPolicy.KEEP, req)
        }

        /** After the user signs in again, send every photo that was waiting. */
        fun resumeWaiting(context: Context) {
            val now = System.currentTimeMillis()
            ImSafeApp.graph.shares.all
                .filter { it.linkPending && !it.test && now - (it.linkRequestedAt ?: it.createdAt) < GIVE_UP_MS }
                .forEach {
                    ImSafeApp.graph.shares.edit(it.id) { s -> s.copy(linkState = LinkState.WAITING) }
                    enqueue(context, it.id)
                }
        }

        /** Shrinks to a phone-friendly size, turns it the right way up and drops all hidden photo data. */
        fun prepare(file: File): ByteArray {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= MAX_EDGE || bounds.outHeight / (sample * 2) >= MAX_EDGE) sample *= 2
            val decoded = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: throw IOException("Couldn't read the photo")
            val rotation = try {
                ExifInterface(file.absolutePath).rotationDegrees
            } catch (_: Exception) {
                0
            }
            val longEdge = maxOf(decoded.width, decoded.height)
            val scale = if (longEdge > MAX_EDGE) MAX_EDGE.toFloat() / longEdge else 1f
            val matrix = Matrix().apply {
                if (scale != 1f) postScale(scale, scale)
                if (rotation != 0) postRotate(rotation.toFloat())
            }
            val finalBitmap = if (matrix.isIdentity) decoded
            else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            val out = ByteArrayOutputStream()
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            if (finalBitmap !== decoded) finalBitmap.recycle()
            decoded.recycle()
            return out.toByteArray()
        }
    }
}
