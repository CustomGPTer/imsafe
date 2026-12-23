// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.walk

import android.annotation.SuppressLint
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.location.Fix
import uk.jj.imsafe.location.Locator
import uk.jj.imsafe.system.DeviceInfo

enum class FallWatch { OFF, WATCHING, PAUSED, UNAVAILABLE }

/**
 * Runs for the length of a walk or alert. It keeps finding your location, keeps the clock
 * ticking with the screen off, sounds the "Are you OK?" alarm and rings contacts during an alert.
 */
class JourneyService : Service(), android.hardware.SensorEventListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ticker: Job? = null
    private var calls: Job? = null
    private var locationOn = false
    private var locationMode = -1
    private val fall = uk.jj.imsafe.system.FallDetector()
    private var fallOn = false
    private var motionLock: PowerManager.WakeLock? = null
    private var player: MediaPlayer? = null
    private var vibrating = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastPhase: Phase? = null
    private var shownId: String? = null
    private var shownAlert: String? = null
    private var shownDue = 0L
    /** Wakes the clock early when something changes, e.g. a hold-mode countdown starting. */
    private val nudge = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var locating = false

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            val ageMs = (android.os.SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000L
            val fix = Fix(loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy else null, System.currentTimeMillis() - ageMs.coerceAtLeast(0))
            scope.launch { WalkEngine.onFix(applicationContext, fix, DeviceInfo.batteryPercent(applicationContext)) }
        }
    }

    private val shutdownReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            WalkEngine.onShutdown(applicationContext)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(this, shutdownReceiver, IntentFilter(Intent.ACTION_SHUTDOWN), ContextCompat.RECEIVER_NOT_EXPORTED)
        WalkEngine.onChanged = { scope.launch { refresh() }; nudge.trySend(Unit) }
        // Fall detection can be switched on or off in the middle of a shift.
        scope.launch {
            ImSafeApp.graph.settings.flow.map { it.fallDetection }.distinctUntilChanged().drop(1).collect { refresh() }
        }
        // The alert notification says what has really happened, so it follows the texts and calls.
        scope.launch {
            ImSafeApp.graph.outbox.flow.collect { if (WalkEngine.current()?.phase == Phase.ALERTING) showAlertProgress() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val j = shown()
        if (j == null) {
            // Must still go into the foreground once before stopping, or Android counts it as a failure.
            goForeground(null)
            stopEverything()
            return START_NOT_STICKY
        }
        goForeground(j)
        refresh()
        if (ticker?.isActive != true) ticker = scope.launch { tickLoop() }
        return START_STICKY
    }

    private fun goForeground(j: uk.jj.imsafe.data.Journey?) {
        val notification = if (j != null) WalkNotifications.forJourney(this, j)
        else WalkNotifications.forJourney(this, uk.jj.imsafe.data.Journey(id = "x", startedAt = 0, dueAt = 0))
        val type = if (Build.VERSION.SDK_INT >= 29) {
            if (Locator.hasPermission(this)) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            else if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        } else 0
        try {
            ServiceCompat.startForeground(this, WalkNotifications.ID_SERVICE, notification, type)
        } catch (e: Exception) {
            // Location wasn't allowed for a background start (e.g. after a restart): carry on without it.
            if (Build.VERSION.SDK_INT >= 34) {
                try {
                    ServiceCompat.startForeground(this, WalkNotifications.ID_SERVICE, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } catch (_: Exception) {
                }
            }
        }
    }

    /** What the service is running for: the walk on screen, or else a hidden alert. */
    private fun shown(): uk.jj.imsafe.data.Journey? = if (!WalkEngine.serviceNeeded()) null
        else WalkEngine.current()?.takeIf { it.alertExpiredAt == null } ?: WalkEngine.hidden()

    private suspend fun tickLoop() {
        while (scope.isActive) {
            val j = shown() ?: break
            val next = WalkEngine.tick(applicationContext)
            WalkEngine.onBattery(applicationContext, DeviceInfo.batteryPercent(applicationContext))
            val urgent = j.phase == Phase.CHECKING || j.phase == Phase.ALERTING
            val wait = if (urgent) 1_000L else 5_000L
            val due = next?.let { (it - System.currentTimeMillis()).coerceAtLeast(100L) } ?: wait
            withTimeoutOrNull(minOf(wait, due)) { nudge.receive() }
        }
        stopEverything()
    }

    @Synchronized
    private fun showAlertProgress() {
        val j = WalkEngine.current() ?: return
        if (j.phase != Phase.ALERTING || j.alertExpiredAt != null || lastPhase != Phase.ALERTING) return
        val words = AlertStatus.now(this, j).short
        if (words == shownAlert) return
        shownAlert = words
        try {
            val nm = NotificationManagerCompat.from(this)
            nm.notify(WalkNotifications.ID_SERVICE, WalkNotifications.forJourney(this, j))
            WalkNotifications.urgent(this, j, update = true)?.let { nm.notify(WalkNotifications.ID_URGENT, it) }
        } catch (_: SecurityException) {
        }
    }

    /** Brings sound, location, calls and the notification in line with the walk. */
    @Synchronized
    private fun refresh() {
        val j = shown()
        if (j == null) {
            stopEverything(); return
        }
        val phase = j.phase
        if (phase != lastPhase || j.id != shownId || (phase == Phase.WALKING && j.dueAt != shownDue)) {
            shownDue = j.dueAt
            lastPhase = phase
            shownId = j.id
            shownAlert = if (phase == Phase.ALERTING) AlertStatus.now(this, j).short else null
            try {
                val nm = NotificationManagerCompat.from(this)
                nm.notify(WalkNotifications.ID_SERVICE, WalkNotifications.forJourney(this, j))
                val urgent = WalkNotifications.urgent(this, j)
                nm.cancel(WalkNotifications.ID_URGENT)
                if (urgent != null) nm.notify(WalkNotifications.ID_URGENT, urgent)
            } catch (_: SecurityException) {
            }
        }
        // No fix yet when it matters: ask for one straight away rather than waiting for the next update.
        if ((phase == Phase.CHECKING || phase == Phase.ALERTING) && (j.lastFix == null || System.currentTimeMillis() - j.lastFix.time > 2 * 60_000L) && !locating) {
            locating = true
            scope.launch {
                val f = Locator.current(applicationContext, 10_000) ?: Locator.lastKnown(applicationContext)
                if (f != null) WalkEngine.onFix(applicationContext, f, DeviceInfo.batteryPercent(applicationContext))
                locating = false
            }
        }
        // After a panic trigger the countdown only vibrates: a siren would give it away.
        if (phase == Phase.CHECKING) startAlarmSound(quiet = j.reason == uk.jj.imsafe.data.Reason.PANIC) else stopAlarmSound()
        if (phase == Phase.CHECKING || phase == Phase.ALERTING) holdWakeLock() else releaseWakeLock()
        startLocation(
            when {
                phase != Phase.WALKING || WalkEngine.hidden() != null -> MODE_FAST
                j.kind == uk.jj.imsafe.data.JourneyKind.LONE_WORK -> MODE_SLOW
                else -> MODE_NORMAL
            },
        )
        val wantsFall = j.kind == uk.jj.imsafe.data.JourneyKind.LONE_WORK && ImSafeApp.graph.settings.value.fallDetection
        setFallWatch(phase == Phase.WALKING && wantsFall)
        if (wantsFall && phase != Phase.WALKING) _fallWatch.value = FallWatch.PAUSED
        if (phase == Phase.ALERTING && calls?.isActive != true) calls = scope.launch { ringRounds() }
        if (phase != Phase.ALERTING) calls?.cancel()
    }

    /** Rings each contact in turn for every alert round that hasn't had its calls yet. */
    private suspend fun ringRounds() {
        while (true) {
            val j = WalkEngine.current() ?: return
            WalkEngine.claimCallRound() ?: return
            val speaker = ImSafeApp.graph.settings.value.speakerOnCalls
            for (c in WalkEngine.alertContacts()) {
                if (!WalkEngine.isAlerting(j.id)) return
                if (j.test) {
                    // Practice: nobody is rung; just let the round take a moment.
                    delay(4_000); continue
                }
                if (Caller.place(applicationContext, c.number, speaker)) {
                    WalkEngine.callPlaced(j.id, c.id, true)
                    Caller.waitForCallToEnd(applicationContext)
                    delay(8_000)
                } else {
                    // This call wouldn't start, but the next person may still be reachable.
                    WalkEngine.callPlaced(j.id, c.id, false)
                    if (!Caller.canCall(applicationContext)) return
                    delay(1_000)
                }
                showAlertProgress()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocation(mode: Int) {
        if (!Locator.hasPermission(this)) return
        if (locationOn && locationMode == mode) return
        val client = LocationServices.getFusedLocationProviderClient(this)
        if (locationOn) client.removeLocationUpdates(locationCallback)
        // A lone-working shift can last all day, so it checks less often to save battery.
        val request = when (mode) {
            MODE_FAST -> LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 10_000L).setMinUpdateIntervalMillis(5_000L)
            MODE_SLOW -> LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 60_000L).setMinUpdateIntervalMillis(30_000L)
            else -> LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 20_000L).setMinUpdateIntervalMillis(5_000L)
        }.setWaitForAccurateLocation(false).build()
        try {
            client.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            locationOn = true
            locationMode = mode
        } catch (_: SecurityException) {
            locationOn = false
        }
    }

    /** Fall detection on a lone-working shift: keeps the motion sensor (and the phone) awake. */
    @SuppressLint("WakelockTimeout")
    private fun setFallWatch(on: Boolean) {
        val sm = getSystemService(android.hardware.SensorManager::class.java)
        if (sm == null) {
            _fallWatch.value = if (on) FallWatch.UNAVAILABLE else FallWatch.OFF; return
        }
        if (on && !fallOn) {
            val acc = sm.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
            fallOn = acc != null && sm.registerListener(this, acc, android.hardware.SensorManager.SENSOR_DELAY_GAME)
            _fallWatch.value = if (fallOn) FallWatch.WATCHING else FallWatch.UNAVAILABLE
            if (fallOn && motionLock?.isHeld != true) {
                motionLock = getSystemService(PowerManager::class.java)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ImSafe:fall")?.apply { acquire(14 * 60 * 60_000L) }
            }
        } else if (!on && fallOn) {
            sm.unregisterListener(this)
            fallOn = false
            motionLock?.let { if (it.isHeld) it.release() }
            motionLock = null
            _fallWatch.value = FallWatch.OFF
        } else if (!on) _fallWatch.value = FallWatch.OFF
    }

    override fun onSensorChanged(event: android.hardware.SensorEvent) {
        val x = event.values[0]; val y = event.values[1]; val z = event.values[2]
        val g = kotlin.math.sqrt((x * x + y * y + z * z).toDouble()) / android.hardware.SensorManager.GRAVITY_EARTH
        if (fall.sample(g, android.os.SystemClock.elapsedRealtime())) {
            scope.launch { WalkEngine.startCheck(applicationContext, uk.jj.imsafe.data.Reason.FALL) }
        }
    }

    override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) = Unit

    private fun stopLocation() {
        if (!locationOn) return
        LocationServices.getFusedLocationProviderClient(this).removeLocationUpdates(locationCallback)
        locationOn = false
    }

    private fun startAlarmSound(quiet: Boolean) {
        val s = ImSafeApp.graph.settings.value
        if (!quiet && s.checkAlarm == uk.jj.imsafe.data.CheckAlarm.SOUND_AND_VIBRATE && player == null) {
            try {
                player = uk.jj.imsafe.system.AlarmVolume.player(applicationContext).apply { start() }
            } catch (_: Exception) {
                player = null
            }
        }
        // A panic during a check that was already sounding goes quiet too.
        if (quiet) stopPlayer()
        if (!vibrating) {
            vibrator()?.let { v ->
                val pattern = longArrayOf(0, 700, 400, 700, 400, 1200, 800)
                v.vibrate(VibrationEffect.createWaveform(pattern, 0))
                vibrating = true
            }
        }
    }

    private fun stopPlayer() {
        player?.let {
            try {
                it.stop()
            } catch (_: Exception) {
            }
            it.release()
        }
        player = null
    }

    private fun stopAlarmSound() {
        stopPlayer()
        if (vibrating) vibrator()?.cancel()
        vibrating = false
    }

    private fun vibrator(): Vibrator? = if (Build.VERSION.SDK_INT >= 31)
        getSystemService(VibratorManager::class.java)?.defaultVibrator
    else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)

    @SuppressLint("WakelockTimeout")
    private fun holdWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ImSafe:alert")
            ?.apply { acquire(30 * 60_000L) }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun stopEverything() {
        NotificationManagerCompat.from(this).cancel(WalkNotifications.ID_URGENT)
        stopAlarmSound()
        stopLocation()
        releaseWakeLock()
        setFallWatch(false)
        calls?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        WalkEngine.onChanged = null
        try {
            unregisterReceiver(shutdownReceiver)
        } catch (_: Exception) {
        }
        stopAlarmSound()
        stopLocation()
        releaseWakeLock()
        setFallWatch(false)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val MODE_FAST = 0
        private const val MODE_NORMAL = 1
        private const val MODE_SLOW = 2

        private val _fallWatch = MutableStateFlow(FallWatch.OFF)
        /** What fall detection is really doing, not just whether it's switched on. */
        val fallWatch: StateFlow<FallWatch> = _fallWatch.asStateFlow()

        /** Starts the service when a walk is running; it stops itself when there isn't one. */
        fun sync(context: Context) {
            if (!WalkEngine.serviceNeeded()) {
                // Nothing to do; a running service will notice and stop.
                WalkEngine.onChanged?.invoke()
                return
            }
            try {
                ContextCompat.startForegroundService(context, Intent(context, JourneyService::class.java))
            } catch (_: Exception) {
                // Android refused a background start; the alarm will retry when it fires.
            }
        }
    }
}
