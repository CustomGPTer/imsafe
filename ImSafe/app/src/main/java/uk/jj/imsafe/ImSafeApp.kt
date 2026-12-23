// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.telephony.TelephonyManager
import androidx.work.Configuration
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import uk.jj.imsafe.data.Graph
import java.util.Locale

class ImSafeApp : Application(), Configuration.Provider {
    lateinit var graph: Graph
        private set

    /** Work that must finish even if the screen that started it closes. */
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
            // One failed background job must never take the whole app down.
            android.util.Log.e("ImSafe", "Background job failed", e)
        },
    )

    override fun onCreate() {
        super.onCreate()
        instance = this
        graph = Graph(this)
        createChannels()
        uk.jj.imsafe.walk.WalkNotifications.createChannels(this)
        uk.jj.imsafe.tools.FakeCall.createChannel(this)
        setUpMaps()
        keepWidgetsFresh()
        uk.jj.imsafe.system.PanicService.sync(this)
        appScope.launch(Dispatchers.IO) { graph.shares.recoverOrphans(graph.photosDir) }
    }

    /** Widgets and the tile follow the app: any change to settings, contacts or the walk redraws them. */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun keepWidgetsFresh() {
        val g = graph
        appScope.launch {
            kotlinx.coroutines.flow.combine(g.settings.flow, g.contacts.flow, g.journeys.flow, g.outbox.flow) { a, b, c, d -> listOf(a, b, c, d) }
                .debounce(400)
                .collect {
                    uk.jj.imsafe.widgets.Widgets.updateAll(this@ImSafeApp)
                    try {
                        android.service.quicksettings.TileService.requestListeningState(
                            this@ImSafeApp, android.content.ComponentName(this@ImSafeApp, uk.jj.imsafe.widgets.ImSafeTile::class.java),
                        )
                    } catch (_: Exception) {
                    }
                }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setMinimumLoggingLevel(android.util.Log.ERROR).build()

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_CONTACTS, "Contacts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "When a contact accepts or turns down your invite"
                },
                NotificationChannel(CH_SENDING, "Sending", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Progress while photos and messages are sent"
                },
                NotificationChannel(CH_PROBLEMS, "Problems", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Something stopped a message or photo from being sent"
                },
            )
        )
    }

    /** OpenStreetMap tiles: identify the app as their rules ask, and keep the tile cache in private storage. */
    private fun setUpMaps() {
        try {
            val c = org.osmdroid.config.Configuration.getInstance()
            c.load(this, getSharedPreferences("maps", MODE_PRIVATE))
            c.userAgentValue = "ImSafe/" + BuildConfig.VERSION_NAME + " (uk.jj.imsafe)"
            c.osmdroidBasePath = java.io.File(cacheDir, "maps")
            c.osmdroidTileCache = java.io.File(cacheDir, "maps/tiles")
        } catch (_: Exception) {
        }
    }

    /** Country of the SIM, used to read numbers typed without a +44 style prefix. */
    fun region(): String {
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val iso = tm?.simCountryIso?.takeIf { it.length == 2 }
            ?: tm?.networkCountryIso?.takeIf { it.length == 2 }
            ?: "GB"
        return iso.uppercase(Locale.UK)
    }

    companion object {
        const val CH_CONTACTS = "contacts"
        const val CH_SENDING = "sending"
        const val CH_PROBLEMS = "problems"

        lateinit var instance: ImSafeApp
            private set

        val graph: Graph get() = instance.graph
    }
}
