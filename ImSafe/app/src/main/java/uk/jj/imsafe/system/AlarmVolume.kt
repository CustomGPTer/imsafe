// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.system

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.provider.Settings
import kotlinx.coroutines.delay

/** The "Are you OK?" alarm plays at the phone's own alarm volume, so say what that is and let it be heard. */
object AlarmVolume {
    fun percent(context: Context): Int {
        val am = context.getSystemService(AudioManager::class.java) ?: return 100
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
        return am.getStreamVolume(AudioManager.STREAM_ALARM) * 100 / max
    }

    /** Opens the phone's volume sliders. */
    fun open(context: Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    /** The check's alarm, ready to start. Throws if this phone can't play one. */
    fun player(context: Context): MediaPlayer = MediaPlayer().apply {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            setDataSource(context, uri)
            isLooping = true
            prepare()
        } catch (e: Exception) {
            release()
            throw e
        }
    }

    /** Plays exactly what the check plays, for three seconds. */
    suspend fun preview(context: Context) {
        val p = try {
            player(context.applicationContext)
        } catch (_: Exception) {
            android.widget.Toast.makeText(context, "This phone couldn't play its alarm sound. The check will still vibrate.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        try {
            p.start()
            delay(3_000)
        } finally {
            try {
                p.stop()
            } catch (_: Exception) {
            }
            p.release()
        }
    }
}
