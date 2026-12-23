// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.system

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.MainActivity
import uk.jj.imsafe.R

object Notify {
    const val ID_DRIVE = 2001
    const val ID_SMS_PROBLEM = 2002
    private const val ID_CONTACT_BASE = 3000

    private fun openApp(context: Context, route: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (route != null) intent.putExtra(MainActivity.EXTRA_ROUTE, route)
        return PendingIntent.getActivity(
            context, route?.hashCode() ?: 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    @SuppressLint("MissingPermission")
    private fun post(context: Context, id: Int, channel: String, title: String, text: String, route: String?) {
        if (!Need.NOTIFICATIONS.granted(context)) return
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(context, route))
            .setPriority(
                if (channel == ImSafeApp.CH_PROBLEMS) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT,
            )
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }

    fun contactAnswered(context: Context, contactId: String, name: String, accepted: Boolean) = post(
        context, ID_CONTACT_BASE + (contactId.hashCode() and 0xfff), ImSafeApp.CH_CONTACTS,
        if (accepted) "$name accepted" else "$name said no",
        if (accepted) "$name will now get your ImSafe messages."
        else "$name replied NO, so they won't get your ImSafe messages. You can remove them or ask again later.",
        "contacts",
    )

    fun contactUnclear(context: Context, contactId: String, name: String) = post(
        context, ID_CONTACT_BASE + (contactId.hashCode() and 0xfff), ImSafeApp.CH_CONTACTS,
        "$name replied, but not a clear yes or no",
        "Check their message. If they're happy to be your contact, tap \"They've agreed\" in Contacts. They still get your messages meanwhile.",
        "contacts",
    )

    fun driveNeedsSignIn(context: Context) = post(
        context, ID_DRIVE, ImSafeApp.CH_PROBLEMS,
        "Photo links paused",
        "Google Drive needs you to sign in again before photo links can be sent. Your texts are still going out.",
        "drive",
    )

    fun smsNeedsPermission(context: Context) = post(
        context, ID_SMS_PROBLEM, ImSafeApp.CH_PROBLEMS,
        "Texts can't be sent",
        "ImSafe isn't allowed to send texts yet. Tap to fix it - your waiting messages will go as soon as it's allowed.",
        "permissions",
    )

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)
}
