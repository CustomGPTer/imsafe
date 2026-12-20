// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.walk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Buttons on the walk notification and the widgets: "Add 10 min", "Check in now" and the fake call. */
class WalkActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_ADD_TEN -> WalkEngine.extend(context, 10)
            ACTION_CHECK_IN -> WalkEngine.checkIn(context)
            ACTION_FAKE_CALL -> uk.jj.imsafe.tools.FakeCall.scheduleFromShortcut(context)
        }
    }

    companion object {
        const val ACTION_ADD_TEN = "uk.jj.imsafe.action.ADD_TEN"
        const val ACTION_CHECK_IN = "uk.jj.imsafe.action.CHECK_IN"
        const val ACTION_FAKE_CALL = "uk.jj.imsafe.action.FAKE_CALL"
    }
}
