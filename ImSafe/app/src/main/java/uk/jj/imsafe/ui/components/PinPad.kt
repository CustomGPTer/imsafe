// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.imsafe.ui.theme.Safety

/** Dots that show how many digits are in, with a shake when [errorKey] changes. */
@Composable
fun PinDots(length: Int, max: Int = 8, shown: Int = 4, errorKey: Int = 0) {
    val shake = remember { Animatable(0f) }
    LaunchedEffect(errorKey) {
        if (errorKey > 0) {
            for (x in listOf(14f, -12f, 9f, -6f, 3f, 0f)) shake.animateTo(x, tween(45))
        }
    }
    val count = maxOf(shown, length).coerceAtMost(max)
    Row(
        Modifier.offset { IntOffset(shake.value.dp.roundToPx(), 0) }.semantics { contentDescription = "$length digits entered" },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        repeat(count) { i ->
            val filled = i < length
            Box(
                Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(if (filled) MaterialTheme.colorScheme.onSurface else Safety.colors.card)
                    .border(1.5.dp, if (filled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline, CircleShape),
            )
        }
    }
}

@Composable
fun PinPad(onDigit: (Char) -> Unit, onBackspace: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val rows = listOf("123", "456", "789", " 0<")
    Column(modifier.widthIn(max = 340.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (ch in row) {
                    when (ch) {
                        ' ' -> Spacer(Modifier.size(76.dp))
                        '<' -> Key(onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onBackspace()
                        }, label = "Delete") {
                            Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = null, modifier = Modifier.size(24.dp))
                        }
                        else -> Key(onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onDigit(ch)
                        }, label = ch.toString()) {
                            Text(ch.toString(), style = MaterialTheme.typography.headlineMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Key(onClick: () -> Unit, label: String, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(76.dp)
            .clip(CircleShape)
            .background(Safety.colors.card)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        // The keys are always on the card colour, so the digits always use the matching text colour.
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content,
        )
    }
}

/**
 * Enter a new PIN twice, then [save] it. [save] runs off the main thread and gives a reason if the
 * PIN can't be used, which is shown before starting again. [onSaved] is called once it's stored.
 */
@Composable
fun NewPinEntry(save: (String) -> String?, onSaved: () -> Unit, modifier: Modifier = Modifier) {
    val state = remember { NewPinState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (state.confirming.value) "Enter it again" else "Choose a PIN",
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            state.message.value ?: if (state.confirming.value) "Just to be sure." else "4 to 8 digits. You'll use it to cancel alerts.",
            style = MaterialTheme.typography.bodyMedium,
            color = if (state.message.value != null) Safety.colors.alert else Safety.colors.muted,
        )
        Spacer(Modifier.height(24.dp))
        PinDots(state.entry.value.length, errorKey = state.errors.intValue)
        Spacer(Modifier.height(28.dp))
        PinPad(
            onDigit = { d ->
                if (state.entry.value.length < 8 && !state.saving.value) state.entry.value += d
                state.message.value = null
            },
            onBackspace = { if (!state.saving.value) state.entry.value = state.entry.value.dropLast(1) },
        )
        Spacer(Modifier.height(18.dp))
        val canGo = state.entry.value.length >= 4
        PrimaryButton(
            if (state.confirming.value) "Confirm PIN" else "Next",
            enabled = canGo,
            onClick = {
                if (!state.confirming.value) {
                    state.first.value = state.entry.value
                    state.entry.value = ""
                    state.confirming.value = true
                } else if (state.entry.value == state.first.value) {
                    val pin = state.entry.value
                    state.saving.value = true
                    scope.launch {
                        val problem = withContext(Dispatchers.Default) { save(pin) }
                        state.saving.value = false
                        if (problem == null) onSaved() else state.restart(problem)
                    }
                } else state.restart("Those didn't match. Start again.")
            },
            busy = state.saving.value,
            modifier = Modifier.widthIn(max = 340.dp),
        )
    }
}

private class NewPinState {
    val entry = androidx.compose.runtime.mutableStateOf("")
    val first = androidx.compose.runtime.mutableStateOf("")
    val confirming = androidx.compose.runtime.mutableStateOf(false)
    val message = androidx.compose.runtime.mutableStateOf<String?>(null)
    val errors = androidx.compose.runtime.mutableIntStateOf(0)
    val saving = androidx.compose.runtime.mutableStateOf(false)

    fun restart(why: String) {
        errors.intValue++
        message.value = why
        entry.value = ""
        first.value = ""
        confirming.value = false
    }
}

