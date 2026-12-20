// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.capture

/**
 * Picks the most likely UK number plate out of text read from a photo.
 * Handles the common misreads between letters and digits (O/0, I/1, S/5, B/8, Z/2, G/6).
 */
object PlateFinder {
    private val toLetter = mapOf('0' to 'O', '1' to 'I', '5' to 'S', '8' to 'B', '2' to 'Z', '6' to 'G', '4' to 'A', '7' to 'T')
    private val toDigit = mapOf('O' to '0', 'Q' to '0', 'D' to '0', 'I' to '1', 'L' to '1', 'S' to '5', 'B' to '8', 'Z' to '2', 'G' to '6', 'A' to '4', 'T' to '7')

    // L = letter, D = digit. Current style first, then older styles.
    private val shapes = listOf(
        "LLDDLLL" to intArrayOf(4),        // AB12 CDE (2001 onwards)
        "LDDDLLL" to intArrayOf(4),        // A123 BCD (1983-2001)
        "LDDLLL" to intArrayOf(3),         // A12 BCD
        "LDLLL" to intArrayOf(2),          // A1 BCD
        "LLLDDDL" to intArrayOf(3),        // ABC 123D (1963-1983)
        "LLLDDL" to intArrayOf(3),         // ABC 12D
    )

    fun find(lines: List<String>): String? {
        val candidates = LinkedHashSet<String>()
        for (line in lines) {
            val tokens = line.uppercase().split(Regex("[^A-Z0-9]+")).filter { it.isNotEmpty() }
            for (i in tokens.indices) {
                candidates += tokens[i]
                if (i + 1 < tokens.size) candidates += tokens[i] + tokens[i + 1]
                val t = tokens[i]
                if (t.length > 7) for (len in 5..7) for (start in 0..t.length - len) candidates += t.substring(start, start + len)
            }
        }
        // Prefer exact matches over corrected ones, and current-style plates over older ones.
        for ((shape, spaces) in shapes) {
            candidates.firstOrNull { matches(it, shape) }?.let { return format(it, spaces) }
        }
        // Corrections only for full-length plates that already contain a digit, to avoid reading words as plates.
        for ((shape, spaces) in shapes.filter { it.first.length == 7 }) {
            for (c in candidates) {
                if (c.length != shape.length || c.none { it.isDigit() }) continue
                val fixed = correct(c, shape) ?: continue
                return format(fixed, spaces)
            }
        }
        return null
    }

    private fun matches(s: String, shape: String): Boolean =
        s.length == shape.length && s.indices.all { i ->
            if (shape[i] == 'L') s[i] in 'A'..'Z' else s[i] in '0'..'9'
        }

    private fun correct(s: String, shape: String): String? {
        val out = StringBuilder()
        var changes = 0
        for (i in s.indices) {
            val c = s[i]
            if (shape[i] == 'L') {
                when {
                    c in 'A'..'Z' -> out.append(c)
                    toLetter[c] != null -> { out.append(toLetter.getValue(c)); changes++ }
                    else -> return null
                }
            } else {
                when {
                    c in '0'..'9' -> out.append(c)
                    toDigit[c] != null -> { out.append(toDigit.getValue(c)); changes++ }
                    else -> return null
                }
            }
        }
        // More than two corrections means it was probably not a plate at all.
        return if (changes in 1..2) out.toString() else null
    }

    private fun format(s: String, spaces: IntArray): String {
        val sb = StringBuilder(s)
        for (pos in spaces.sortedDescending()) if (pos in 1 until sb.length) sb.insert(pos, ' ')
        return sb.toString()
    }
}
