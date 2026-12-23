// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
@file:Suppress("DEPRECATION")

package uk.jj.imsafe.walk

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import uk.jj.imsafe.system.Need

/** Rings contacts one after another during an alert. */
object Caller {

    fun canCall(context: Context) = Need.CALLS.granted(context)

    /** Starts a call through the phone's own dialler. Works from the background, unlike opening a screen. */
    @SuppressLint("MissingPermission")
    fun place(context: Context, number: String, speaker: Boolean): Boolean {
        if (!canCall(context)) return false
        val tm = context.getSystemService(TelecomManager::class.java) ?: return false
        return try {
            val extras = Bundle().apply { putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, speaker) }
            tm.placeCall(Uri.fromParts("tel", number, null), extras)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Waits until the call we just started has finished. With the phone-state permission it
     * watches the line; without it, it allows a fixed 75 seconds.
     */
    suspend fun waitForCallToEnd(context: Context) {
        if (!Need.PHONE_STATE.granted(context)) {
            delay(75_000); return
        }
        val tm = context.getSystemService(TelephonyManager::class.java) ?: run { delay(75_000); return }
        val state = MutableStateFlow(TelephonyManager.CALL_STATE_IDLE)
        val executor = ContextCompat.getMainExecutor(context)
        var cleanup: (() -> Unit)? = null
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(s: Int) { state.value = s }
                }
                tm.registerTelephonyCallback(executor, cb)
                cleanup = { tm.unregisterTelephonyCallback(cb) }
            } else {
                @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
                // Not the empty constructor: it needs a thread with a message queue, and this isn't one.
                val l = object : PhoneStateListener(executor) {
                    override fun onCallStateChanged(s: Int, phoneNumber: String?) { state.value = s }
                }
                @Suppress("DEPRECATION")
                tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
                @Suppress("DEPRECATION")
                cleanup = { tm.listen(l, PhoneStateListener.LISTEN_NONE) }
            }
            // The line goes busy as the call starts, then back to idle when it ends.
            val started = withTimeoutOrNull(20_000) { state.first { it == TelephonyManager.CALL_STATE_OFFHOOK } }
            if (started == null) return
            withTimeoutOrNull(5 * 60_000L) { state.first { it == TelephonyManager.CALL_STATE_IDLE } }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Can't watch the line on this phone, so allow a fixed time instead.
            delay(75_000)
        } finally {
            try {
                cleanup?.invoke()
            } catch (_: Exception) {
            }
        }
    }
}
