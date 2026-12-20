// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.components

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.launch
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.walk.PinCheck
import uk.jj.imsafe.walk.PinResult
import uk.jj.imsafe.ui.theme.Safety

/**
 * PIN entry used wherever a walk or alert is stopped. A wrong PIN shakes and clears.
 * The danger PIN is reported as [PinResult.DURESS]; the screen must then look exactly as if it worked.
 */
@Composable
fun PinPrompt(
    title: String,
    subtitle: String,
    onResult: (PinResult) -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    allowFingerprint: Boolean = true,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entry by remember { mutableStateOf("") }
    var errors by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    val fingerprint = allowFingerprint && ImSafeApp.graph.settings.value.fingerprintCancel &&
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    fun submit() {
        if (entry.length < 4 || checking) return
        checking = true
        val pin = entry
        scope.launch {
            val r = PinCheck.verify(pin)
            checking = false
            entry = ""
            if (r == PinResult.WRONG) errors++ else onResult(r)
        }
    }

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = textColor, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(
            if (errors > 0) "That's not your PIN. Try again." else subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = if (errors > 0) Safety.colors.alert else textColor.copy(alpha = 0.75f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        PinDots(entry.length, errorKey = errors)
        Spacer(Modifier.height(20.dp))
        PinPad(
            onDigit = { d -> if (entry.length < 8 && !checking) entry += d },
            onBackspace = { if (!checking) entry = entry.dropLast(1) },
        )
        Spacer(Modifier.height(14.dp))
        PrimaryButton("OK", onClick = { submit() }, enabled = entry.length >= 4, busy = checking, modifier = Modifier.widthIn(max = 340.dp))
        if (fingerprint) {
            Spacer(Modifier.height(4.dp))
            SecondaryButton("Use fingerprint", icon = Icons.Rounded.Fingerprint, modifier = Modifier.widthIn(max = 340.dp), onClick = {
                val activity = context.findActivity() as? FragmentActivity ?: return@SecondaryButton
                val prompt = BiometricPrompt(
                    activity, ContextCompat.getMainExecutor(activity),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            onResult(PinResult.OK)
                        }
                    },
                )
                prompt.authenticate(
                    BiometricPrompt.PromptInfo.Builder()
                        .setTitle("Confirm it's you")
                        .setNegativeButtonText("Use PIN")
                        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                        .build(),
                )
            })
        }
    }
}
