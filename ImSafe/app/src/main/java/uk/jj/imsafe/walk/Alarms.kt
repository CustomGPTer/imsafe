// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.walk

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import uk.jj.imsafe.MainActivity
import uk.jj.imsafe.data.Phase

/**
 * A wake-up alarm for the next walk event (time up, end of a check, next alert round).
 * It's a backup for the service: if Android ever stops the service, the alarm still fires on time.
 */
object Alarms {
    private const val REQUEST = 4100
    private const val SOONEST_MS = 400L

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST,
        Intent(context, WalkAlarmReceiver::class.java).setAction("uk.jj.imsafe.action.WALK_ALARM"),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun schedule(context: Context, due: Long?) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pending(context)
        // An alarm in the past fires at once, so one that kept being set again would never rest.
        val at = due?.let { maxOf(it, System.currentTimeMillis() + SOONEST_MS) }
        if (at == null) {
            am.cancel(pi)
            return
        }
        val show = PendingIntent.getActivity(
            context, REQUEST + 1, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, "walk"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                // Alarm-clock alarms fire on time even in deep sleep.
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** Fires the walk alarm almost at once, so the receiver can start the service. */
    fun kick(context: Context) = schedule(context, System.currentTimeMillis() + SOONEST_MS)

    fun canBeExact(context: Context): Boolean {
        val am = context.getSystemService(AlarmManager::class.java) ?: return false
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }
}

class WalkAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        try {
            WalkEngine.tick(context)
            Alarms.schedule(context, WalkEngine.nextEventAt())
            JourneyService.sync(context)
        } finally {
            result.finish()
        }
    }
}

/** After a restart, put the walk's alarm back and tell the user to open the app. */
class WalkBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != "android.intent.action.QUICKBOOT_POWERON") return
        uk.jj.imsafe.system.PanicService.sync(context)
        uk.jj.imsafe.widgets.Widgets.updateAll(context)
        if (!WalkEngine.serviceNeeded()) return
        WalkEngine.tick(context)
        Alarms.schedule(context, WalkEngine.nextEventAt())
        JourneyService.sync(context)
        // Only about a walk the user can see. A hidden alert carries on without a word.
        if (WalkEngine.current()?.phase == Phase.WALKING) WalkNotifications.restarted(context)
    }
}
