// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.capture

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.LinkState
import uk.jj.imsafe.data.MessageValues
import uk.jj.imsafe.data.Share
import uk.jj.imsafe.data.ShareKind
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.data.Wording
import uk.jj.imsafe.data.reachable
import uk.jj.imsafe.drive.DriveUploadWorker
import uk.jj.imsafe.location.Fix
import uk.jj.imsafe.location.Locator
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.system.DeviceInfo
import java.io.File
import java.util.UUID

object ShareCoordinator {

    fun recipientsAvailable(): Boolean =
        ImSafeApp.graph.contacts.all.reachable().any { it.getsPhotoAndTaxi }

    /**
     * Sends a photo or taxi message straight away, with no confirm step.
     * Runs in the app's own scope so it carries on if the camera screen closes.
     * Returns the id of the new share so the screen can show progress.
     */
    fun send(context: Context, kind: ShareKind, photo: File?, fix: Deferred<Fix?>): String {
        val app = context.applicationContext
        val graph = ImSafeApp.graph
        val shareId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val settings = graph.settings.value
        val recipients = graph.contacts.all.reachable().filter { it.getsPhotoAndTaxi }
        val driveLink = photo != null && settings.driveConnected && settings.drivePhotoLinks
        // Decided once, here: a practice photo stays a practice even if test mode ends before it's done.
        val practice = settings.testMode(now)

        graph.shares.put(
            Share(
                id = shareId, kind = kind, createdAt = now, photoPath = photo?.absolutePath,
                battery = DeviceInfo.batteryPercent(app), recipients = recipients.map { it.id },
                linkState = if (!driveLink) LinkState.NOT_USED else if (practice) LinkState.TEST else LinkState.WAITING,
                test = practice, recipientNumbers = recipients.associate { it.id to it.number },
                account = settings.driveEmail, linkRequestedAt = now,
            ),
        )

        ImSafeApp.instance.appScope.launch {
            val (firstFix, plate) = coroutineScope {
                val p = async {
                    if (kind == ShareKind.TAXI && settings.plateReader && photo != null) readPlate(app, photo) else null
                }
                // Give the location a few more seconds; the camera screen started looking when it opened.
                val f = withTimeoutOrNull(6_000) { fix.await() }
                f to p.await()
            }
            graph.shares.edit(shareId) {
                it.copy(
                    latitude = firstFix?.latitude, longitude = firstFix?.longitude,
                    accuracyMetres = firstFix?.accuracyMetres, fixTime = firstFix?.time, plate = plate,
                    locationInText = firstFix != null, locationSearchEnded = firstFix != null,
                )
            }
            val template = if (kind == ShareKind.TAXI) Wording.safe(SmsKind.TAXI, settings.wording.taxi)
            else Wording.safe(SmsKind.PHOTO, settings.wording.photo)
            for (c in recipients) {
                val body = Templates.render(
                    template,
                    MessageValues(
                        name = settings.userName, contactFirstName = c.firstName, time = now,
                        latitude = firstFix?.latitude, longitude = firstFix?.longitude,
                        accuracyMetres = firstFix?.accuracyMetres, fixAgeMillis = firstFix?.ageMillis(now),
                        battery = graph.shares.get(shareId)?.battery, plate = plate, photoWillFollow = driveLink,
                    ),
                )
                val kindOfSms = if (kind == ShareKind.TAXI) SmsKind.TAXI else SmsKind.PHOTO
                SmsSender.queue(app, SmsSender.newMessage(c.number, c.name, c.id, body, kindOfSms, shareId, now), practice)
            }
            if (driveLink && !practice) DriveUploadWorker.enqueue(app, shareId)
            if (driveLink && practice) DriveUploadWorker.showPracticeLinks(app, shareId)

            // No location yet: keep looking for a minute and send it when found.
            if (firstFix == null) {
                val late = fix.await() ?: Locator.current(app, 50_000) ?: Locator.lastKnown(app)
                if (late == null) graph.shares.edit(shareId) { it.copy(locationSearchEnded = true) }
                else {
                    graph.shares.edit(shareId) {
                        it.copy(
                            latitude = late.latitude, longitude = late.longitude, accuracyMetres = late.accuracyMetres,
                            fixTime = late.time, locationSearchEnded = true,
                        )
                    }
                    for (c in recipients) {
                        val body = Templates.render(
                            Templates.LOCATION_FOLLOW_UP,
                            MessageValues(
                                name = settings.userName, time = now, latitude = late.latitude, longitude = late.longitude,
                                accuracyMetres = late.accuracyMetres, fixAgeMillis = late.ageMillis(),
                            ),
                        )
                        SmsSender.queue(app, SmsSender.newMessage(c.number, c.name, c.id, body, SmsKind.LOCATION_FOLLOW_UP, shareId), practice)
                    }
                }
            }
        }
        return shareId
    }

    private suspend fun readPlate(context: Context, photo: File): String? = withTimeoutOrNull(3_500) {
        try {
            val image = InputImage.fromFilePath(context, Uri.fromFile(photo))
            val recogniser = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val text = recogniser.process(image).await()
                val lines = text.textBlocks.flatMap { b -> b.lines.map { it.text } } + text.textBlocks.map { it.text }
                PlateFinder.find(lines)
            } finally {
                recogniser.close()
            }
        } catch (_: Exception) {
            null
        }
    }
}
