// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.tools

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.edit
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.R
import uk.jj.imsafe.system.Need

/**
 * A pretend incoming call, to give you a reason to leave. It rings like a normal call, from the
 * name you choose, after the delay you choose. Nobody is really called.
 */
object FakeCall {
    const val CHANNEL = "fakecall"
    const val ID = 5030
    private const val REQUEST = 4300
    private const val PREFS = "fakecall"

    fun createChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(CHANNEL, "Fake calls", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "The pretend incoming call"
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 1000, 1000)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
    }

    private fun alarmIntent(context: Context) = PendingIntent.getBroadcast(
        context, REQUEST, Intent(context, FakeCallReceiver::class.java).setAction(ACTION_RING),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Rings after [delaySeconds] (the saved choice if not given). Returns when it will ring. */
    fun schedule(context: Context, delaySeconds: Int = ImSafeApp.graph.settings.value.fakeCallDelaySeconds): Long {
        val at = System.currentTimeMillis() + delaySeconds.coerceIn(1, 3600) * 1000L
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = alarmIntent(context)
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putLong("at", at) }
        return at
    }

    /** For the widget and tile: schedules, then says briefly when it'll ring. */
    fun scheduleFromShortcut(context: Context) {
        val secs = ImSafeApp.graph.settings.value.fakeCallDelaySeconds
        schedule(context, secs)
        val text = if (secs < 60) "Fake call in $secs seconds" else "Fake call in ${secs / 60} min"
        try {
            android.widget.Toast.makeText(context.applicationContext, text, android.widget.Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
        }
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(context))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { remove("at") }
    }

    /** When a scheduled fake call will ring, or null if none is waiting. */
    fun scheduledAt(context: Context): Long? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("at", 0L).takeIf { it > System.currentTimeMillis() }

    @SuppressLint("MissingPermission")
    fun ring(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { remove("at") }
        val name = ImSafeApp.graph.settings.value.fakeCallerName.ifBlank { "Mum" }
        val screen = PendingIntent.getActivity(
            context, REQUEST + 1,
            Intent(context, FakeCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val answer = PendingIntent.getActivity(
            context, REQUEST + 2,
            Intent(context, FakeCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(FakeCallActivity.EXTRA_ANSWER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val decline = PendingIntent.getBroadcast(
            context, REQUEST + 3, Intent(context, FakeCallReceiver::class.java).setAction(ACTION_DECLINE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (!Need.NOTIFICATIONS.granted(context)) {
            // No notifications allowed: the screen can only open if the app is in front.
            try {
                screen.send()
            } catch (_: Exception) {
            }
            return
        }
        val caller = Person.Builder().setName(name).setImportant(true).build()
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(name)
            .setContentText("Incoming call")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(true)
            .setTimeoutAfter(45_000)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(caller, decline, answer))
            .build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        try {
            NotificationManagerCompat.from(context).notify(ID, n)
        } catch (_: Exception) {
        }
    }

    fun stopRinging(context: Context) = NotificationManagerCompat.from(context).cancel(ID)

    const val ACTION_RING = "uk.jj.imsafe.action.FAKE_CALL_RING"
    const val ACTION_DECLINE = "uk.jj.imsafe.action.FAKE_CALL_DECLINE"
}

class FakeCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            FakeCall.ACTION_RING -> FakeCall.ring(context)
            FakeCall.ACTION_DECLINE -> FakeCall.stopRinging(context)
        }
    }
}
