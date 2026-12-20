// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.data

import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Small, crash-safe store for one JSON document. Every write goes through
 * [AtomicFile], so a power cut mid-write never leaves a half-written file.
 * Reads happen once at start-up; after that the in-memory copy is the truth.
 */
class JsonStore<T>(
    file: File,
    private val serializer: KSerializer<T>,
    private val default: () -> T,
) {
    private val atomic = AtomicFile(file)
    private val lock = Any()
    private val state: MutableStateFlow<T> = MutableStateFlow(load())

    val flow: StateFlow<T> = state.asStateFlow()
    val value: T get() = state.value

    private fun load(): T = try {
        if (!atomic.baseFile.exists()) default()
        else json.decodeFromString(serializer, atomic.readFully().decodeToString())
    } catch (_: Exception) {
        default()
    }

    fun update(transform: (T) -> T): T = synchronized(lock) {
        val next = transform(state.value)
        if (next != state.value) {
            write(next)
            state.value = next
        }
        next
    }

    private fun write(value: T) {
        atomic.baseFile.parentFile?.mkdirs()
        val out = atomic.startWrite()
        try {
            out.write(json.encodeToString(serializer, value).encodeToByteArray())
            atomic.finishWrite(out)
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
    }

    companion object {
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }
    }
}
