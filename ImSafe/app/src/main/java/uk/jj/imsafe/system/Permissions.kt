// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.system

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import uk.jj.imsafe.location.Locator

enum class Need(
    val permission: String,
    val title: String,
    val why: String,
    val required: Boolean,
) {
    LOCATION(
        Manifest.permission.ACCESS_FINE_LOCATION,
        "Your location",
        "So your messages can say exactly where you are. Used when you send something and during a walk.",
        true,
    ),
    CAMERA(
        Manifest.permission.CAMERA,
        "Camera",
        "So one press opens the camera for a photo or a taxi's number plate.",
        true,
    ),
    SEND_SMS(
        Manifest.permission.SEND_SMS,
        "Send texts",
        "So ImSafe can text your contacts by itself, without you pressing send. Texts go from your own number at your normal rate.",
        true,
    ),
    RECEIVE_SMS(
        Manifest.permission.RECEIVE_SMS,
        "Read replies",
        "So a contact's YES reply is picked up and they're marked as accepted. ImSafe ignores every other text. Optional - you can tick contacts yourself instead.",
        false,
    ),
    CALLS(
        Manifest.permission.CALL_PHONE,
        "Make calls",
        "So during an alert ImSafe can ring your contacts in turn, with the speaker on. Calls go from your own number.",
        true,
    ),
    PHONE_STATE(
        Manifest.permission.READ_PHONE_STATE,
        "Know when a call ends",
        "So ImSafe waits for each alert call to finish before ringing the next contact. Optional - without it, it waits 75 seconds.",
        false,
    ),
    NOTIFICATIONS(
        "android.permission.POST_NOTIFICATIONS",
        "Notifications",
        "So ImSafe can show \"Are you OK?\" checks, and tell you when a contact accepts or something couldn't be sent.",
        true,
    );

    fun granted(context: Context): Boolean {
        if (this == NOTIFICATIONS && Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    /** Text permissions for apps installed outside the Play Store are locked until the user allows restricted settings. */
    val canBeRestricted: Boolean get() = (this == SEND_SMS || this == RECEIVE_SMS) && Build.VERSION.SDK_INT >= 33
}

object Permissions {
    fun appDetailsIntent(context: Context) = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun allRequiredGranted(context: Context) = missingRequired(context).isEmpty()

    /** Required permissions that are off. Approximate location is allowed, just limited, so it isn't missing. */
    fun missingRequired(context: Context) = Need.entries.filter {
        it.required && !(if (it == Need.LOCATION) Locator.hasPermission(context) else it.granted(context))
    }
}
