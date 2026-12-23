// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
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
        // A newer location update replaces one to the same person that never left the phone.
        val others = box.messages.filterNot { it.id == msg.id || (msg.kind == SmsKind.UPDATE && it.replacedBy(msg)) }
        // Only finished messages are history, so only they're trimmed. Anything still waiting stays.
        val (waiting, finished) = (others + msg).partition { it.waiting() }
        box.copy(messages = (finished.sortedBy { it.createdAt }.takeLast(KEEP_FINISHED) + waiting).sortedBy { it.createdAt })
    }

    private fun OutgoingSms.replacedBy(newer: OutgoingSms) = kind == SmsKind.UPDATE && shareId == newer.shareId &&
        contactId == newer.contactId && number == newer.number && createdAt <= newer.createdAt && !everSent &&
        (state == SmsState.QUEUED || state == SmsState.FAILED || state == SmsState.NO_PERMISSION)

    private fun OutgoingSms.waiting() = !superseded && System.currentTimeMillis() - createdAt < WAIT_MS &&
        (state == SmsState.QUEUED || state == SmsState.FAILED || state == SmsState.SENDING || state == SmsState.NO_PERMISSION)

    /** Saves several messages in one go, so either all of them are waiting or none are. */
    fun putAll(list: List<OutgoingSms>) = store.update { box -> box.copy(messages = (box.messages + list).sortedBy { it.createdAt }) }

    /**
     * Marks messages that are no longer true, so they never go out late. One the phone is already
     * sending is left to finish, but won't be tried again.
     */
    fun supersede(shareId: String, kinds: Set<SmsKind>) = store.update { box ->
        box.copy(messages = box.messages.map {
            if (it.shareId != shareId || it.kind !in kinds || it.superseded) it
            else when (it.state) {
                SmsState.QUEUED, SmsState.FAILED, SmsState.NO_PERMISSION -> it.copy(state = SmsState.CANCELLED, superseded = true)
                SmsState.SENDING -> it.copy(superseded = true)
                else -> it
            }
        })
    }

    fun edit(id: String, f: (OutgoingSms) -> OutgoingSms): OutgoingSms? {
        var result: OutgoingSms? = null
        store.update { box ->
            box.copy(messages = box.messages.map { if (it.id == id) f(it).also { n -> result = n } else it })
        }
        return result
    }

    fun forShare(shareId: String) = all.filter { it.shareId == shareId }

    private companion object {
        const val KEEP_FINISHED = 300
        const val WAIT_MS = 24L * 60 * 60 * 1000
    }
}

class ShareRepo(private val store: JsonStore<ShareLog>) {
    val flow = store.flow
    val all: List<Share> get() = store.value.shares
    fun get(id: String) = all.firstOrNull { it.id == id }
    fun put(share: Share) = store.update { log ->
        val others = log.shares.filterNot { it.id == share.id }
        // The limit is for finished entries only. One with an upload still to do, or with its photo
        // still on this phone, always stays, so no photo is left that History doesn't show.
        val (keep, finished) = (others + share).partition { it.linkPending || it.photoPath?.let { p -> File(p).exists() } == true }
        log.copy(shares = (finished.sortedBy { it.createdAt }.takeLast(100) + keep).sortedBy { it.createdAt })
    }

    /** Gives photos with no history entry one of their own, so they can be found again. */
    fun recoverOrphans(dir: File, now: Long = System.currentTimeMillis()) {
        val known = all.mapNotNull { it.photoPath }.toSet()
        dir.listFiles().orEmpty()
            .filter { it.isFile && it.length() > 0 && it.absolutePath !in known && now - it.lastModified() > 10 * 60_000L }
            .forEach { f ->
                put(Share(id = UUID.randomUUID().toString(), kind = ShareKind.PHOTO, createdAt = f.lastModified(), photoPath = f.absolutePath, recovered = true, locationSearchEnded = true))
            }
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
    val hidden: Journey? get() = store.value.hidden

    init {
        // Earlier versions kept a danger-PIN alert in the same place as the walk.
        store.update { if (it.current?.phase == Phase.DURESS) it.copy(current = null, hidden = it.current) else it }
    }

    /** Starts [j] unless something is already running. True if it started. */
    fun start(j: Journey): Boolean {
        var started = false
        store.update { if (it.current != null) it.also { started = false } else it.copy(current = j).also { started = true } }
        return started
    }

    /**
     * Sets [secret] running out of sight. With [keep], the walk on screen carries on, changed by
     * [visible]; otherwise it's gone, as if it had been ended.
     */
    fun hide(secret: Journey, keep: Boolean, visible: (Journey) -> Journey) = store.update { st ->
        val earlier = st.hidden?.takeIf { it.id != secret.id && !it.shadow }
        st.copy(
            current = if (keep) st.current?.let(visible) else null, hidden = secret,
            history = if (earlier == null) st.history else (st.history + earlier.finished(EndReason.DURESS, System.currentTimeMillis())).takeLast(50),
        )
    }

    fun editHidden(id: String, f: (Journey) -> Journey): Journey? {
        var out: Journey? = null
        store.update { st ->
            val h = st.hidden
            if (h == null || h.id != id) st else st.copy(hidden = f(h).also { out = it })
        }
        return out
    }

    fun finishHidden(id: String, now: Long) = store.update { st ->
        val h = st.hidden
        if (h == null || h.id != id) st else st.copy(hidden = null, history = (st.history + h.finished(EndReason.DURESS, now)).takeLast(50))
    }

    private fun Journey.finished(reason: EndReason, now: Long) = copy(phase = Phase.ENDED, endedAt = now, endReason = reason)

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
                val ended = c.finished(reason, now)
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
    private val damageMarks = File(dir, "damaged.txt")

    /** Names of stores that couldn't be read, until the user has been told. Survives a restart. */
    private val _damaged = MutableStateFlow(
        try { if (damageMarks.exists()) damageMarks.readLines().filter { it.isNotBlank() }.toSet() else emptySet() } catch (_: Exception) { emptySet() },
    )
    val damaged: StateFlow<Set<String>> = _damaged.asStateFlow()

    private fun noteDamage(file: File) {
        _damaged.value += file.name.removeSuffix(".json")
        try { damageMarks.writeText(_damaged.value.joinToString("\n")) } catch (_: Exception) { }
    }

    fun damageSeen() {
        _damaged.value = emptySet()
        damageMarks.delete()
    }

    private fun <T> store(name: String, serializer: KSerializer<T>, default: () -> T) =
        JsonStore(File(dir, "$name.json"), serializer, ::noteDamage, default)

    val settings = SettingsRepo(store("settings", Settings.serializer()) { Settings() })
    val contacts = ContactsRepo(store("contacts", ContactList.serializer()) { ContactList() })
    val outbox = OutboxRepo(store("outbox", Outbox.serializer()) { Outbox() })
    val shares = ShareRepo(store("shares", ShareLog.serializer()) { ShareLog() })
    val pin = PinStore(store("pin", PinRecord.serializer()) { PinRecord() })
    /** The second PIN that looks like it cancels but sends a hidden alert. */
    val duressPin = PinStore(store("duress", PinRecord.serializer()) { PinRecord() })
    val journeys = JourneyRepo(store("journey", JourneyState.serializer()) { JourneyState() })
    val photosDir = File(context.filesDir, "photos").apply { mkdirs() }

    /**
     * Sets the normal PIN. False, with nothing changed, if it's the same as the danger PIN: the
     * danger PIN would then only ever act as a normal cancel. Slow on purpose, so not for the main thread.
     */
    fun setPin(p: String): Boolean {
        if (duressPin.isSet && duressPin.check(p)) return false
        pin.set(p)
        return true
    }

    /** Sets the danger PIN. False, with nothing changed, if it's the same as the normal PIN. */
    fun setDangerPin(p: String): Boolean {
        if (pin.check(p)) return false
        duressPin.set(p)
        settings.update { it.copy(dangerPinClash = false) }
        return true
    }
}
