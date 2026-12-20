// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.data

import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberType

object PhoneNumbers {
    private val util: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }

    /** Turns anything the user typed or picked into +44… form, or null if it isn't a real number. */
    fun normalise(raw: String, region: String = "GB"): String? {
        val cleaned = raw.trim()
        if (cleaned.count { it.isDigit() } < 6) return null
        return try {
            val parsed = util.parse(cleaned, region.uppercase())
            if (!util.isValidNumber(parsed)) null else util.format(parsed, PhoneNumberFormat.E164)
        } catch (_: NumberParseException) {
            null
        }
    }

    /** True when the number is known to be a landline, which usually can't receive texts. */
    fun looksLikeLandline(e164: String): Boolean = try {
        util.getNumberType(util.parse(e164, null)) == PhoneNumberType.FIXED_LINE
    } catch (_: NumberParseException) {
        false
    }

    /** Friendly form for display, e.g. 07700 900123 for UK numbers. */
    fun display(e164: String, region: String = "GB"): String = try {
        val parsed = util.parse(e164, region.uppercase())
        if (parsed.countryCode == util.getCountryCodeForRegion(region.uppercase()))
            util.format(parsed, PhoneNumberFormat.NATIONAL)
        else util.format(parsed, PhoneNumberFormat.INTERNATIONAL)
    } catch (_: NumberParseException) {
        e164
    }

    /** Whether two numbers, in any format, are the same line. */
    fun same(a: String, b: String, region: String = "GB"): Boolean {
        val na = normalise(a, region) ?: return false
        val nb = normalise(b, region) ?: return false
        return na == nb
    }
}

enum class ReplyMeaning { YES, NO, OTHER }

object Replies {
    private val yesWords = setOf("yes", "y", "yeah", "yep", "yup", "ok", "okay", "accept", "accepted", "sure", "agreed", "aye")
    private val noWords = setOf("no", "n", "nope", "nah", "stop", "decline", "declined", "refuse")

    fun meaning(body: String): ReplyMeaning {
        val words = body.lowercase()
            .replace(Regex("[^a-z ]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > 6) return ReplyMeaning.OTHER
        val first = words.first()
        return when {
            first in yesWords -> ReplyMeaning.YES
            first in noWords -> ReplyMeaning.NO
            else -> ReplyMeaning.OTHER
        }
    }
}
