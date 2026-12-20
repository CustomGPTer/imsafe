// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.system

import android.annotation.SuppressLint
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.MainActivity
import uk.jj.imsafe.R
import uk.jj.imsafe.data.Phase
import uk.jj.imsafe.walk.WalkEngine
import uk.jj.imsafe.walk.WalkNotifications
import kotlin.math.sqrt

/** Fires the panic alert, wherever the trigger came from. */
object Panic {
    fun fire(context: Context) {
        buzz(context)
        WalkEngine.panic(context.applicationContext)
    }

    /** One firm buzz, so you know it worked without looking. */
    fun buzz(context: Context) {
        val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
        try {
            v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 450, 150, 450), -1))
        } catch (_: Exception) {
        }
    }

}

/**
 * Runs while shake or power-button triggers are switched on. Its notification is kept quiet
 * and low down, but Android needs one for anything that listens all the time.
 */
class PanicService : Service(), SensorEventListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val shake = ShakeDetector()
    private val presses = PressCounter(count = 5, windowMs = 3_500)
    private var sensorOn = false
    private var screenOn = false
    private var wakeLock: PowerManager.WakeLock? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!ImSafeApp.graph.settings.value.powerTrigger) return
            if (presses.hit(SystemClock.elapsedRealtime())) Panic.fire(applicationContext)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        goForeground()
        val g = ImSafeApp.graph
        scope.launch {
            combine(g.settings.flow, g.journeys.flow) { s, j ->
                Triple(s.shakeTrigger, s.powerTrigger, j.current?.let { it.phase != Phase.ENDED } == true)
            }.distinctUntilChanged().collect { (shakeOn, powerOn, onWalk) ->
                if (!shakeOn && !powerOn) {
                    stopSelf(); return@collect
                }
                setSensor(shakeOn)
                setScreen(powerOn)
                // With the screen off the sensor only keeps running if the phone stays awake,
                // which costs battery, so that's only done during a walk or shift.
                if (shakeOn && onWalk) holdWake() else releaseWake()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        return START_STICKY
    }

    private fun goForeground() {
        val s = ImSafeApp.graph.settings.value
        val what = listOfNotNull(
            "shake hard".takeIf { s.shakeTrigger },
            "press power 5 times".takeIf { s.powerTrigger },
        ).joinToString(" or ").ifEmpty { "on" }
        val open = android.app.PendingIntent.getActivity(
            this, 31, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, "settings/panic"),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, WalkNotifications.CH_QUIET)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Panic triggers are on")
            .setContentText("To alert your contacts, $what.")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(open)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, ID, n, type)
        } catch (_: Exception) {
        }
    }

    private fun setSensor(on: Boolean) {
        val sm = getSystemService(SensorManager::class.java) ?: return
        if (on && !sensorOn) {
            val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            sensorOn = sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_GAME)
        } else if (!on && sensorOn) {
            sm.unregisterListener(this)
            sensorOn = false
        }
    }

    private fun setScreen(on: Boolean) {
        if (on && !screenOn) {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF)
            }
            ContextCompat.registerReceiver(this, screenReceiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
            screenOn = true
        } else if (!on && screenOn) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: Exception) {
            }
            screenOn = false
            presses.reset()
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = Triple(event.values[0], event.values[1], event.values[2])
        val g = sqrt((x * x + y * y + z * z).toDouble()) / SensorManager.GRAVITY_EARTH
        if (shake.sample(g, SystemClock.elapsedRealtime())) Panic.fire(applicationContext)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @SuppressLint("WakelockTimeout")
    private fun holdWake() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ImSafe:shake")
            ?.apply { acquire(12 * 60 * 60_000L) }
    }

    private fun releaseWake() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        setSensor(false)
        setScreen(false)
        releaseWake()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ID = 5020

        /** Starts or stops the listener to match the settings. Safe to call any time. */
        fun sync(context: Context) {
            val s = ImSafeApp.graph.settings.value
            val i = Intent(context, PanicService::class.java)
            if (s.shakeTrigger || s.powerTrigger) {
                try {
                    ContextCompat.startForegroundService(context, i)
                } catch (_: Exception) {
                    // Started from the background: it'll start next time the app is opened.
                }
            } else {
                context.stopService(i)
            }
        }
    }
}

