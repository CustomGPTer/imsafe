// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.data

/**
 * Keeps edited wording useful: which fields each message can fill in, what it can't do without,
 * and what to send if saved wording would leave a contact with nothing to go on.
 */
object Wording {
    private val always = setOf("name", "contact", "time")

    /** The fields that mean something in each kind of message. */
    fun fields(kind: SmsKind): Set<String> = always + when (kind) {
        SmsKind.PHOTO -> setOf("location", "battery", "photonote")
        SmsKind.TAXI -> setOf("location", "battery", "plate", "photonote")
        SmsKind.PHOTO_LINK -> setOf("link")
        SmsKind.INVITE, SmsKind.HOME_SAFE, SmsKind.ALL_CLEAR -> emptySet()
        SmsKind.SET_OFF -> setOf("location", "battery", "due", "dest")
        SmsKind.ALERT -> setOf("location", "battery", "reason", "due", "dest")
        SmsKind.UPDATE, SmsKind.DURESS, SmsKind.LOCATION_FOLLOW_UP -> setOf("location", "battery", "due", "dest")
        SmsKind.BATTERY -> setOf("location", "battery", "due", "dest")
    }

    /** The one field each message is pointless without. */
    private fun essential(kind: SmsKind): String? = when (kind) {
        SmsKind.PHOTO_LINK -> "link"
        SmsKind.PHOTO, SmsKind.TAXI, SmsKind.ALERT, SmsKind.UPDATE, SmsKind.DURESS, SmsKind.BATTERY, SmsKind.LOCATION_FOLLOW_UP -> "location"
        else -> null
    }

    private fun ownWords(template: String) = template.replace(Regex("\\{[^{}]*\\}"), " ").count { it.isLetter() }

    /** Fields in [template] that this kind of message leaves blank. */
    fun unused(kind: SmsKind, template: String): List<Token> =
        Templates.tokens.filter { "{${it.key}}" in template && it.key !in fields(kind) }

    /** Why [template] can't be saved for [kind], or null if it's fine. */
    fun problem(kind: SmsKind, template: String): String? {
        val need = essential(kind)
        return when {
            ownWords(template) < 3 -> "Add a few words of your own, so your contact knows what the message is about."
            need != null && "{$need}" !in template ->
                "This message needs {$need}, or your contact won't get the ${if (need == "link") "photo link" else "location"}."
            else -> null
        }
    }

    /** Wording that can always be sent: anything saved earlier that would leave out what matters is put right. */
    fun safe(kind: SmsKind, template: String): String {
        if (kind == SmsKind.LOCATION_FOLLOW_UP || problem(kind, template) == null) return template
        if (ownWords(template) < 3) return standard(kind) ?: template
        return template.trimEnd() + " {" + essential(kind) + "}"
    }

    private fun standard(kind: SmsKind): String? {
        val w = MessageWording()
        return when (kind) {
            SmsKind.PHOTO -> w.photo
            SmsKind.TAXI -> w.taxi
            SmsKind.PHOTO_LINK -> w.photoLink
            SmsKind.INVITE -> w.invite
            SmsKind.SET_OFF -> w.setOff
            SmsKind.HOME_SAFE -> w.homeSafe
            SmsKind.ALERT -> w.alert
            SmsKind.UPDATE -> w.update
            SmsKind.ALL_CLEAR -> w.allClear
            SmsKind.DURESS -> w.duress
            SmsKind.BATTERY -> w.battery
            SmsKind.LOCATION_FOLLOW_UP -> null
        }
    }
}
