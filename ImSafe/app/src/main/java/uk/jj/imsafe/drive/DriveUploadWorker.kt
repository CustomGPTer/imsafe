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
import uk.jj.imsafe.data.LinkState
import uk.jj.imsafe.data.MessageValues
import uk.jj.imsafe.data.ShareKind
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.Templates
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
        if (share.linkState == LinkState.SENT || share.linkState == LinkState.NOT_USED) return Result.success()
        val photo = share.photoPath?.let { File(it) }
        if (photo == null || !photo.exists()) {
            graph.shares.edit(shareId) { it.copy(linkState = LinkState.FAILED, linkError = "The photo is no longer on the phone") }
            return Result.success()
        }
        if (System.currentTimeMillis() - share.createdAt > GIVE_UP_MS) {
            graph.shares.edit(shareId) { it.copy(linkState = LinkState.FAILED, linkError = "Gave up after a day without a connection") }
            return Result.success()
        }

        val token = when (val auth = DriveClient.authorize(applicationContext)) {
            is AuthOutcome.Token -> auth.accessToken
            is AuthOutcome.NeedsUser -> {
                graph.shares.edit(shareId) { it.copy(linkState = LinkState.NEEDS_SIGN_IN) }
                graph.settings.update { it.copy(driveNeedsSignIn = true) }
                Notify.driveNeedsSignIn(applicationContext)
                return Result.success()
            }
            is AuthOutcome.Unavailable -> {
                graph.shares.edit(shareId) { it.copy(linkError = auth.reason) }
                return if (runAttemptCount < 8) Result.retry() else fail(shareId, auth.reason)
            }
        }

        graph.shares.edit(shareId) { it.copy(linkState = LinkState.UPLOADING, linkError = null) }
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
            val link = DriveClient.shareByLink(token, current.driveFileId!!, current.driveLink)
            graph.shares.edit(shareId) { it.copy(driveLink = link, linkState = LinkState.SENT, linkError = null) }
            sendLinks(shareId, link)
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

    private fun retryOrFail(shareId: String, reason: String): Result {
        ImSafeApp.graph.shares.edit(shareId) { it.copy(linkState = LinkState.WAITING, linkError = reason) }
        return if (runAttemptCount < 20) Result.retry() else fail(shareId, reason)
    }

    private fun fail(shareId: String, reason: String): Result {
        ImSafeApp.graph.shares.edit(shareId) { it.copy(linkState = LinkState.FAILED, linkError = reason) }
        return Result.success()
    }

    private fun sendLinks(shareId: String, link: String) {
        val graph = ImSafeApp.graph
        val share = graph.shares.get(shareId) ?: return
        val settings = graph.settings.value
        // Don't send the link twice if this work ran again after a crash.
        if (graph.outbox.forShare(shareId).any { it.kind == SmsKind.PHOTO_LINK }) return
        for (contactId in share.recipients) {
            val c = graph.contacts.get(contactId) ?: continue
            val body = Templates.render(
                settings.wording.photoLink,
                MessageValues(name = settings.userName, contactFirstName = c.firstName, time = share.createdAt, link = link),
            )
            SmsSender.queue(applicationContext, SmsSender.newMessage(c.number, c.name, c.id, body, SmsKind.PHOTO_LINK, shareId))
        }
    }

    companion object {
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
                .filter { it.linkState in setOf(LinkState.WAITING, LinkState.NEEDS_SIGN_IN, LinkState.UPLOADING) && now - it.createdAt < GIVE_UP_MS }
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
