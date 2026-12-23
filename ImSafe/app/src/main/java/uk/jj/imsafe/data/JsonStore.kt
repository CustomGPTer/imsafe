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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * Small, crash-safe store for one JSON document. Every write goes through
 * [AtomicFile], so a power cut mid-write never leaves a half-written file.
 * Reads happen once at start-up; after that the in-memory copy is the truth.
 *
 * A file that exists but can't be read is not the same as a first launch: it's copied aside
 * before anything can replace it, whatever can be read is kept, and [onDamaged] is told.
 */
class JsonStore<T>(
    private val file: File,
    private val serializer: KSerializer<T>,
    private val onDamaged: (File) -> Unit = {},
    private val default: () -> T,
) {
    private val atomic = AtomicFile(file)
    private val lock = Any()
    private val state: MutableStateFlow<T> = MutableStateFlow(load())

    val flow: StateFlow<T> = state.asStateFlow()
    val value: T get() = state.value

    private fun load(): T {
        // AtomicFile keeps an unfinished or previous copy next to the main file, so ask it, not the disk.
        val bytes = try {
            atomic.readFully()
        } catch (_: java.io.FileNotFoundException) {
            if (!file.exists()) return default()
            return damaged(null, default())
        } catch (_: Exception) {
            return damaged(null, default())
        }
        val text = bytes.decodeToString()
        return try {
            json.decodeFromString(serializer, text)
        } catch (_: Exception) {
            damaged(bytes, salvage(text) ?: default())
        }
    }

    /**
     * Keeps the damaged file under another name, so a later save can never wipe it out, then
     * carries on with what could be read.
     */
    private fun damaged(bytes: ByteArray?, rescued: T): T {
        try {
            val copy = File(file.parentFile, file.name + ".damaged-" + System.currentTimeMillis())
            if (bytes != null) copy.writeBytes(bytes) else file.copyTo(copy, overwrite = true)
            write(rescued)
        } catch (_: Exception) {
        }
        onDamaged(file)
        return rescued
    }

    /** Keeps every part of the document that can still be read; null when it isn't JSON at all. */
    private fun salvage(text: String): T? {
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return null
        fun reads(o: Map<String, JsonElement>) = try {
            json.decodeFromJsonElement(serializer, JsonObject(o)); true
        } catch (_: Exception) {
            false
        }
        val good = LinkedHashMap<String, JsonElement>()
        for ((k, v) in root) {
            if (reads(mapOf(k to v))) good[k] = v
            else if (v is JsonArray) good[k] = JsonArray(v.filter { reads(mapOf(k to JsonArray(listOf(it)))) })
        }
        return try {
            json.decodeFromJsonElement(serializer, JsonObject(good))
        } catch (_: Exception) {
            null
        }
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
