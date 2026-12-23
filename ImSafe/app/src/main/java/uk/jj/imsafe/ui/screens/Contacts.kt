// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.AcceptedBy
import uk.jj.imsafe.data.Contact
import uk.jj.imsafe.data.ContactStatus
import uk.jj.imsafe.data.MAX_CONTACTS
import uk.jj.imsafe.data.MessageValues
import uk.jj.imsafe.data.PhoneNumbers
import uk.jj.imsafe.data.SmsKind
import uk.jj.imsafe.data.Templates
import uk.jj.imsafe.sms.SmsSender
import uk.jj.imsafe.system.Need
import uk.jj.imsafe.ui.components.Avatar
import uk.jj.imsafe.ui.components.Divider
import uk.jj.imsafe.ui.components.GroupCard
import uk.jj.imsafe.ui.components.Notice
import uk.jj.imsafe.ui.components.Panel
import uk.jj.imsafe.ui.components.PermissionRow
import uk.jj.imsafe.ui.components.Pill
import uk.jj.imsafe.ui.components.PrimaryButton
import uk.jj.imsafe.ui.components.QuietButton
import uk.jj.imsafe.ui.components.SecondaryButton
import uk.jj.imsafe.ui.components.SettingRow
import uk.jj.imsafe.ui.components.SmallButton
import uk.jj.imsafe.ui.components.TopBar
import uk.jj.imsafe.ui.components.rememberResumeTick
import uk.jj.imsafe.ui.theme.Safety

/** Opens the phone's own contact picker for a phone number. No contacts permission needed. */
class PickPhone : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: Context, input: Unit) =
        Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}

data class Picked(val name: String, val number: String)

fun readPicked(context: Context, uri: Uri): Picked? = try {
    context.contentResolver.query(
        uri,
        arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
        null, null, null,
    )?.use { c ->
        if (c.moveToFirst()) Picked(c.getString(0).orEmpty(), c.getString(1).orEmpty()) else null
    }
} catch (_: Exception) {
    null
}

@Composable
fun statusLabel(c: Contact): Triple<String, androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color> {
    val s = Safety.colors
    return when (c.status) {
        ContactStatus.ACCEPTED -> Triple("Accepted", s.ok, s.okSoft)
        ContactStatus.WAITING -> Triple("Waiting for reply", s.warn, s.warnSoft)
        ContactStatus.DECLINED -> Triple("Said no", s.alert, s.alertSoft)
        ContactStatus.NOT_INVITED -> Triple("Not invited yet", s.muted, s.cardRaised)
    }
}

fun renderInvite(contact: Contact): String {
    val settings = ImSafeApp.graph.settings.value
    return Templates.render(
        settings.wording.invite,
        MessageValues(name = settings.userName, contactFirstName = contact.firstName, time = System.currentTimeMillis()),
    )
}

fun sendInvite(context: Context, contact: Contact) {
    SmsSender.queue(
        context,
        SmsSender.newMessage(contact.number, contact.name, contact.id, renderInvite(contact), SmsKind.INVITE),
    )
    ImSafeApp.graph.contacts.markInvited(contact.id, System.currentTimeMillis())
}

/** Shows the invite exactly as it will be sent, and only sends when the user taps Send. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InviteSheet(contact: Contact, onDone: () -> Unit) {
    val context = LocalContext.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val text = remember(contact) { renderInvite(contact) }
    ModalBottomSheet(onDismissRequest = onDone, sheetState = state, containerColor = Safety.colors.card) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 18.dp).navigationBarsPadding(),
        ) {
            Text("Invite ${contact.firstName}", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(6.dp))
            Text(
                "This is the text ${contact.firstName} will get from your number. Nothing is sent until you tap Send invite." +
                    (if (ImSafeApp.graph.settings.value.testMode()) " Test mode is on, but an invite is always real." else ""),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            Panel(color = Safety.colors.cardRaised) {
                Text(PhoneNumbers.display(contact.number), style = MaterialTheme.typography.labelMedium, color = Safety.colors.muted)
                Spacer(Modifier.height(6.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(14.dp))
            Notice(
                Icons.Rounded.MarkChatRead,
                "${contact.firstName} needs to accept",
                "They accept by replying YES. If they tell you in person instead, tap \"They've agreed\" on their contact. " +
                    "Until they accept they still get your messages, so nobody is missed.",
                tint = Safety.colors.warn, background = Safety.colors.warnSoft,
            )
            Spacer(Modifier.height(18.dp))
            PrimaryButton("Send invite", icon = Icons.AutoMirrored.Rounded.Send, onClick = {
                sendInvite(context, contact)
                onDone()
            })
            Spacer(Modifier.height(8.dp))
            QuietButton("Not now", onClick = onDone, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

/** Name and number form, used when adding and when editing. */
@Composable
fun ContactForm(
    initialName: String,
    initialNumber: String,
    actionLabel: String,
    onSave: (name: String, e164: String) -> String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val region = remember { ImSafeApp.instance.region() }
    var name by rememberSaveable { mutableStateOf(initialName) }
    var number by rememberSaveable { mutableStateOf(initialNumber) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(PickPhone()) { uri ->
        if (uri != null) readPicked(context, uri)?.let {
            if (it.name.isNotBlank()) name = it.name
            number = it.number
            error = null
        }
    }
    val normalised = PhoneNumbers.normalise(number, region)
    val landline = normalised != null && PhoneNumbers.looksLikeLandline(normalised)

    Column(modifier.fillMaxWidth()) {
        SecondaryButton("Choose from your contacts", icon = Icons.Rounded.Contacts, onClick = {
            try {
                picker.launch(Unit)
            } catch (_: Exception) {
                error = "This phone has no contacts app to pick from. Type the number instead."
            }
        })
        Spacer(Modifier.height(16.dp))
        Text("Or type it in", style = MaterialTheme.typography.labelMedium, color = Safety.colors.muted)
        Spacer(Modifier.height(8.dp))
        val fieldColors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = Safety.colors.card, focusedContainerColor = Safety.colors.card,
        )
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(40); error = null },
            label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp), colors = fieldColors,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = number, onValueChange = { number = it.take(24); error = null },
            label = { Text("Mobile number") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            leadingIcon = { Icon(Icons.Rounded.Dialpad, null) },
            shape = RoundedCornerShape(16.dp), colors = fieldColors,
            supportingText = {
                when {
                    error != null -> Text(error!!, color = Safety.colors.alert)
                    landline -> Text("This looks like a landline. Landlines usually can't get texts.", color = Safety.colors.warn)
                    number.isNotBlank() && normalised == null -> Text("That doesn't look like a full phone number yet.")
                    else -> Text("UK numbers can start 07. Numbers from abroad need the + code.")
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
        )
        Spacer(Modifier.height(14.dp))
        PrimaryButton(
            actionLabel,
            enabled = name.isNotBlank() && normalised != null,
            onClick = {
                val e164 = normalised ?: return@PrimaryButton
                error = onSave(name.trim(), e164)
            },
        )
    }
}

@Composable
fun AddContactScreen(onBack: () -> Unit, onAdded: (String) -> Unit) {
    val contacts = ImSafeApp.graph.contacts
    Scaffold(topBar = { TopBar("Add a contact", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).imePadding(),
        ) {
            Text(
                "Choose someone who'll pick up the phone, day or night. They don't need ImSafe themselves.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(18.dp))
            ContactForm("", "", "Add contact", onSave = { name, e164 ->
                when {
                    contacts.all.size >= MAX_CONTACTS -> "You already have $MAX_CONTACTS contacts, the most ImSafe allows."
                    contacts.all.any { it.number == e164 } -> "That number is already one of your contacts."
                    else -> {
                        val added = contacts.add(name, e164)
                        if (added == null) "Couldn't add that contact." else {
                            onAdded(added.id); null
                        }
                    }
                }
            })
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun ContactRow(
    c: Contact,
    rank: Int,
    count: Int,
    onOpen: () -> Unit,
    onMove: (Int) -> Unit,
    onInvite: () -> Unit,
    onAgreed: () -> Unit,
) {
    val (label, fg, bg) = statusLabel(c)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("$rank", style = MaterialTheme.typography.titleMedium, color = Safety.colors.muted, modifier = Modifier.width(22.dp))
            Avatar(c.initials, color = fg.takeIf { c.status != ContactStatus.NOT_INVITED } ?: MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(vertical = 2.dp)) {
                Text(c.name, style = MaterialTheme.typography.titleSmall)
                Text(PhoneNumbers.display(c.number), style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
                Spacer(Modifier.height(5.dp))
                Pill(label, fg, bg)
            }
            Column {
                IconButton(onClick = { onMove(-1) }, enabled = rank > 1, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.KeyboardArrowUp, "Move ${c.firstName} up")
                }
                IconButton(onClick = { onMove(1) }, enabled = rank < count, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Move ${c.firstName} down")
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 92.dp, end = 14.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (c.status) {
                ContactStatus.NOT_INVITED -> {
                    SmallButton("Send invite", onClick = onInvite)
                    SmallButton("They've agreed", outlined = true, onClick = onAgreed)
                }
                ContactStatus.WAITING -> {
                    SmallButton("They've agreed", onClick = onAgreed)
                    SmallButton("Send again", outlined = true, onClick = onInvite)
                }
                ContactStatus.DECLINED -> SmallButton("Ask again", outlined = true, onClick = onInvite)
                ContactStatus.ACCEPTED -> SmallButton("Details", outlined = true, onClick = onOpen)
            }
            if (c.status != ContactStatus.ACCEPTED) SmallButton("Edit", outlined = true, onClick = onOpen)
        }
    }
}

@Composable
fun ContactsScreen(
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (String) -> Unit,
    inviteId: String? = null,
    onInviteShown: () -> Unit = {},
) {
    val repo = ImSafeApp.graph.contacts
    val list by repo.flow.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val tick = rememberResumeTick()
    val readsReplies = remember(tick) { Need.RECEIVE_SMS.granted(context) }
    var inviting by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(inviteId) {
        if (inviteId != null) {
            inviting = inviteId
            onInviteShown()
        }
    }
    var agreeing by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(topBar = { TopBar("Contacts", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(
                "Up to $MAX_CONTACTS people, in the order you'd want them called. Use the arrows to change the order.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(14.dp))
            if (list.contacts.isEmpty()) {
                Panel {
                    Text("No contacts yet", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "ImSafe can't let anyone know until you add at least one person.",
                        style = MaterialTheme.typography.bodyMedium, color = Safety.colors.muted,
                    )
                }
            } else {
                GroupCard {
                    list.contacts.forEachIndexed { i, c ->
                        if (i > 0) Divider()
                        ContactRow(
                            c, rank = i + 1, count = list.contacts.size,
                            onOpen = { onOpen(c.id) },
                            onMove = { repo.move(c.id, it) },
                            onInvite = { inviting = c.id },
                            onAgreed = { agreeing = c.id },
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            if (list.contacts.size < MAX_CONTACTS) {
                PrimaryButton("Add a contact", icon = Icons.Rounded.Add, onClick = onAdd)
            } else {
                Text(
                    "You have the most contacts ImSafe allows. Remove one to add someone else.",
                    style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            if (!readsReplies && list.contacts.any { it.status == ContactStatus.WAITING || it.status == ContactStatus.NOT_INVITED }) {
                Spacer(Modifier.height(18.dp))
                GroupCard {
                    Text(
                        "Replies aren't being read",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(start = 18.dp, top = 16.dp, end = 18.dp),
                    )
                    Text(
                        "Allow this so a YES reply marks the contact as accepted by itself. Otherwise tap \"They've agreed\" when they tell you.",
                        style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                    )
                    PermissionRow(Need.RECEIVE_SMS)
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }

    inviting?.let { id ->
        val c = list.contacts.firstOrNull { it.id == id }
        if (c == null) inviting = null else InviteSheet(c, onDone = { inviting = null })
    }
    agreeing?.let { id ->
        val c = list.contacts.firstOrNull { it.id == id }
        if (c == null) agreeing = null else AlertDialog(
            onDismissRequest = { agreeing = null },
            icon = { Icon(Icons.Rounded.CheckCircle, null, tint = Safety.colors.ok) },
            title = { Text("${c.firstName} has agreed?") },
            text = { Text("Only tick this if ${c.firstName} has told you they're happy to be your safety contact.") },
            confirmButton = {
                TextButton(onClick = {
                    repo.markAccepted(c.id, AcceptedBy.MANUAL, System.currentTimeMillis()); agreeing = null
                }) { Text("Yes, they've agreed") }
            },
            dismissButton = { TextButton(onClick = { agreeing = null }) { Text("Cancel") } },
            containerColor = Safety.colors.card,
        )
    }
}

@Composable
fun ContactDetailScreen(id: String, onBack: () -> Unit) {
    val repo = ImSafeApp.graph.contacts
    val list by repo.flow.collectAsStateWithLifecycle()
    val c = list.contacts.firstOrNull { it.id == id }
    var confirmRemove by remember { mutableStateOf(false) }
    var inviting by remember { mutableStateOf(false) }

    Scaffold(topBar = { TopBar(c?.firstName ?: "Contact", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        if (c == null) {
            Column(Modifier.padding(pad).padding(18.dp)) { Text("This contact has been removed.") }
            return@Scaffold
        }
        val (label, fg, bg) = statusLabel(c)
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).imePadding()) {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(c.initials, color = fg, size = 52.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(4.dp))
                        Pill(label, fg, bg)
                    }
                }
                Spacer(Modifier.height(12.dp))
                val detail = when (c.status) {
                    ContactStatus.ACCEPTED -> if (c.acceptedBy == AcceptedBy.REPLY) "Accepted by replying YES." else "You marked them as agreed."
                    ContactStatus.WAITING -> "Invite sent. Waiting for them to reply YES. They still get your messages meanwhile."
                    ContactStatus.DECLINED -> "They replied NO, so they don't get your messages."
                    ContactStatus.NOT_INVITED -> "Not invited yet. They still get your messages, but they won't know what ImSafe is."
                }
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (c.status != ContactStatus.ACCEPTED) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallButton(if (c.status == ContactStatus.NOT_INVITED) "Send invite" else "Send invite again") { inviting = true }
                        if (c.status != ContactStatus.DECLINED) SmallButton("They've agreed", outlined = true) {
                            repo.markAccepted(c.id, AcceptedBy.MANUAL, System.currentTimeMillis())
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            GroupCard {
                SettingRow(
                    "Gets photo and taxi messages",
                    "Turn off if this person should only hear from ImSafe when something's wrong.",
                    checked = c.getsPhotoAndTaxi,
                    onCheckedChange = { repo.update(c.copy(getsPhotoAndTaxi = it)) },
                )
            }
            Spacer(Modifier.height(20.dp))
            Text("Name and number", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
            ContactForm(c.name, PhoneNumbers.display(c.number), "Save changes", onSave = { name, e164 ->
                if (list.contacts.any { it.id != c.id && it.number == e164 }) "That number is already one of your contacts."
                else {
                    val numberChanged = e164 != c.number
                    repo.update(
                        c.copy(
                            name = name, number = e164,
                            status = if (numberChanged) ContactStatus.NOT_INVITED else c.status,
                            acceptedBy = if (numberChanged) null else c.acceptedBy,
                        ),
                    )
                    onBack()
                    null
                }
            })
            Spacer(Modifier.height(8.dp))
            Text(
                "Changing the number means they'll need to accept again.",
                style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted, modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(22.dp))
            SecondaryButton("Remove ${c.firstName}", icon = Icons.Rounded.DeleteOutline, onClick = { confirmRemove = true })
            Spacer(Modifier.height(28.dp))
        }
        if (inviting) InviteSheet(c, onDone = { inviting = false })
        if (confirmRemove) AlertDialog(
            onDismissRequest = { confirmRemove = false },
            icon = { Icon(Icons.Rounded.WarningAmber, null, tint = Safety.colors.warn) },
            title = { Text("Remove ${c.firstName}?") },
            text = { Text("${c.firstName} won't get any more messages from ImSafe. They aren't told.") },
            confirmButton = {
                TextButton(onClick = { confirmRemove = false; repo.remove(c.id); onBack() }) { Text("Remove", color = Safety.colors.alert) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Keep") } },
            containerColor = Safety.colors.card,
        )
    }
}

