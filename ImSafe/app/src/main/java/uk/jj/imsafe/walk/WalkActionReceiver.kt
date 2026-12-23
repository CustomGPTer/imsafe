// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.walk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Buttons on the walk notification and the widgets: "Add 10 min", "Check in now" and the fake call. */
class WalkActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            // The button names the walk it was drawn for, so a late tap can't touch a different one.
            ACTION_ADD_TEN -> WalkEngine.extend(context, 10, journeyId = journeyOf(intent) ?: return)
            ACTION_CHECK_IN -> WalkEngine.checkIn(context, journeyId = journeyOf(intent) ?: return)
            ACTION_FAKE_CALL -> uk.jj.imsafe.tools.FakeCall.scheduleFromShortcut(context)
        }
    }

    companion object {
        private const val SCHEME = "imsafe"

        fun intent(context: Context, action: String, journeyId: String? = null): Intent =
            Intent(context, WalkActionReceiver::class.java).setAction(action).apply {
                if (journeyId != null) data = Uri.fromParts(SCHEME, "journey/$journeyId", null)
            }

        private fun journeyOf(intent: Intent): String? = intent.data?.schemeSpecificPart?.substringAfter("journey/", "")?.ifEmpty { null }

        const val ACTION_ADD_TEN = "uk.jj.imsafe.action.ADD_TEN"
        const val ACTION_CHECK_IN = "uk.jj.imsafe.action.CHECK_IN"
        const val ACTION_FAKE_CALL = "uk.jj.imsafe.action.FAKE_CALL"
    }
}
