// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe

import android.app.Activity
import android.content.Intent
import android.telephony.SmsManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uk.jj.imsafe.data.AcceptedBy
import uk.jj.imsafe.data.ContactList
import uk.jj.imsafe.data.ContactStatus
import uk.jj.imsafe.data.EndReason
import uk.jj.imsafe.data.JsonStore
import uk.jj.imsafe.data.LinkState
import uk.jj.imsafe.data.OutgoingSms
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.data.Place
import uk.jj.imsafe.data.Reason
import uk.jj.imsafe.data.Replies
import uk.jj.imsafe.data.ReplyMeaning
import uk.jj.imsafe.data.Settings
import uk.jj.imsafe.data.Share
import uk.jj.imsafe.data.ShareKind
import uk.jj.imsafe.data.ShareStatus
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.SmsState
import uk.jj.imsafe.data.Tone
import uk.jj.imsafe.data.Wording
import uk.jj.imsafe.drive.DriveUploadWorker
import uk.jj.imsafe.location.Fix
import uk.jj.imsafe.location.LocationAccess
import uk.jj.imsafe.location.Locator
import uk.jj.imsafe.sms.SmsOutlook
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.sms.SmsStatusReceiver
import uk.jj.imsafe.system.Permissions
import uk.jj.imsafe.walk.AlertStatus
import uk.jj.imsafe.walk.PinCheck
import uk.jj.imsafe.walk.PinResult
import uk.jj.imsafe.walk.WalkActionReceiver
import uk.jj.imsafe.walk.WalkEngine
import java.io.File

/** One test for each fault put right in 1.0.4, so none of them can come back unnoticed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AuditTest {
    private val app get() = ApplicationProvider.getApplicationContext<ImSafeApp>()
    private val g get() = ImSafeApp.graph
    private val t0 = System.currentTimeMillis()
    private val home = Place("Home", 53.4808, -2.2426)
    private val away = Fix(53.4700, -2.2600, 8f, t0)
    private val min = 60_000L

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        g.contacts.all.forEach { g.contacts.remove(it.id) }
        g.settings.update { Settings(userName = "Jon", onboardingDone = true) }
        g.contacts.add("Sam Smith", "+447911123456")
        g.contacts.add("Mum", "+447911123457")
        g.journeys.current?.let { g.journeys.finish(it.id, EndReason.ENDED_BY_USER, t0) }
        g.journeys.hidden?.let { g.journeys.finishHidden(it.id, t0) }
        g.outbox.all.forEach { m -> g.outbox.edit(m.id) { it.copy(shareId = "old", createdAt = 1, state = SmsState.SENT) } }
        g.pin.clear(); g.duressPin.clear()
    }

    private fun allowTexts() = shadowOf(app).grantPermissions(android.Manifest.permission.SEND_SMS)
    private fun texts(id: String, kind: SmsKind) = g.outbox.all.filter { it.kind == kind && it.shareId == "walk-$id" }
    private fun sam() = g.contacts.all.first { it.name == "Sam Smith" }

    private fun report(id: String, action: String, part: Int, ok: Boolean) {
        val m = g.outbox.get(id)!!
        val i = Intent(app, SmsStatusReceiver::class.java).setAction(action)
            .putExtra(SmsSender.EXTRA_ID, id).putExtra(SmsSender.EXTRA_ATTEMPT, m.attempts).putExtra(SmsSender.EXTRA_PART, part)
        // The result code can only be set by the system, so stand in for it.
        val r = SmsStatusReceiver()
        val make = org.robolectric.shadows.ShadowBroadcastPendingResult::class.java
            .getDeclaredMethod("create", Int::class.java, String::class.java, android.os.Bundle::class.java, Boolean::class.java)
            .apply { isAccessible = true }
        val pending = make.invoke(null, if (ok) Activity.RESULT_OK else SmsManager.RESULT_ERROR_NO_SERVICE, null, null, false)
        android.content.BroadcastReceiver::class.java.getMethod("setPendingResult", android.content.BroadcastReceiver.PendingResult::class.java).invoke(r, pending)
        r.onReceive(app, i)
    }

    @Test fun aStaleOrRoughLocationNeverEndsAWalk() {
        val j = WalkEngine.start(app, home, 60, true, away, now = t0)
        val now = t0 + 61 * min
        g.journeys.edit(j.id) { it.copy(dueAt = now + 60 * min) }
        // An hour old, right at the destination.
        repeat(3) { WalkEngine.onFix(app, Fix(home.latitude, home.longitude, 5f, t0 + 1_000L * it + 1), 80, now = now) }
        assertNotNull(WalkEngine.current())
        // Fresh, but 90 m away with 50 m accuracy.
        repeat(3) { WalkEngine.onFix(app, Fix(home.latitude + 0.00081, home.longitude, 50f, now + it * 5_000), 80, now = now + it * 5_000) }
        assertNotNull(WalkEngine.current())
        // Fresh and close, but far too uncertain.
        repeat(3) { WalkEngine.onFix(app, Fix(home.latitude, home.longitude, 90f, now + 20_000 + it * 5_000), 80, now = now + 20_000 + it * 5_000) }
        assertNotNull(WalkEngine.current())
        assertEquals(0, texts(j.id, SmsKind.HOME_SAFE).size)
        // Out of order: an older one after a newer one doesn't count either.
        WalkEngine.onFix(app, Fix(home.latitude, home.longitude, 8f, now + 40_000), 80, now = now + 40_000)
        WalkEngine.onFix(app, Fix(home.latitude, home.longitude, 8f, now + 35_000), 80, now = now + 41_000)
        assertNotNull(WalkEngine.current())
        // Two good ones in a row do, once.
        WalkEngine.onFix(app, Fix(home.latitude, home.longitude, 8f, now + 46_000), 80, now = now + 46_000)
        WalkEngine.onFix(app, Fix(home.latitude, home.longitude, 8f, now + 52_000), 80, now = now + 52_000)
        assertNull(WalkEngine.current())
        assertEquals(2, texts(j.id, SmsKind.HOME_SAFE).size)
    }

    @Test fun nothingReplacesARunningWalkOrAHiddenAlert() {
        val walk = WalkEngine.start(app, null, 30, false, away, now = t0)
        assertEquals(walk.id, WalkEngine.startShift(app, 60, null, now = t0 + min).id)
        assertEquals(walk.id, WalkEngine.start(app, home, 5, false, null, now = t0 + min).id)
        assertEquals(walk.id, WalkEngine.current()!!.id)

        WalkEngine.duress(app, now = t0 + 2 * min)
        val h = WalkEngine.hidden()!!
        assertNull(WalkEngine.current())
        val timer = WalkEngine.start(app, null, 20, false, away, now = t0 + 3 * min)
        assertEquals(timer.id, WalkEngine.current()!!.id)
        assertEquals(h.id, WalkEngine.hidden()!!.id)
        WalkEngine.tick(app, t0 + 7 * min + 1)
        assertEquals(2, texts(h.id, SmsKind.UPDATE).size)
        // Asking for help openly still works while the hidden alert runs.
        WalkEngine.endSafely(app, EndReason.ENDED_BY_USER, t0 + 8 * min)
        WalkEngine.startAlert(app, Reason.MANUAL, t0 + 9 * min)
        assertEquals(Phase.ALERTING, WalkEngine.current()!!.phase)
        assertNotNull(WalkEngine.hidden())
        WalkEngine.tick(app, t0 + 32 * min + 1)
        assertNull(WalkEngine.hidden())
    }

    @Test fun aLateButtonCantDismissACheck() {
        val j = WalkEngine.start(app, null, 20, false, away, now = t0)
        val add = WalkActionReceiver.intent(app, WalkActionReceiver.ACTION_ADD_TEN, j.id)
        WalkEngine.panic(app, now = t0 + 1_000)
        val ends = WalkEngine.current()!!.checkEndsAt
        WalkActionReceiver().onReceive(app, add)
        assertEquals(Phase.CHECKING, WalkEngine.current()!!.phase)
        assertEquals(ends, WalkEngine.current()!!.checkEndsAt)
        WalkEngine.passCheck(app, t0 + 2_000)
        WalkEngine.endSafely(app, EndReason.ENDED_BY_USER, t0 + 3_000)

        val shift = WalkEngine.startShift(app, 60, null, now = t0)
        WalkEngine.startCheck(app, Reason.FALL, t0 + 5_000)
        WalkActionReceiver().onReceive(app, WalkActionReceiver.intent(app, WalkActionReceiver.ACTION_CHECK_IN, shift.id))
        assertEquals(Phase.CHECKING, WalkEngine.current()!!.phase)
        // A button from an earlier walk does nothing to this one.
        WalkEngine.passCheck(app, t0 + 6_000)
        val due = WalkEngine.current()!!.dueAt
        WalkActionReceiver().onReceive(app, WalkActionReceiver.intent(app, WalkActionReceiver.ACTION_CHECK_IN, j.id))
        assertEquals(due, WalkEngine.current()!!.dueAt)
    }

    @Test fun aTextIsOnlySentWhenEveryPartIs() {
        allowTexts()
        val m = SmsSender.newMessage("+447911123456", "Sam", null, "x", SmsKind.ALERT)
        g.outbox.put(m.copy(state = SmsState.SENDING, parts = 2, attempts = 1))
        report(m.id, SmsSender.ACTION_SENT, 0, true)
        report(m.id, SmsSender.ACTION_SENT, 0, true)
        assertEquals(SmsState.SENDING, g.outbox.get(m.id)!!.state)
        report(m.id, SmsSender.ACTION_SENT, 1, false)
        report(m.id, SmsSender.ACTION_DELIVERED, 0, true)
        val after = g.outbox.get(m.id)!!
        assertEquals(SmsState.FAILED, after.state)
        assertEquals("No signal", after.lastError)
        assertEquals(listOf(m.id), SmsSender.dueForRetry(listOf(after), t0 + min).map { it.id })
        // A later complete attempt, reported in any order, does count.
        g.outbox.edit(m.id) { it.copy(state = SmsState.SENDING, attempts = 2, sentParts = emptySet(), failedParts = emptySet(), deliveredParts = emptySet()) }
        report(m.id, SmsSender.ACTION_SENT, 1, true)
        report(m.id, SmsSender.ACTION_DELIVERED, 1, true)
        report(m.id, SmsSender.ACTION_SENT, 0, true)
        assertEquals(SmsState.SENT, g.outbox.get(m.id)!!.state)
        report(m.id, SmsSender.ACTION_DELIVERED, 0, true)
        assertEquals(SmsState.DELIVERED, g.outbox.get(m.id)!!.state)
    }

    @Test fun cancellingStopsOldAlertsAndOnlyTellsPeopleWhoHeard() {
        val j = WalkEngine.start(app, null, 30, false, away, now = t0)
        WalkEngine.startAlert(app, Reason.MANUAL, t0 + 1_000)
        val (a, b) = texts(j.id, SmsKind.ALERT)
        g.outbox.edit(a.id) { it.copy(state = SmsState.FAILED, attempts = 1) }
        g.outbox.edit(b.id) { it.copy(state = SmsState.DELIVERED, attempts = 1, everSent = true) }
        WalkEngine.cancelAlert(app, t0 + 30_000)
        assertEquals(SmsState.CANCELLED, g.outbox.get(a.id)!!.state)
        assertTrue(SmsSender.dueForRetry(g.outbox.all, t0 + 5 * min).none { it.kind == SmsKind.ALERT || it.kind == SmsKind.UPDATE })
        // Even asked directly, it's checked again right before it goes.
        allowTexts()
        SmsSender.send(app, a.id)
        assertEquals(SmsState.CANCELLED, g.outbox.get(a.id)!!.state)
        assertEquals(listOf(b.contactId), texts(j.id, SmsKind.ALL_CLEAR).map { it.contactId })
    }

    @Test fun cancellingBeforeAnythingWentIsSilent() {
        WalkEngine.startAlert(app, Reason.MANUAL, t0)
        val id = WalkEngine.current()!!.id
        WalkEngine.cancelAlert(app, t0 + 11_000)
        assertEquals(0, g.outbox.all.count { it.shareId == "walk-$id" })
    }

    @Test fun queuedTextsFollowTheContactListAsItIsNow() {
        val s = sam()
        fun waiting(kind: SmsKind = SmsKind.ALERT): String {
            val m = SmsSender.newMessage(s.number, s.name, s.id, "hello", kind)
            g.outbox.put(m.copy(state = SmsState.NO_PERMISSION)); return m.id
        }
        fun outcome(id: String): SmsState { SmsSender.releaseWaiting(app); return g.outbox.get(id)!!.state }
        allowTexts()
        g.contacts.markDeclined(s.id, t0)
        assertEquals(SmsState.CANCELLED, outcome(waiting()))
        g.contacts.markAccepted(s.id, AcceptedBy.MANUAL, t0)
        g.contacts.update(g.contacts.get(s.id)!!.copy(getsPhotoAndTaxi = false))
        assertEquals(SmsState.CANCELLED, outcome(waiting(SmsKind.PHOTO)))
        assertEquals(SmsState.SENDING, outcome(waiting()))
        g.contacts.update(g.contacts.get(s.id)!!.copy(number = "+447911999999"))
        assertEquals(SmsState.CANCELLED, outcome(waiting()))
        g.contacts.remove(s.id)
        assertEquals(SmsState.CANCELLED, outcome(waiting()))
    }

    @Test fun aPracticeNeverBecomesRealAndARealAlertStaysReal() {
        g.settings.update { it.copy(testModeUntil = t0 + 10 * min) }
        WalkEngine.startAlert(app, Reason.MANUAL, t0)
        WalkEngine.tick(app, t0 + 21_000)
        val id = WalkEngine.current()!!.id
        assertTrue(texts(id, SmsKind.ALERT).all { it.state == SmsState.TEST })
        g.settings.update { it.copy(testModeUntil = t0 + 3 * min) }
        WalkEngine.tick(app, t0 + 6 * min)
        assertNull(WalkEngine.current())
        assertTrue(g.outbox.all.filter { it.shareId == "walk-$id" }.all { it.state == SmsState.TEST })

        g.settings.update { it.copy(testModeUntil = 0) }
        WalkEngine.startAlert(app, Reason.MANUAL, t0 + 7 * min)
        g.settings.update { it.copy(testModeUntil = t0 + 60 * min) }
        WalkEngine.tick(app, t0 + 8 * min)
        val real = texts(WalkEngine.current()!!.id, SmsKind.ALERT)
        assertEquals(2, real.size)
        assertTrue(real.none { it.state == SmsState.TEST })
    }

    @Test fun anExpiredAlertSaysSoAndCanStartAgain() {
        WalkEngine.startAlert(app, Reason.MANUAL, t0)
        val id = WalkEngine.current()!!.id
        WalkEngine.tick(app, t0 + 21_000)
        val late = t0 + 12 * 60 * min + min
        WalkEngine.tick(app, late)
        val j = WalkEngine.current()!!
        assertNotNull(j.alertExpiredAt)
        assertFalse(WalkEngine.serviceNeeded())
        assertNull(WalkEngine.nextEventAt(late))
        assertEquals("Alert has stopped repeating", AlertStatus.now(app, j).headline)
        val before = texts(id, SmsKind.ALERT).size
        WalkEngine.startAlert(app, Reason.MANUAL, late + min)
        WalkEngine.tick(app, late + min + 21_000)
        assertEquals(before + 2, texts(id, SmsKind.ALERT).size)
        assertTrue(WalkEngine.serviceNeeded())
    }

    @Test fun panicDuringACheckKeepsTheSoonerDeadline() {
        val j = WalkEngine.start(app, null, 20, false, away, now = t0)
        g.settings.update { it.copy(checkSeconds = 120) }
        WalkEngine.startCheck(app, Reason.TIME_UP, t0)
        WalkEngine.panic(app, t0 + 100)
        assertEquals(t0 + 10_100, WalkEngine.current()!!.checkEndsAt)
        g.journeys.edit(j.id) { it.copy(checkEndsAt = t0 + 5_000) }
        WalkEngine.panic(app, t0 + 2_000)
        assertEquals(t0 + 5_000, WalkEngine.current()!!.checkEndsAt)
    }

    @Test fun headlinesMatchWhatHappened() {
        WalkEngine.startAlert(app, Reason.MANUAL, t0)
        fun s(sms: Boolean = true, calls: Boolean = true) = AlertStatus.of(
            WalkEngine.current()!!, g.contacts.all, g.outbox.all, smsAllowed = sms, callsOn = calls, callsAllowed = true, now = t0 + min,
        )
        assertEquals("Alerting your contacts…", s().headline)
        assertFalse(s().detail.contains("ringing"))
        WalkEngine.tick(app, t0 + 21_000)
        val (a, b) = texts(WalkEngine.current()!!.id, SmsKind.ALERT)
        fun set(id: String, st: SmsState) = g.outbox.edit(id) { it.copy(state = st, attempts = 1) }
        set(a.id, SmsState.NO_PERMISSION); set(b.id, SmsState.NO_PERMISSION)
        assertEquals("Your contacts haven't been told", s(sms = false).headline)
        set(a.id, SmsState.FAILED); set(b.id, SmsState.FAILED)
        assertEquals("Your contacts haven't been told yet", s().headline)
        set(a.id, SmsState.SENT)
        assertEquals("1 of 2 contacts alerted", s().headline)
        set(b.id, SmsState.DELIVERED)
        assertEquals("Your contacts have been alerted", s().headline)
        WalkEngine.callPlaced(WalkEngine.current()!!.id, sam().id, true)
        assertTrue(s().detail.contains("ringing"))
        // Afterwards, the all-clear is only claimed once it has gone.
        val told = AlertStatus.reached(WalkEngine.current()!!, g.outbox.all)
        val id = WalkEngine.current()!!.id
        WalkEngine.cancelAlert(app, t0 + 2 * min)
        fun done() = AlertStatus.afterCancel(told, "walk-$id", SmsKind.ALL_CLEAR, g.outbox.all, t0 + 2 * min)
        texts(id, SmsKind.ALL_CLEAR).forEach { set(it.id, SmsState.FAILED) }
        assertTrue(done().contains("hasn't gone"))
        texts(id, SmsKind.ALL_CLEAR).forEach { set(it.id, SmsState.SENT) }
        assertEquals("Your contacts have been told you're OK.", done())
        g.contacts.all.forEach { g.contacts.remove(it.id) }
        WalkEngine.startAlert(app, Reason.MANUAL, t0 + 3 * min)
        assertEquals("There's no one to alert", s().headline)
    }

    @Test fun lettingGoInHoldModeIsSavedWithTheWalk() {
        val j = WalkEngine.start(app, null, 60, false, away, now = t0)
        WalkEngine.setHoldMode(app, true, t0)
        WalkEngine.holdReleased(app, t0 + 1_000)
        assertEquals(t0 + 11_000, WalkEngine.nextEventAt(t0 + 1_000))
        // A second release, or the screen being rebuilt, doesn't move the deadline.
        WalkEngine.holdReleased(app, t0 + 4_000)
        assertEquals(t0 + 11_000, WalkEngine.current()!!.holdEndsAt)
        WalkEngine.tick(app, t0 + 10_900)
        assertEquals(Phase.WALKING, WalkEngine.current()!!.phase)
        WalkEngine.tick(app, t0 + 11_000)
        assertEquals(Phase.ALERTING, WalkEngine.current()!!.phase)
        assertEquals(Reason.HOLD_RELEASED, WalkEngine.current()!!.reason)
        WalkEngine.tick(app, t0 + 12_000)
        assertEquals(2, texts(j.id, SmsKind.ALERT).size)
    }

    @Test fun afterTheDangerPinTheWalkCarriesOnShowing() {
        val j = WalkEngine.start(app, null, 60, true, away, now = t0)
        WalkEngine.startCheck(app, Reason.STOPPED, t0 + 5 * min)
        val real = WalkEngine.outcomeFor(WalkEngine.current()!!)
        assertEquals(real, WalkEngine.duress(app, t0 + 5 * min + 1_000))
        val shown = WalkEngine.current()!!
        assertEquals(j.id, shown.id)
        assertEquals(Phase.WALKING, shown.phase)
        assertEquals(j.dueAt, shown.dueAt)
        WalkEngine.extend(app, 10, t0 + 5 * min + 2_000)
        assertEquals(j.dueAt + 10 * min, WalkEngine.current()!!.dueAt)
        WalkEngine.endSafely(app, EndReason.ENDED_BY_USER, t0 + 6 * min)
        assertEquals(0, texts(j.id, SmsKind.HOME_SAFE).size)
        val h = WalkEngine.hidden()!!
        WalkEngine.tick(app, t0 + 11 * min)
        assertEquals(2, texts(h.id, SmsKind.UPDATE).size)
        // History lists the walk once.
        assertEquals(1, g.journeys.flow.value.history.count { it.startedAt == t0 && !it.shadow })
    }

    @Test fun restartingSaysNothingAboutAHiddenAlert() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val nm = app.getSystemService(android.app.NotificationManager::class.java)
        nm.cancelAll()
        WalkEngine.start(app, null, 60, false, away)
        WalkEngine.duress(app)
        uk.jj.imsafe.walk.WalkBootReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(shadowOf(nm).allNotifications.none { it.extras.getCharSequence("android.title") == "Your walk is still on" })
        WalkEngine.start(app, null, 60, false, away)
        uk.jj.imsafe.walk.WalkBootReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(shadowOf(nm).allNotifications.any { it.extras.getCharSequence("android.title") == "Your walk is still on" })
    }

    @Test @Config(sdk = [30]) fun watchingACallWorksOnAndroid11OffTheMainThread() {
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_PHONE_STATE)
        var failure: Throwable? = null
        val t = Thread {
            try {
                kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(1_000) { uk.jj.imsafe.walk.Caller.waitForCallToEnd(app) } }
            } catch (e: Throwable) {
                failure = e
            }
        }
        t.start(); t.join(10_000)
        assertNull(failure)
    }

    @Test fun thePinsCanNeverMatch() = kotlinx.coroutines.runBlocking {
        assertTrue(g.setPin("1234"))
        assertFalse(g.setDangerPin("1234"))
        assertTrue(g.setDangerPin("9999"))
        assertFalse(g.setPin("9999"))
        assertEquals(PinResult.OK, PinCheck.verify("1234"))
        assertEquals(PinResult.DURESS, PinCheck.verify("9999"))
        // A clash saved by an earlier version is found the first time it's used.
        g.pin.set("9999")
        assertEquals(PinResult.OK, PinCheck.verify("9999"))
        assertFalse(g.duressPin.isSet)
        assertTrue(g.settings.value.dangerPinClash)
    }

    private fun photo(name: String = "a.jpg") = File(g.photosDir, name).apply { writeBytes(byteArrayOf(1, 2, 3)) }

    private fun share(id: String, vararg to: uk.jj.imsafe.data.Contact, state: LinkState = LinkState.WAITING) = Share(
        id = id, kind = ShareKind.PHOTO, createdAt = t0, photoPath = photo("$id.jpg").absolutePath, linkState = state,
        recipients = to.map { it.id }, recipientNumbers = to.associate { it.id to it.number }, linkRequestedAt = t0, account = "me@example.com",
    )

    private fun links(id: String) = g.outbox.forShare(id).filter { it.kind == SmsKind.PHOTO_LINK }

    @Test fun aPracticePhotoIsNeverUploadedOrTexted() {
        g.settings.update { it.copy(testModeUntil = System.currentTimeMillis() + 60 * min, driveConnected = true) }
        val id = uk.jj.imsafe.capture.ShareCoordinator.send(app, ShareKind.PHOTO, photo(), kotlinx.coroutines.CompletableDeferred(away))
        waitFor { links(id).size == 2 }
        val s = g.shares.get(id)!!
        assertTrue(s.test)
        assertEquals(LinkState.TEST, s.linkState)
        g.settings.update { it.copy(testModeUntil = 0) }
        DriveUploadWorker.resumeWaiting(app)
        assertEquals(LinkState.TEST, g.shares.get(id)!!.linkState)
        assertTrue(androidx.work.WorkManager.getInstance(app).getWorkInfosForUniqueWork("drive-$id").get().isEmpty())
        assertTrue(g.outbox.forShare(id).all { it.state == SmsState.TEST })
    }

    @Test fun aLateLinkOnlyGoesToPeopleWhoShouldStillGetIt() {
        val (s, m) = g.contacts.all
        g.shares.put(share("s1", s, m))
        g.contacts.markDeclined(s.id, t0)
        DriveUploadWorker.sendLinks(app, "s1", "https://x")
        assertEquals(listOf(m.id), links("s1").map { it.contactId })
        g.shares.put(share("s2", s, m))
        g.contacts.markAccepted(s.id, AcceptedBy.MANUAL, t0)
        g.contacts.update(g.contacts.get(s.id)!!.copy(number = "+447911999999"))
        g.contacts.update(g.contacts.get(m.id)!!.copy(getsPhotoAndTaxi = false))
        DriveUploadWorker.sendLinks(app, "s2", "https://x")
        assertTrue(links("s2").isEmpty())
    }

    @Test fun anInterruptedLinkIsFinishedForEveryone() {
        val (s, m) = g.contacts.all
        g.shares.put(share("s3", s, m, state = LinkState.SENT))
        g.outbox.put(SmsSender.newMessage(s.number, s.name, s.id, "link", SmsKind.PHOTO_LINK, "s3", t0).copy(state = SmsState.SENT))
        DriveUploadWorker.sendLinks(app, "s3", "https://x")
        assertEquals(setOf(s.id, m.id), links("s3").mapNotNull { it.contactId }.toSet())
        assertEquals(2, links("s3").size)
        val mum = links("s3").first { it.contactId == m.id }
        g.outbox.edit(mum.id) { it.copy(state = SmsState.FAILED, attempts = 10) }
        assertEquals("Link sent to 1 of 2" to Tone.WARN, ShareStatus.link(g.shares.get("s3")!!, g.outbox.all, t0))
        g.outbox.edit(mum.id) { it.copy(state = SmsState.DELIVERED) }
        assertEquals("Link sent" to Tone.GOOD, ShareStatus.link(g.shares.get("s3")!!, g.outbox.all, t0))
    }

    @Test fun onlyAPlainAnswerCounts() {
        listOf("No problem", "OK, but I can't", "Sure, see you at five", "ok", "Yes but who is this", "No, I meant tomorrow", "stop by later")
            .forEach { assertEquals(it, ReplyMeaning.UNCLEAR, Replies.meaning(it)) }
        assertEquals(ReplyMeaning.YES, Replies.meaning("YES"))
        assertEquals(ReplyMeaning.NO, Replies.meaning("No, sorry"))
    }

    @Test fun wordingAlwaysSaysSomethingUseful() {
        assertNotNull(Wording.problem(SmsKind.ALERT, "{link}"))
        assertNotNull(Wording.problem(SmsKind.ALERT, "{battery} {plate}"))
        assertNotNull(Wording.problem(SmsKind.ALERT, "Help me please"))
        assertNotNull(Wording.problem(SmsKind.PHOTO_LINK, "Here's my photo"))
        assertNull(Wording.problem(SmsKind.ALERT, "Help me! {location}"))
        assertEquals(listOf("link"), Wording.unused(SmsKind.ALERT, "Help {link} {location}").map { it.key })
        val w = uk.jj.imsafe.data.MessageWording()
        listOf(
            SmsKind.PHOTO to w.photo, SmsKind.TAXI to w.taxi, SmsKind.PHOTO_LINK to w.photoLink, SmsKind.INVITE to w.invite, SmsKind.SET_OFF to w.setOff,
            SmsKind.HOME_SAFE to w.homeSafe, SmsKind.ALERT to w.alert, SmsKind.UPDATE to w.update, SmsKind.ALL_CLEAR to w.allClear,
            SmsKind.DURESS to w.duress, SmsKind.BATTERY to w.battery,
        ).forEach { (k, t) ->
            assertNull("$k", Wording.problem(k, t))
            assertTrue("$k", Wording.unused(k, t).isEmpty())
            assertEquals(t, Wording.safe(k, t))
        }
        // Wording saved by an earlier version is put right as it's sent.
        g.settings.update { it.copy(wording = w.copy(alert = "{link}")) }
        WalkEngine.start(app, null, 30, false, away, now = t0)
        WalkEngine.startAlert(app, Reason.MANUAL, t0 + 1_000)
        val body = texts(WalkEngine.current()!!.id, SmsKind.ALERT)[0].body
        assertTrue(body, body.contains("ImSafe ALERT") && body.contains("maps.google.com"))
    }

    @Test fun aMessageWithoutALocationNeverClaimsOne() {
        val s = share("s4", sam(), state = LinkState.NOT_USED)
        val main = SmsSender.newMessage(sam().number, "Sam", sam().id, "x", SmsKind.PHOTO, "s4").copy(state = SmsState.DELIVERED)
        assertFalse(ShareStatus.locationReached(s, listOf(main)))
        val follow = main.copy(id = "f", kind = SmsKind.LOCATION_FOLLOW_UP, state = SmsState.FAILED)
        assertFalse(ShareStatus.locationReached(s.copy(latitude = 1.0, longitude = 1.0), listOf(main, follow)))
        assertTrue(ShareStatus.locationReached(s.copy(latitude = 1.0, longitude = 1.0), listOf(main, follow.copy(state = SmsState.SENT))))
        assertTrue(ShareStatus.locationReached(s.copy(locationInText = true), listOf(main)))
        assertEquals(12, ShareStatus.oldMinutes(s.copy(fixTime = t0 - 12 * min)))
    }

    @Test fun disconnectingDriveStopsWaitingPhotos() {
        g.settings.update { it.copy(driveConnected = true, driveEmail = "me@example.com") }
        g.shares.put(share("s5", sam()))
        assertNull(DriveUploadWorker.stopReason(g.shares.get("s5")!!))
        g.settings.update { it.copy(driveEmail = "other@example.com") }
        assertNotNull(DriveUploadWorker.stopReason(g.shares.get("s5")!!))
        g.settings.update { it.copy(driveEmail = "me@example.com", drivePhotoLinks = false) }
        assertNotNull(DriveUploadWorker.stopReason(g.shares.get("s5")!!))
        g.settings.update { it.copy(driveConnected = false, drivePhotoLinks = true) }
        assertNotNull(DriveUploadWorker.stopReason(g.shares.get("s5")!!))
        DriveUploadWorker.cancelAll(app, "Stopped")
        g.settings.update { it.copy(driveConnected = true, driveEmail = "other@example.com") }
        DriveUploadWorker.resumeWaiting(app)
        assertEquals(LinkState.CANCELLED, g.shares.get("s5")!!.linkState)
    }

    @Test fun answeringAnEarlyCheckNeverTakesTimeOff() {
        val j = WalkEngine.start(app, null, 60, false, away, now = t0)
        WalkEngine.startCheck(app, Reason.STOPPED, t0 + 5 * min)
        WalkEngine.passCheck(app, t0 + 5 * min + 5_000)
        assertEquals(j.dueAt, WalkEngine.current()!!.dueAt)
        WalkEngine.extend(app, 10, t0 + 5 * min + 6_000)
        assertEquals(j.dueAt + 10 * min, WalkEngine.current()!!.dueAt)
    }

    @Test fun waitingForALocationNeverSetsAnAlarmInThePast() {
        WalkEngine.startAlert(app, Reason.MANUAL, t0)
        val id = WalkEngine.current()!!.id
        for (s in 1..19) assertTrue(WalkEngine.tick(app, t0 + s * 1_000L)!! > t0 + s * 1_000L)
        assertEquals(0, texts(id, SmsKind.ALERT).size)
        // It goes the moment a location turns up.
        WalkEngine.onFix(app, Fix(53.48, -2.24, 9f, t0 + 19_500), 70, now = t0 + 19_500)
        assertEquals(2, texts(id, SmsKind.ALERT).size)
    }

    @Test fun aLongOutageKeepsTheAlertAndTheNewestLocation() {
        val j = WalkEngine.start(app, null, 30, false, away, now = t0)
        val s = sam()
        val alert = SmsSender.newMessage(s.number, s.name, s.id, "alert", SmsKind.ALERT, "walk-" + j.id, t0)
        g.outbox.put(alert)
        for (i in 1..320) g.outbox.put(SmsSender.newMessage(s.number, s.name, s.id, "at $i", SmsKind.UPDATE, "walk-" + j.id, t0 + i).copy(state = SmsState.FAILED))
        for (i in 1..320) g.outbox.put(SmsSender.newMessage(s.number, s.name, s.id, "p$i", SmsKind.PHOTO, "p", t0 + i).copy(state = SmsState.QUEUED))
        assertNotNull(g.outbox.get(alert.id))
        assertEquals(listOf("at 320"), texts(j.id, SmsKind.UPDATE).map { it.body })
        assertEquals(320, g.outbox.all.count { it.shareId == "p" })
    }

    @Test fun aPromisedLocationFollowsOnce() {
        val j = WalkEngine.start(app, null, 30, true, null, now = t0)
        assertTrue(texts(j.id, SmsKind.SET_OFF)[0].body.contains("Location not found yet"))
        WalkEngine.onFix(app, Fix(53.48, -2.24, 9f, t0 + 1_000), 70, now = t0 + 1_000)
        WalkEngine.onFix(app, Fix(53.481, -2.24, 9f, t0 + 6_000), 70, now = t0 + 6_000)
        val f = texts(j.id, SmsKind.LOCATION_FOLLOW_UP)
        assertEquals(2, f.size)
        assertTrue(f[0].body.contains("53.48000"))
    }

    @Test fun lostLocationsAndAFlatBatteryAreNoticedAnyway() {
        g.settings.update { it.copy(stoppedCheck = true, stoppedMinutes = 5) }
        val j = WalkEngine.start(app, null, 60, false, away, now = t0)
        WalkEngine.tick(app, t0 + 4 * min)
        assertEquals(Phase.WALKING, WalkEngine.current()!!.phase)
        WalkEngine.tick(app, t0 + 10 * min)
        assertEquals(Reason.LOST_LOCATION, WalkEngine.current()!!.reason)
        WalkEngine.passCheck(app, t0 + 10 * min + 1_000)
        // Asked once, not every five minutes, until a location comes back.
        WalkEngine.tick(app, t0 + 20 * min)
        assertEquals(Phase.WALKING, WalkEngine.current()!!.phase)
        assertEquals(t0 + 60 * min, WalkEngine.current()!!.dueAt)
        WalkEngine.onBattery(app, 11, t0 + 21 * min)
        assertEquals(0, texts(j.id, SmsKind.BATTERY).size)
        WalkEngine.onBattery(app, 9, t0 + 22 * min)
        WalkEngine.onBattery(app, 8, t0 + 23 * min)
        assertEquals(2, texts(j.id, SmsKind.BATTERY).size)
    }

    @Test fun photosStillToSendAreNeverForgotten() {
        for (i in 1..101) g.shares.put(share("w$i", sam()).copy(createdAt = t0 + i, photoPath = "/nowhere/$i"))
        assertEquals(101, g.shares.all.count { it.id.startsWith("w") })
        val lost = photo("lost.jpg").apply { setLastModified(t0 - 60 * min) }
        g.shares.recoverOrphans(g.photosDir, t0)
        assertTrue(g.shares.all.any { it.photoPath == lost.absolutePath && it.recovered })
        val n = g.shares.all.size
        g.shares.recoverOrphans(g.photosDir, t0)
        assertEquals(n, g.shares.all.size)
    }

    @Test fun anOldPhotoIsSentAsANewOne() {
        g.settings.update { it.copy(driveConnected = true, driveEmail = "me@example.com") }
        val s = share("s6", sam()).copy(createdAt = t0 - 25 * 60 * min, linkRequestedAt = t0 - 25 * 60 * min, linkState = LinkState.FAILED)
        assertTrue(DriveUploadWorker.needsFreshSend(s, t0))
        assertFalse(DriveUploadWorker.needsFreshSend(s.copy(linkRequestedAt = t0 - 23 * 60 * min), t0))
        g.shares.put(s)
        DriveUploadWorker.sendAgain(app, "s6", fresh = true)
        val after = g.shares.get("s6")!!
        assertEquals(LinkState.WAITING, after.linkState)
        assertEquals(2, after.recipients.size)
        assertFalse(DriveUploadWorker.needsFreshSend(after))
    }

    @Test fun approximateLocationIsTheSameEverywhere() {
        val sh = shadowOf(app)
        sh.denyPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
        assertEquals(LocationAccess.DENIED, Locator.access(app))
        assertTrue(Permissions.missingRequired(app).any { it.name == "LOCATION" })
        sh.grantPermissions(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        assertEquals(LocationAccess.APPROXIMATE, Locator.access(app))
        assertTrue(Permissions.missingRequired(app).none { it.name == "LOCATION" })
        val problems = uk.jj.imsafe.ui.screens.findProblems(app, g.settings.value, g.contacts.all, g.outbox.flow.value)
        assertTrue(problems.any { it.key == "approx" })
        assertTrue(problems.none { it.key == "loc" })
    }

    @Test fun retriesAreOnlyPromisedWhenTheyllHappen() {
        fun m(st: SmsState, attempts: Int, age: Long = min) = OutgoingSms(
            id = "x$st$attempts$age", contactName = "Sam", number = "+447911123456", body = "b", kind = SmsKind.PHOTO, state = st, attempts = attempts,
            createdAt = t0 - age, updatedAt = t0 - age, lastError = "The network didn't accept the text",
        )
        assertEquals(SmsOutlook.RETRYING, SmsSender.outlook(m(SmsState.FAILED, 9), t0))
        assertEquals(SmsOutlook.GAVE_UP, SmsSender.outlook(m(SmsState.FAILED, 10), t0))
        assertEquals(SmsOutlook.GAVE_UP, SmsSender.outlook(m(SmsState.FAILED, 1, 25 * 60 * min), t0))
        assertEquals(SmsOutlook.NEEDS_PERMISSION, SmsSender.outlook(m(SmsState.NO_PERMISSION, 0), t0))
        fun keys(x: OutgoingSms) = uk.jj.imsafe.ui.screens.findProblems(app, g.settings.value, g.contacts.all, uk.jj.imsafe.data.Outbox(listOf(x))).map { it.key }
        assertTrue("stuck" in keys(m(SmsState.FAILED, 9)))
        assertTrue("gaveup" in keys(m(SmsState.FAILED, 10)) && "stuck" !in keys(m(SmsState.FAILED, 10)))
        assertTrue(SmsSender.canTryAgain(m(SmsState.FAILED, 10), t0))
        assertFalse(SmsSender.canTryAgain(m(SmsState.FAILED, 10, 25 * 60 * min), t0))
    }

    @Test fun aDamagedFileIsKeptAndReported() {
        val dir = File(app.cacheDir, "dmg").apply { deleteRecursively(); mkdirs() }
        val f = File(dir, "contacts.json")
        var told = 0
        fun open() = JsonStore(f, ContactList.serializer(), { told++ }) { ContactList() }
        // First launch isn't damage.
        assertTrue(open().value.contacts.isEmpty())
        assertEquals(0, told)
        val bad = """{"contacts":[{"id":"1","name":"Sam","number":"+447911123456"},{"id":"2","name":5,"status":"WAT"}]}"""
        f.writeText(bad)
        val s = open()
        assertEquals(1, told)
        assertEquals(listOf("Sam"), s.value.contacts.map { it.name })
        assertEquals(bad, dir.listFiles()!!.first { ".damaged-" in it.name }.readText())
        // Read again, it's fine, and there's still just the one copy.
        assertEquals(1, open().value.contacts.size)
        assertEquals(1, told)
        f.writeText("garbage")
        assertTrue(open().value.contacts.isEmpty())
        assertEquals(2, told)
        assertTrue(dir.listFiles()!!.any { it.readText() == "garbage" })
    }

    private fun waitFor(ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!ok() && System.currentTimeMillis() < end) Thread.sleep(50)
        assertTrue(ok())
    }

    // Statuses used above stay meaningful.
    @Test fun aWaitingContactStillGetsAlerts() {
        g.contacts.markInvited(sam().id, t0)
        assertEquals(ContactStatus.WAITING, sam().status)
        assertNull(SmsSender.noLongerWanted(SmsSender.newMessage(sam().number, "Sam", sam().id, "x", SmsKind.ALERT)))
    }
}
