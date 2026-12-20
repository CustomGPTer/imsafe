// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.data

import android.content.Context
import kotlinx.serialization.Serializable
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

const val MAX_CONTACTS = 5

class ContactsRepo(private val store: JsonStore<ContactList>) {
    val flow = store.flow
    val all: List<Contact> get() = store.value.contacts

    fun get(id: String): Contact? = all.firstOrNull { it.id == id }

    fun add(name: String, number: String): Contact? {
        if (all.size >= MAX_CONTACTS) return null
        if (all.any { it.number == number }) return null
        val c = Contact(id = UUID.randomUUID().toString(), name = name.trim(), number = number)
        store.update { it.copy(contacts = it.contacts + c) }
        return c
    }

    fun update(contact: Contact) = store.update { list ->
        list.copy(contacts = list.contacts.map { if (it.id == contact.id) contact else it })
    }

    fun remove(id: String) = store.update { list -> list.copy(contacts = list.contacts.filterNot { it.id == id }) }

    fun move(id: String, delta: Int) = store.update { list ->
        val items = list.contacts.toMutableList()
        val from = items.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in items.indices) return@update list
        val item = items.removeAt(from)
        items.add(to, item)
        list.copy(contacts = items)
    }

    fun markInvited(id: String, now: Long) = edit(id) {
        it.copy(status = ContactStatus.WAITING, invitedAt = now, answeredAt = null, acceptedBy = null)
    }

    fun markAccepted(id: String, by: AcceptedBy, now: Long) = edit(id) {
        it.copy(status = ContactStatus.ACCEPTED, acceptedBy = by, answeredAt = now)
    }

    fun markDeclined(id: String, now: Long) = edit(id) {
        it.copy(status = ContactStatus.DECLINED, acceptedBy = null, answeredAt = now)
    }

    fun byNumber(number: String, region: String): Contact? =
        all.firstOrNull { PhoneNumbers.same(it.number, number, region) }

    private fun edit(id: String, f: (Contact) -> Contact) = store.update { list ->
        list.copy(contacts = list.contacts.map { if (it.id == id) f(it) else it })
    }
}

/** Contacts who get alerts and shares: everyone except people who said no. */
fun List<Contact>.reachable(): List<Contact> = filter { it.status != ContactStatus.DECLINED }

class SettingsRepo(private val store: JsonStore<Settings>) {
    val flow = store.flow
    val value: Settings get() = store.value
    fun update(f: (Settings) -> Settings) = store.update(f)
    fun markHelpSeen(key: String) = store.update { it.copy(helpSeen = it.helpSeen + key) }
}

class OutboxRepo(private val store: JsonStore<Outbox>) {
    val flow = store.flow
    val all: List<OutgoingSms> get() = store.value.messages

    fun get(id: String) = all.firstOrNull { it.id == id }

    fun put(msg: OutgoingSms) = store.update { box ->
        val others = box.messages.filterNot { it.id == msg.id }
        // Keep the newest 300 messages; older ones are only history.
        box.copy(messages = (others + msg).sortedBy { it.createdAt }.takeLast(300))
    }

    fun edit(id: String, f: (OutgoingSms) -> OutgoingSms): OutgoingSms? {
        var result: OutgoingSms? = null
        store.update { box ->
            box.copy(messages = box.messages.map { if (it.id == id) f(it).also { n -> result = n } else it })
        }
        return result
    }

    fun forShare(shareId: String) = all.filter { it.shareId == shareId }
}

class ShareRepo(private val store: JsonStore<ShareLog>) {
    val flow = store.flow
    val all: List<Share> get() = store.value.shares
    fun get(id: String) = all.firstOrNull { it.id == id }
    fun put(share: Share) = store.update { log ->
        val others = log.shares.filterNot { it.id == share.id }
        log.copy(shares = (others + share).sortedBy { it.createdAt }.takeLast(100))
    }
    fun edit(id: String, f: (Share) -> Share): Share? {
        var result: Share? = null
        store.update { log -> log.copy(shares = log.shares.map { if (it.id == id) f(it).also { n -> result = n } else it }) }
        return result
    }
}

@Serializable
data class PinRecord(val salt: String = "", val hash: String = "", val iterations: Int = 0)

class PinStore(private val store: JsonStore<PinRecord>) {
    val isSet: Boolean get() = store.value.hash.isNotEmpty()

    fun clear() = store.update { PinRecord() }

    fun set(pin: String) {
        require(isValid(pin))
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        store.update { PinRecord(salt.toHex(), derive(pin, salt, ITERATIONS).toHex(), ITERATIONS) }
    }

    fun check(pin: String): Boolean {
        val rec = store.value
        if (rec.hash.isEmpty()) return false
        val candidate = derive(pin, rec.salt.fromHex(), rec.iterations).toHex()
        return constantTimeEquals(candidate, rec.hash)
    }

    companion object {
        private const val ITERATIONS = 120_000
        fun isValid(pin: String) = pin.length in 4..8 && pin.all { it.isDigit() }

        fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
            val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        }

        private fun constantTimeEquals(a: String, b: String): Boolean {
            if (a.length != b.length) return false
            var r = 0
            for (i in a.indices) r = r or (a[i].code xor b[i].code)
            return r == 0
        }

        fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
        fun String.fromHex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
}

class JourneyRepo(private val store: JsonStore<JourneyState>) {
    val flow = store.flow
    val current: Journey? get() = store.value.current

    fun start(j: Journey) = store.update { it.copy(current = j) }

    /** Changes the live journey; does nothing if there isn't one or the id has moved on. */
    fun edit(id: String, f: (Journey) -> Journey): Journey? {
        var out: Journey? = null
        store.update { st ->
            val c = st.current
            if (c == null || c.id != id) st else st.copy(current = f(c).also { out = it })
        }
        return out
    }

    /** Moves the live journey into history. */
    fun finish(id: String, reason: EndReason, now: Long): Journey? {
        var out: Journey? = null
        store.update { st ->
            val c = st.current
            if (c == null || c.id != id) st else {
                val ended = c.copy(phase = Phase.ENDED, endedAt = now, endReason = reason)
                out = ended
                st.copy(current = null, history = (st.history + ended).takeLast(50))
            }
        }
        return out
    }
}

/** One place that owns every store, created once by the Application. */
class Graph(context: Context) {
    private val dir = File(context.filesDir, "data")
    val settings = SettingsRepo(JsonStore(File(dir, "settings.json"), Settings.serializer()) { Settings() })
    val contacts = ContactsRepo(JsonStore(File(dir, "contacts.json"), ContactList.serializer()) { ContactList() })
    val outbox = OutboxRepo(JsonStore(File(dir, "outbox.json"), Outbox.serializer()) { Outbox() })
    val shares = ShareRepo(JsonStore(File(dir, "shares.json"), ShareLog.serializer()) { ShareLog() })
    val pin = PinStore(JsonStore(File(dir, "pin.json"), PinRecord.serializer()) { PinRecord() })
    /** The second PIN that looks like it cancels but sends a hidden alert. */
    val duressPin = PinStore(JsonStore(File(dir, "duress.json"), PinRecord.serializer()) { PinRecord() })
    val journeys = JourneyRepo(JsonStore(File(dir, "journey.json"), JourneyState.serializer()) { JourneyState() })
    val photosDir = File(context.filesDir, "photos").apply { mkdirs() }
}
