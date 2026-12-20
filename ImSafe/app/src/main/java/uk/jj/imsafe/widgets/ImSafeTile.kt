// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.widgets

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.MainActivity
import uk.jj.imsafe.R
import uk.jj.imsafe.capture.CaptureActivity
import uk.jj.imsafe.data.JourneyKind
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.data.ShareKind
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.data.TileAction
import uk.jj.imsafe.tools.FakeCall
import uk.jj.imsafe.tools.SirenActivity
import uk.jj.imsafe.walk.EmergencyActivity

/** The quick settings tile. What it does is chosen in Settings > Shortcuts. */
class ImSafeTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val s = ImSafeApp.graph.settings.value
        val j = ImSafeApp.graph.journeys.current?.takeIf { it.phase == Phase.WALKING || it.phase == Phase.CHECKING || it.phase == Phase.ALERTING }
        tile.label = getString(R.string.tile_label)
        tile.icon = Icon.createWithResource(this, iconFor(s.tileAction))
        if (j != null) {
            tile.state = Tile.STATE_ACTIVE
            tile.subtitle = when {
                j.phase != Phase.WALKING -> "Alert on"
                j.kind == JourneyKind.LONE_WORK -> "Check in by ${Templates.clock(j.dueAt)}"
                else -> "Due by ${Templates.clock(j.dueAt)}"
            }
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.subtitle = s.tileAction.label
        }
        tile.updateTile()
    }

    private fun iconFor(a: TileAction) = when (a) {
        TileAction.PHOTO -> R.drawable.ic_w_camera
        TileAction.WALK -> R.drawable.ic_w_walk
        TileAction.FAKE_CALL -> R.drawable.ic_w_call
        TileAction.SIREN -> R.drawable.ic_w_siren
    }

    override fun onClick() {
        super.onClick()
        val j = ImSafeApp.graph.journeys.current
        if (j != null && (j.phase == Phase.CHECKING || j.phase == Phase.ALERTING)) {
            launch(Intent(this, EmergencyActivity::class.java), unlock = false); return
        }
        when (ImSafeApp.graph.settings.value.tileAction) {
            TileAction.PHOTO -> launch(CaptureActivity.intent(this, ShareKind.PHOTO), unlock = true)
            TileAction.WALK -> launch(
                Intent(this, MainActivity::class.java).putExtra(
                    MainActivity.EXTRA_ROUTE,
                    when {
                        j == null || j.phase == Phase.ENDED || j.phase == Phase.DURESS -> "walk/new"
                        j.kind == JourneyKind.LONE_WORK -> "shift"
                        else -> "walk"
                    },
                ),
                unlock = true,
            )
            TileAction.FAKE_CALL -> FakeCall.scheduleFromShortcut(this)
            TileAction.SIREN -> launch(Intent(this, SirenActivity::class.java), unlock = false)
        }
    }

    /** The siren and the alert screens work over the lock screen; everything else unlocks first. */
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launch(intent: Intent, unlock: Boolean) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val go = {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(this, 7001, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                )
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
        if (unlock && isLocked) unlockAndRun { go() } else go()
    }
}
