// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.system

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import uk.jj.imsafe.walk.Alarms

/** Phone settings that aren't normal permissions, but matter for walks and alerts. */
enum class Special(val title: String, val why: String) {
    BATTERY(
        "Run in the background",
        "So your phone's battery saver doesn't stop the walk timer. Choose Allow, or set ImSafe's battery to Unrestricted.",
    ),
    FULL_SCREEN(
        "Show checks over the lock screen",
        "So \"Are you OK?\" fills the screen even when your phone is locked.",
    ),
    EXACT_ALARMS(
        "Alarms on time",
        "So checks and alerts happen at exactly the right moment, even if the phone is asleep.",
    );

    fun ok(context: Context): Boolean = when (this) {
        BATTERY -> context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true
        FULL_SCREEN -> Build.VERSION.SDK_INT < 34 ||
            context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true
        EXACT_ALARMS -> Alarms.canBeExact(context)
    }

    @SuppressLint("BatteryLife")
    fun intent(context: Context): Intent {
        val pkg = ("package:" + context.packageName).toUri()
        val i = when (this) {
            BATTERY -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
            FULL_SCREEN -> if (Build.VERSION.SDK_INT >= 34) Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)
            else Permissions.appDetailsIntent(context)
            EXACT_ALARMS -> if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)
            else Permissions.appDetailsIntent(context)
        }
        return i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun open(context: Context) {
        try {
            context.startActivity(intent(context))
        } catch (_: Exception) {
            context.startActivity(Permissions.appDetailsIntent(context))
        }
    }
}
