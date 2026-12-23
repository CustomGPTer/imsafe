// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.MainActivity
import uk.jj.imsafe.R
import uk.jj.imsafe.capture.CaptureActivity
import uk.jj.imsafe.data.Journey
import uk.jj.imsafe.data.JourneyKind
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.data.ShareKind
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.data.reachable
import uk.jj.imsafe.ui.screens.Severity
import uk.jj.imsafe.ui.screens.findProblems
import uk.jj.imsafe.walk.EmergencyActivity
import uk.jj.imsafe.walk.WalkActionReceiver

/** Draws all three home-screen widgets from the app's current state. */
object Widgets {
    fun updateAll(context: Context) {
        val app = context.applicationContext
        val awm = AppWidgetManager.getInstance(app) ?: return
        try {
            ids(app, awm, PhotoWidget::class.java).takeIf { it.isNotEmpty() }?.let { awm.updateAppWidget(it, photo(app)) }
            ids(app, awm, WalkWidget::class.java).takeIf { it.isNotEmpty() }?.let { awm.updateAppWidget(it, walk(app)) }
            ids(app, awm, DashboardWidget::class.java).takeIf { it.isNotEmpty() }?.let { awm.updateAppWidget(it, dashboard(app)) }
        } catch (_: Exception) {
            // A launcher that's busy or gone never stops the app working.
        }
    }

    private fun ids(context: Context, awm: AppWidgetManager, cls: Class<*>) =
        awm.getAppWidgetIds(ComponentName(context, cls)) ?: IntArray(0)

    private fun activity(context: Context, code: Int, intent: Intent) = PendingIntent.getActivity(
        context, code, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun broadcast(context: Context, code: Int, action: String, journeyId: String? = null) = PendingIntent.getBroadcast(
        context, code, WalkActionReceiver.intent(context, action, journeyId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun route(context: Context, code: Int, route: String) = activity(
        context, code,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, route).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
    )

    fun capture(context: Context, kind: ShareKind, code: Int) = activity(context, code, CaptureActivity.intent(context, kind))

    /** The walk or shift on now, if any. Danger-PIN walks stay hidden. */
    private fun live(): Journey? = ImSafeApp.graph.journeys.current?.takeIf {
        it.phase == Phase.WALKING || it.phase == Phase.CHECKING || it.phase == Phase.ALERTING
    }

    private fun openJourney(context: Context, j: Journey, code: Int): PendingIntent = when {
        j.phase != Phase.WALKING -> activity(context, code, Intent(context, EmergencyActivity::class.java))
        j.kind == JourneyKind.LONE_WORK -> route(context, code, "shift")
        else -> route(context, code, "walk")
    }

    /** Chronometer base for a countdown to [at]. */
    private fun base(at: Long) = SystemClock.elapsedRealtime() + (at - System.currentTimeMillis())

    fun photo(context: Context) = RemoteViews(context.packageName, R.layout.widget_photo).apply {
        setOnClickPendingIntent(R.id.w_root, capture(context, ShareKind.PHOTO, 6101))
    }

    fun walk(context: Context): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_walk)
        val j = live()
        if (j == null) {
            v.setInt(R.id.w_root, "setBackgroundResource", R.drawable.widget_bg_blue)
            v.setTextViewText(R.id.w_title, context.getString(R.string.widget_walk_label))
            v.setTextViewText(R.id.w_sub, context.getString(R.string.widget_walk_idle))
            v.setViewVisibility(R.id.w_sub, View.VISIBLE)
            v.setViewVisibility(R.id.w_timer, View.GONE)
            v.setViewVisibility(R.id.w_add, View.GONE)
            v.setOnClickPendingIntent(R.id.w_root, route(context, 6201, "walk/new"))
            return v
        }
        val urgent = j.phase != Phase.WALKING
        v.setInt(R.id.w_root, "setBackgroundResource", if (urgent) R.drawable.widget_bg_alert else R.drawable.widget_bg_blue)
        v.setTextViewText(R.id.w_title, title(j))
        if (urgent) {
            v.setViewVisibility(R.id.w_timer, View.GONE)
            v.setTextViewText(R.id.w_sub, if (j.phase == Phase.CHECKING) "Tap to enter your PIN" else "Tap to see who's been told")
            v.setViewVisibility(R.id.w_sub, View.VISIBLE)
            v.setViewVisibility(R.id.w_add, View.GONE)
        } else {
            v.setChronometer(R.id.w_timer, base(j.dueAt), null, true)
            v.setChronometerCountDown(R.id.w_timer, true)
            v.setViewVisibility(R.id.w_timer, View.VISIBLE)
            v.setTextViewText(R.id.w_sub, (if (j.kind == JourneyKind.LONE_WORK) "Check in by " else "Due by ") + Templates.clock(j.dueAt))
            v.setViewVisibility(R.id.w_sub, View.VISIBLE)
            if (j.kind == JourneyKind.WALK) {
                v.setTextViewText(R.id.w_add, context.getString(R.string.widget_add_ten))
                v.setOnClickPendingIntent(R.id.w_add, broadcast(context, 6202, WalkActionReceiver.ACTION_ADD_TEN, j.id))
            } else {
                v.setTextViewText(R.id.w_add, "Check in")
                v.setOnClickPendingIntent(R.id.w_add, broadcast(context, 6203, WalkActionReceiver.ACTION_CHECK_IN, j.id))
            }
            v.setViewVisibility(R.id.w_add, View.VISIBLE)
        }
        v.setOnClickPendingIntent(R.id.w_root, openJourney(context, j, 6204))
        return v
    }

    private fun title(j: Journey) = when {
        j.phase == Phase.CHECKING -> "Are you OK?"
        j.phase == Phase.ALERTING -> if (j.alertExpiredAt != null) "Alert stopped" else "Alert on"
        j.kind == JourneyKind.LONE_WORK -> "Lone working"
        else -> j.destination?.let { "To ${it.name}" } ?: "Timer walk"
    }

    fun dashboard(context: Context): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_dashboard)
        val g = ImSafeApp.graph
        val s = g.settings.value
        val j = live()
        val contacts = g.contacts.all
        val reachable = contacts.reachable().size
        val problems = findProblems(context, s, contacts, g.outbox.flow.value)
        val blocker = problems.firstOrNull { it.severity == Severity.BLOCKER }
        val (label, pill) = when {
            j?.phase == Phase.CHECKING || j?.phase == Phase.ALERTING -> (if (j.phase == Phase.CHECKING) "Are you OK?" else "Alert on") to R.drawable.widget_pill_alert
            s.testMode() -> "Test mode" to R.drawable.widget_pill_warn
            j != null -> (if (j.kind == JourneyKind.LONE_WORK) "On shift" else "Walking") to R.drawable.widget_pill_blue
            blocker != null -> "Not ready" to R.drawable.widget_pill_alert
            problems.isNotEmpty() -> "Ready" to R.drawable.widget_pill_warn
            else -> "Ready" to R.drawable.widget_pill_ok
        }
        v.setTextViewText(R.id.w_status, label)
        v.setInt(R.id.w_status, "setBackgroundResource", pill)
        v.setInt(R.id.w_root, "setBackgroundResource", if (j != null && j.phase != Phase.WALKING) R.drawable.widget_bg_alert else R.drawable.widget_bg)
        if (j != null && j.phase == Phase.WALKING) {
            v.setTextViewText(R.id.w_line, title(j) + (if (j.kind == JourneyKind.LONE_WORK) " · next check-in" else " · time left"))
            v.setChronometer(R.id.w_timer, base(j.dueAt), null, true)
            v.setChronometerCountDown(R.id.w_timer, true)
            v.setViewVisibility(R.id.w_timer, View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.w_timer, View.GONE)
            v.setTextViewText(
                R.id.w_line,
                when {
                    j != null -> "Tap here to open"
                    blocker != null -> blocker.title
                    reachable == 1 -> "1 contact will hear from you"
                    else -> "$reachable contacts will hear from you"
                },
            )
        }
        val head = if (j != null) openJourney(context, j, 6301) else route(context, 6302, "home")
        v.setOnClickPendingIntent(R.id.w_head, head)
        v.setOnClickPendingIntent(R.id.w_line, head)
        v.setOnClickPendingIntent(R.id.w_photo, capture(context, ShareKind.PHOTO, 6303))
        v.setOnClickPendingIntent(R.id.w_taxi, capture(context, ShareKind.TAXI, 6304))
        v.setOnClickPendingIntent(R.id.w_walk, if (j != null) openJourney(context, j, 6305) else route(context, 6306, "walk/new"))
        v.setOnClickPendingIntent(R.id.w_fake, broadcast(context, 6307, WalkActionReceiver.ACTION_FAKE_CALL))
        return v
    }
}

class PhotoWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.updateAll(context)
}

class WalkWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.updateAll(context)
}

class DashboardWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.updateAll(context)
}
