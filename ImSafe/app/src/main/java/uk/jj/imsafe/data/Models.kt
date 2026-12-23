// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.data

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeChoice { DARK, LIGHT, SYSTEM }

@Serializable
data class MessageWording(
    val photo: String = Templates.DEFAULT_PHOTO,
    val taxi: String = Templates.DEFAULT_TAXI,
    val photoLink: String = Templates.DEFAULT_PHOTO_LINK,
    val invite: String = Templates.DEFAULT_INVITE,
    val setOff: String = Templates.DEFAULT_SET_OFF,
    val homeSafe: String = Templates.DEFAULT_HOME_SAFE,
    val alert: String = Templates.DEFAULT_ALERT,
    val update: String = Templates.DEFAULT_UPDATE,
    val allClear: String = Templates.DEFAULT_ALL_CLEAR,
    val duress: String = Templates.DEFAULT_DURESS,
    val battery: String = Templates.DEFAULT_BATTERY,
)

@Serializable
enum class WalkSpeed(val metresPerSecond: Double, val label: String) {
    SLOW(1.0, "Slow"), NORMAL(1.3, "Normal"), BRISK(1.55, "Brisk")
}

@Serializable
enum class CheckAlarm { SOUND_AND_VIBRATE, VIBRATE_ONLY }

@Serializable
data class Place(val name: String, val latitude: Double, val longitude: Double)

@Serializable
data class Settings(
    val onboardingDone: Boolean = false,
    val safetyAcknowledged: Boolean = false,
    val userName: String = "",
    val theme: ThemeChoice = ThemeChoice.DARK,
    val openingAnimation: Boolean = true,
    val wording: MessageWording = MessageWording(),
    /** Photo links through Google Drive. On by default; does nothing until Drive is connected. */
    val drivePhotoLinks: Boolean = true,
    /** Read number plates in taxi mode. Off by default. */
    val plateReader: Boolean = false,
    /** Keep the original photo on the phone after it has been uploaded. */
    val keepPhotosOnPhone: Boolean = true,
    val driveConnected: Boolean = false,
    val driveEmail: String? = null,
    val driveFolderId: String? = null,
    /** Set when Google says the user has to sign in again. Shown on Home. */
    val driveNeedsSignIn: Boolean = false,
    val helpSeen: Set<String> = emptySet(),

    // Walk me home
    /** Seconds the "Are you OK?" check lasts before contacts are alerted. */
    val checkSeconds: Int = 60,
    val checkAlarm: CheckAlarm = CheckAlarm.SOUND_AND_VIBRATE,
    /** Minutes between repeat alert texts. */
    val repeatMinutes: Int = 5,
    val callDuringAlert: Boolean = true,
    val speakerOnCalls: Boolean = true,
    val extraMinutes: Int = 10,
    val walkSpeed: WalkSpeed = WalkSpeed.NORMAL,
    val stoppedCheck: Boolean = false,
    val stoppedMinutes: Int = 5,
    val offRouteCheck: Boolean = false,
    val offRouteMetres: Int = 300,
    val batterySend: Boolean = true,
    val fingerprintCancel: Boolean = false,
    val places: List<Place> = emptyList(),

    // Panic triggers (all off by default)
    val shakeTrigger: Boolean = false,
    val powerTrigger: Boolean = false,
    /** Seconds of "Are you OK?" after a panic trigger before contacts are alerted. 0 alerts straight away. */
    val panicCountdown: Int = 10,

    // Siren and fake call
    val sirenTorch: Boolean = true,
    val sirenScreenFlash: Boolean = true,
    val fakeCallerName: String = "Mum",
    val fakeCallDelaySeconds: Int = 10,

    // Advanced: lone working (hidden away from everyday settings)
    val loneWorking: Boolean = false,
    val loneIntervalMinutes: Int = 60,
    val fallDetection: Boolean = false,

    /** Set when an old danger PIN turned out to be the same as the normal PIN and was switched off. */
    val dangerPinClash: Boolean = false,

    /** Test mode runs until this time. Nothing is texted or rung while it's on. */
    val testModeUntil: Long = 0,
    val tileAction: TileAction = TileAction.PHOTO,
) {
    fun testMode(now: Long = System.currentTimeMillis()) = testModeUntil > now
}

/** What tapping the quick settings tile does. */
@Serializable
enum class TileAction(val label: String) {
    PHOTO("Photo + location"), WALK("Walk me home"), FAKE_CALL("Fake call"), SIREN("Siren")
}

@Serializable
enum class ContactStatus { WAITING, ACCEPTED, DECLINED, NOT_INVITED }

@Serializable
enum class AcceptedBy { REPLY, MANUAL }

@Serializable
data class Contact(
    val id: String,
    val name: String,
    /** Always stored in international form, e.g. +447700900123. */
    val number: String,
    val status: ContactStatus = ContactStatus.NOT_INVITED,
    val invitedAt: Long? = null,
    val answeredAt: Long? = null,
    val acceptedBy: AcceptedBy? = null,
    val getsPhotoAndTaxi: Boolean = true,
) {
    val firstName: String get() = name.trim().split(Regex("\\s+")).firstOrNull().orEmpty().ifEmpty { name }
    val initials: String
        get() {
            val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            return when {
                parts.isEmpty() -> "?"
                parts.size == 1 -> parts[0].take(1).uppercase()
                else -> (parts.first().take(1) + parts.last().take(1)).uppercase()
            }
        }
}

@Serializable
data class ContactList(val contacts: List<Contact> = emptyList())

@Serializable
enum class ShareKind { PHOTO, TAXI }

@Serializable
enum class SmsKind { INVITE, PHOTO, TAXI, PHOTO_LINK, LOCATION_FOLLOW_UP, SET_OFF, HOME_SAFE, ALERT, UPDATE, ALL_CLEAR, DURESS, BATTERY }

@Serializable
enum class SmsState { QUEUED, SENDING, SENT, DELIVERED, FAILED, NO_PERMISSION, TEST, CANCELLED }

@Serializable
data class OutgoingSms(
    val id: String,
    val shareId: String? = null,
    val contactId: String? = null,
    val contactName: String,
    val number: String,
    val body: String,
    val kind: SmsKind,
    val state: SmsState = SmsState.QUEUED,
    val parts: Int = 1,
    /** Which parts of a long text the phone and the network have reported on, for the latest attempt. */
    val sentParts: Set<Int> = emptySet(),
    val failedParts: Set<Int> = emptySet(),
    val deliveredParts: Set<Int> = emptySet(),
    val attempts: Int = 0,
    /** Automatic tries stop here. "Try again" allows some more. */
    val attemptLimit: Int = 10,
    /** At least one part has gone at some point, so the contact may have seen it. */
    val everSent: Boolean = false,
    /** No longer true (an alert that was cancelled, an old location): never sent again. */
    val superseded: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val lastError: String? = null,
)

@Serializable
data class Outbox(val messages: List<OutgoingSms> = emptyList())

@Serializable
enum class LinkState { NOT_USED, WAITING, UPLOADING, SENT, NEEDS_SIGN_IN, FAILED, TEST, CANCELLED }

@Serializable
data class Share(
    val id: String,
    val kind: ShareKind,
    val createdAt: Long,
    val photoPath: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMetres: Float? = null,
    val fixTime: Long? = null,
    val plate: String? = null,
    val battery: Int? = null,
    val recipients: List<String> = emptyList(),
    val linkState: LinkState = LinkState.NOT_USED,
    val driveFileId: String? = null,
    val driveLink: String? = null,
    val linkError: String? = null,
    /** Taken while practising: nothing about it is ever really uploaded or sent. */
    val test: Boolean = false,
    /** Each recipient's number when the photo was taken, so a link never goes to a different person. */
    val recipientNumbers: Map<String, String> = emptyMap(),
    /** The Google account that was connected when the photo was taken. */
    val account: String? = null,
    /** When the link was last asked for. Automatic tries stop a day after this. */
    val linkRequestedAt: Long? = null,
    /** The first texts had coordinates in them. */
    val locationInText: Boolean = false,
    /** ImSafe has finished looking for a location for this message. */
    val locationSearchEnded: Boolean = false,
    /** A photo found on the phone without a history entry. */
    val recovered: Boolean = false,
) {
    val linkPending: Boolean get() = linkState == LinkState.WAITING || linkState == LinkState.UPLOADING || linkState == LinkState.NEEDS_SIGN_IN
}

@Serializable
data class ShareLog(val shares: List<Share> = emptyList())

@Serializable
enum class Phase { WALKING, CHECKING, ALERTING, DURESS, ENDED }

@Serializable
enum class Reason { TIME_UP, STOPPED, OFF_ROUTE, HOLD_RELEASED, MANUAL, PANIC, CHECK_IN, FALL, LOST_LOCATION }

@Serializable
enum class JourneyKind { WALK, LONE_WORK, ALERT_ONLY }

@Serializable
enum class EndReason { ARRIVED, ENDED_BY_USER, ALERT_CANCELLED, DURESS, PRACTICE_OVER }

@Serializable
data class SavedFix(val latitude: Double, val longitude: Double, val accuracyMetres: Float?, val time: Long)

@Serializable
data class Journey(
    val id: String,
    val startedAt: Long,
    val kind: JourneyKind = JourneyKind.WALK,
    /** Lone working: minutes between check-ins. */
    val intervalMinutes: Int = 0,
    val checkIns: Int = 0,
    /** Null for a timer-only walk. */
    val destination: Place? = null,
    val dueAt: Long,
    val toldContacts: Boolean = false,
    val phase: Phase = Phase.WALKING,
    val reason: Reason? = null,
    val checkEndsAt: Long? = null,
    val alertStartedAt: Long? = null,
    /** Alert rounds whose texts have gone. */
    val alertRound: Int = 0,
    /** Alert rounds whose phone calls have been started. */
    val callRoundsStarted: Int = 0,
    val nextRoundAt: Long? = null,
    /** When a duress follow-up run stops. */
    val duressUntil: Long? = null,
    val startFix: SavedFix? = null,
    val lastFix: SavedFix? = null,
    val anchorFix: SavedFix? = null,
    val lastMovedAt: Long = startedAt,
    val offRouteStrikes: Int = 0,
    val offRouteQuietUntil: Long = 0,
    val batterySent: Boolean = false,
    val endedAt: Long? = null,
    val endReason: EndReason? = null,
    /** What was on screen when the danger PIN was used, so history can show the same as a real cancel. */
    val duressDuring: Phase? = null,
    /** Started in test mode: it stays a practice to the end, and never sends or rings anything. */
    val test: Boolean = false,
    /** After the danger PIN, a walk that carries on looks normal but never tells contacts all is well. */
    val decoy: Boolean = false,
    /** The hidden side of a walk that still shows. Kept out of History, which lists the walk itself. */
    val shadow: Boolean = false,
    /** Fixes in a row that were clearly at the destination, and when the last one was taken. */
    val arriveFixes: Int = 0,
    val arriveFixAt: Long = 0,
    /** The time had run out when the check was passed, so added time counts from now. */
    val graceOnly: Boolean = false,
    /** Hold mode is on, and when its countdown ends if the user has let go. */
    val holdMode: Boolean = false,
    val holdEndsAt: Long? = null,
    /** The alert reached its time limit and stopped repeating. */
    val alertExpiredAt: Long? = null,
    /** Contacts whose phone was really rung, and calls that wouldn't start. */
    val calledContacts: Set<String> = emptySet(),
    val callFailures: Int = 0,
    /** The setting-off text had no location in it, so one follow-up is owed. */
    val owesLocation: Boolean = false,
    /** Already asked about losing the location; not asked again until it's back. */
    val lostLocationAsked: Boolean = false,
)

/** [hidden] is a danger-PIN alert quietly running. It's separate, so nothing on screen can end it. */
@Serializable
data class JourneyState(val current: Journey? = null, val history: List<Journey> = emptyList(), val hidden: Journey? = null)
