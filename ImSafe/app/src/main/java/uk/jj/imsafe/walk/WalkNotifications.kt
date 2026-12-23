// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.walk

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import uk.jj.imsafe.MainActivity
import uk.jj.imsafe.R
import uk.jj.imsafe.data.Journey
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.system.Need

object WalkNotifications {
    const val CH_WALK = "walk"
    const val CH_CHECK = "check"
    const val CH_QUIET = "quiet"
    const val ID_SERVICE = 5001
    private const val ID_RESTART = 5002
    private const val ID_ENDED = 5003
    private const val ID_EXPIRED = 5004

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_WALK, "Walk me home", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shows while a walk is running"
                    setShowBadge(false)
                },
                NotificationChannel(CH_CHECK, "Are you OK? checks and alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Fills the screen when ImSafe needs to know you're OK"
                    // The alarm sound is played by ImSafe itself, so it can't be silenced by the channel.
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                },
                NotificationChannel(CH_QUIET, "Background", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "Kept quiet on purpose"
                    setShowBadge(false)
                    setSound(null, null)
                },
            ),
        )
    }

    private fun open(context: Context, code: Int, cls: Class<*>, route: String? = null): PendingIntent {
        val i = Intent(context, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (route != null) i.putExtra(MainActivity.EXTRA_ROUTE, route)
        return PendingIntent.getActivity(context, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    const val ID_URGENT = 5010

    /**
     * A separate, loud notification for a check or an alert. Posting it fresh is what makes
     * Android open the full-screen check over the lock screen. Null when nothing is urgent.
     */
    fun urgent(context: Context, j: Journey, update: Boolean = false): Notification? {
        return when (j.phase) {
            Phase.CHECKING -> NotificationCompat.Builder(context, CH_CHECK)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Are you OK?")
                .setContentText("Enter your PIN or your contacts will be alerted.")
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setOngoing(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(open(context, 11, EmergencyActivity::class.java))
                .setFullScreenIntent(open(context, 12, EmergencyActivity::class.java), true)
                .build()
            Phase.ALERTING -> NotificationCompat.Builder(context, CH_CHECK)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(AlertStatus.now(context, j).short)
                .setContentText("Tap to see who's been told, or to cancel with your PIN.")
                .setOnlyAlertOnce(update)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setOngoing(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(open(context, 13, EmergencyActivity::class.java))
                // New words on a notification that's already showing must not open the screen again.
                .apply { if (!update) setFullScreenIntent(open(context, 18, EmergencyActivity::class.java), true) }
                .build()
            else -> null
        }
    }

    /** The notification the service shows for as long as it runs, matching what the walk is doing. */
    fun forJourney(context: Context, j: Journey): Notification {
        val due = Templates.clock(j.dueAt)
        return when (j.phase) {
            Phase.CHECKING, Phase.ALERTING -> NotificationCompat.Builder(context, CH_WALK)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(if (j.phase == Phase.CHECKING) "Are you OK?" else AlertStatus.now(context, j).short)
                .setContentText("Tap to open ImSafe.")
                .setOngoing(true)
                .setSilent(true)
                .setContentIntent(open(context, 19, EmergencyActivity::class.java))
                .build()
            // Danger PIN: nothing on screen should give it away.
            Phase.DURESS -> NotificationCompat.Builder(context, CH_QUIET)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("ImSafe")
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setOngoing(true)
                .setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .build()
            else -> if (j.kind == uk.jj.imsafe.data.JourneyKind.LONE_WORK) NotificationCompat.Builder(context, CH_WALK)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Lone working")
                .setContentText("Next check-in by $due. Your contacts are alerted if you miss it.")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(open(context, 20, MainActivity::class.java, "shift"))
                .addAction(0, "Check in now", PendingIntent.getBroadcast(
                    context, 21,
                    WalkActionReceiver.intent(context, WalkActionReceiver.ACTION_CHECK_IN, j.id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ))
                .build()
            else NotificationCompat.Builder(context, CH_WALK)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(if (j.destination != null) "Walking to ${j.destination.name}" else "Walk me home is on")
                .setContentText("Due by $due. Contacts are alerted if you don't check in.")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(open(context, 14, MainActivity::class.java, "walk"))
                .addAction(0, "Add 10 min", PendingIntent.getBroadcast(
                    context, 15,
                    WalkActionReceiver.intent(context, WalkActionReceiver.ACTION_ADD_TEN, j.id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ))
                .build()
        }
    }

    @SuppressLint("MissingPermission")
    fun restarted(context: Context) {
        if (!Need.NOTIFICATIONS.granted(context)) return
        val n = NotificationCompat.Builder(context, CH_CHECK)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Your walk is still on")
            .setContentText("Your phone restarted. Open ImSafe so it can keep finding your location.")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open(context, 16, MainActivity::class.java, "walk"))
            .build()
        NotificationManagerCompat.from(context).notify(ID_RESTART, n)
    }

    @SuppressLint("MissingPermission")
    private fun simple(context: Context, id: Int, title: String, text: String, target: PendingIntent) {
        if (!Need.NOTIFICATIONS.granted(context)) return
        val n = NotificationCompat.Builder(context, CH_CHECK)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(target)
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }

    fun alertExpired(context: Context) = simple(
        context, ID_EXPIRED, "Your alert has stopped repeating",
        "Alerts stop after ${WalkEngine.ALERT_MAX_HOURS} hours. Open ImSafe to start a new one, or to tell your contacts you're OK.",
        open(context, 22, EmergencyActivity::class.java),
    )

    fun practiceOver(context: Context) = simple(
        context, ID_ENDED, "Practice finished",
        "Test mode has ended, so your practice has too. ImSafe isn't watching over you now. Start again if you need it.",
        open(context, 23, MainActivity::class.java),
    )

    @SuppressLint("MissingPermission")
    fun arrived(context: Context) {
        if (!Need.NOTIFICATIONS.granted(context)) return
        val n = NotificationCompat.Builder(context, CH_WALK)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("You're there")
            .setContentText("Your walk has ended. Glad you got there safely.")
            .setAutoCancel(true)
            .setContentIntent(open(context, 17, MainActivity::class.java))
            .build()
        NotificationManagerCompat.from(context).notify(ID_ENDED, n)
    }
}
