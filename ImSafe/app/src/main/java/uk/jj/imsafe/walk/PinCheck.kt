// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.walk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.jj.imsafe.ImSafeApp

enum class PinResult { OK, DURESS, WRONG }

object PinCheck {
    /** Checks the real PIN, then the danger PIN. Runs off the main thread because it's deliberately slow. */
    suspend fun verify(pin: String): PinResult = withContext(Dispatchers.Default) {
        val g = ImSafeApp.graph
        // Both are always worked out, so neither answer takes noticeably longer than the other.
        val real = g.pin.check(pin)
        val danger = g.duressPin.isSet && g.duressPin.check(pin)
        if (real && danger) {
            // Saved by an earlier version. It could only ever act as a normal cancel, so it's switched
            // off rather than left looking as if it works. Settings says so.
            g.duressPin.clear()
            g.settings.update { it.copy(dangerPinClash = true) }
        }
        when {
            real -> PinResult.OK
            danger -> PinResult.DURESS
            else -> PinResult.WRONG
        }
    }
}
