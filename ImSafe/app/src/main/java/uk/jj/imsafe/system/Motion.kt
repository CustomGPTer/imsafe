// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.system

import kotlin.math.abs

/**
 * Counts quick presses or knocks: true once [count] have happened within [windowMs],
 * then stays quiet for [cooldownMs] so one burst can't fire twice.
 */
class PressCounter(private val count: Int, private val windowMs: Long, private val cooldownMs: Long = 20_000) {
    private val times = ArrayDeque<Long>()
    private var quietUntil = Long.MIN_VALUE

    fun hit(t: Long): Boolean {
        if (t < quietUntil) return false
        times.addLast(t)
        while (times.isNotEmpty() && t - times.first() > windowMs) times.removeFirst()
        if (times.size >= count) {
            times.clear()
            quietUntil = t + cooldownMs
            return true
        }
        return false
    }

    fun reset() {
        times.clear()
        quietUntil = Long.MIN_VALUE
    }
}

/**
 * A hard shake: five sharp jolts above [thresholdG] within two seconds. Walking, running
 * or a bag swinging doesn't get near this.
 */
class ShakeDetector(private val thresholdG: Double = 2.7) {
    private val counter = PressCounter(count = 5, windowMs = 2_000)
    private var lastPeak = Long.MIN_VALUE / 2
    private var above = false

    /** [g] is the total acceleration in g (1.0 at rest). Returns true when a shake is complete. */
    fun sample(g: Double, t: Long): Boolean {
        if (g >= thresholdG) {
            if (!above && t - lastPeak >= 120) {
                above = true
                lastPeak = t
                return counter.hit(t)
            }
        } else if (g < thresholdG * 0.7) {
            above = false
        }
        return false
    }
}

/**
 * A likely fall: a moment of free fall (or a very hard jolt), an impact, then the phone
 * lying still. Dropping the phone looks the same, which is why a fall only starts the
 * "Are you OK?" check, never an alert straight away.
 */
class FallDetector {
    private var freeFallStart: Long? = null
    private var freeFallEndedAt: Long? = null
    private var impactAt: Long? = null
    private var stillSince: Long? = null

    fun sample(g: Double, t: Long): Boolean {
        val ffStart = freeFallStart
        if (g < FREE_FALL_G) {
            if (ffStart == null) freeFallStart = t
        } else if (ffStart != null) {
            if (t - ffStart >= FREE_FALL_MS) freeFallEndedAt = t
            freeFallStart = null
        }

        val impact = impactAt
        if (impact == null) {
            val ffEnd = freeFallEndedAt
            val afterFall = ffEnd != null && t - ffEnd <= 1_000 && g >= IMPACT_G
            if (afterFall || g >= HARD_IMPACT_G) {
                impactAt = t
                stillSince = null
                freeFallEndedAt = null
            }
            return false
        }

        // Let the bounce settle, then the phone must stay still for a few seconds.
        if (t - impact < SETTLE_MS) return false
        if (abs(g - 1.0) > STILL_TOLERANCE_G) {
            if (t - impact > SETTLE_MS + 2_000) clear() else stillSince = null
            return false
        }
        val still = stillSince ?: t.also { stillSince = it }
        if (t - still >= STILL_MS) {
            clear()
            return true
        }
        return false
    }

    private fun clear() {
        impactAt = null
        stillSince = null
        freeFallEndedAt = null
    }

    companion object {
        const val FREE_FALL_G = 0.45
        const val FREE_FALL_MS = 100L
        const val IMPACT_G = 2.3
        const val HARD_IMPACT_G = 3.5
        const val SETTLE_MS = 1_500L
        const val STILL_TOLERANCE_G = 0.3
        const val STILL_MS = 4_000L
    }
}
