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
        when {
            g.pin.check(pin) -> PinResult.OK
            g.duressPin.isSet && g.duressPin.check(pin) -> PinResult.DURESS
            else -> PinResult.WRONG
        }
    }
}
