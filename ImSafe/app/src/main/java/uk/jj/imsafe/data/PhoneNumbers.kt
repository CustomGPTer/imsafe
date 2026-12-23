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

enum class ReplyMeaning { YES, NO, UNCLEAR, OTHER }

/**
 * Reads the answer to an invite. Only a plain yes or no counts. Something that merely starts like
 * one ("OK, but I can't", "No problem") is UNCLEAR and never changes who gets an alert.
 */
object Replies {
    private val yesWords = setOf("yes", "y", "yeah", "yep", "yup", "aye", "accept", "accepted", "agreed")
    private val noWords = setOf("no", "n", "nope", "nah", "stop", "decline", "declined", "refuse")
    private val maybeWords = setOf("ok", "okay", "sure", "fine", "alright")
    private val yesPhrases = setOf("i accept", "i agree", "i do", "yes i do", "ok yes", "okay yes", "sure yes", "yes no problem")
    private val noPhrases = setOf("i decline", "id rather not", "rather not", "please stop", "no id rather not", "no i would rather not")
    /** Words that can follow a plain answer without changing it. */
    private val polite = setOf("please", "thanks", "thank", "you", "ta", "cheers", "of", "course", "x", "xx", "xxx")
    private val yesExtra = polite + setOf("i", "accept", "agree", "thats", "that", "is", "ok", "okay", "fine", "happy", "to", "definitely")
    private val noExtra = polite + setOf("sorry")

    fun meaning(body: String): ReplyMeaning {
        val words = body.lowercase()
            .replace(Regex("['\u2019]"), "")
            .replace(Regex("[^a-z ]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > 6) return ReplyMeaning.OTHER
        val all = words.joinToString(" ")
        val first = words.first()
        val rest = words.drop(1)
        return when {
            all in yesPhrases || (first in yesWords && rest.all { it in yesExtra }) -> ReplyMeaning.YES
            all in noPhrases || (first in noWords && rest.all { it in noExtra }) -> ReplyMeaning.NO
            first in yesWords || first in noWords || first in maybeWords -> ReplyMeaning.UNCLEAR
            else -> ReplyMeaning.OTHER
        }
    }
}
