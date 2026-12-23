// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Engineering
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.LocalTaxi
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import uk.jj.imsafe.ui.components.Divider
import uk.jj.imsafe.ui.components.GroupCard
import uk.jj.imsafe.ui.components.IconBadge
import uk.jj.imsafe.ui.components.PrimaryButton
import uk.jj.imsafe.ui.components.SettingRow
import uk.jj.imsafe.ui.components.TopBar
import uk.jj.imsafe.ui.theme.Safety

data class HelpTopic(
    val key: String,
    val title: String,
    val summary: String,
    val icon: ImageVector,
    val steps: List<Pair<String, String>>,
    val tip: String? = null,
)

object HelpTopics {
    val photo = HelpTopic(
        "photo", "Photo + location",
        "One press sends where you are, with a photo, to your contacts.",
        Icons.Rounded.CameraAlt,
        listOf(
            "Press Photo" to "The camera opens straight away and starts finding your location at the same moment.",
            "Take the picture" to "There's no confirm screen. As soon as you press the button, your contacts get a text with a map link to where you are.",
            "The photo follows" to "If Google Drive is connected, the photo uploads and a second text sends them a link to it. A copy stays in your Drive even if your phone is taken.",
        ),
        "No photo needed? Use \"Send location only\" on the camera screen.",
    )
    val taxi = HelpTopic(
        "taxi", "Taxi",
        "Photograph the taxi's number plate before you get in.",
        Icons.Rounded.LocalTaxi,
        listOf(
            "Press Taxi" to "The camera opens. Point it at the back or front of the car so the plate is clear.",
            "Take the picture" to "Your contacts get \"getting into a taxi\" with your location straight away.",
            "Plate reading" to "Turn on \"Read number plates\" in Settings and ImSafe reads the plate on the phone and puts it in the text, e.g. Plate: AB12 CDE.",
        ),
        "Licensed taxis also show a licence number on a plate or sticker. A photo of that helps too.",
    )
    val contacts = HelpTopic(
        "contacts", "Your contacts",
        "Up to five people who get your messages, in the order you choose.",
        Icons.Rounded.Group,
        listOf(
            "Add someone" to "Pick them from your phone's contacts or type their number.",
            "Send the invite" to "You see the invite text first and send it when you're ready. It explains what ImSafe is and asks them to reply YES.",
            "They accept" to "When they reply YES within two weeks, ImSafe marks them as accepted by itself. If they say it another way, or in person, tap \"They've agreed\".",
        ),
        "Until someone accepts they still get your messages, so nobody is left out by mistake.",
    )
    val drive = HelpTopic(
        "drive", "Photos and Google Drive",
        "How photos reach your contacts, and where they're kept.",
        Icons.Rounded.CloudUpload,
        listOf(
            "Why Drive" to "Picture messages often fail or arrive squashed. A link to the photo always works and opens on any phone.",
            "What ImSafe can see" to "Only the files ImSafe creates itself, in a folder called \"ImSafe photos\". It can't see anything else in your Drive.",
            "Who can open the photo" to "Anyone with the link. The link is long and random, and only goes to your contacts.",
        ),
        "If Drive ever needs you to sign in again, your texts still go out and ImSafe tells you straight away.",
    )
    val texts = HelpTopic(
        "texts", "Texts and signal",
        "ImSafe texts from your own number, just like you would.",
        Icons.Rounded.Sms,
        listOf(
            "Normal texts" to "Messages are ordinary texts from your phone number, charged at your normal rate. Most UK plans include unlimited texts.",
            "No signal" to "If a text can't go, ImSafe keeps it and tries again by itself, up to 10 times in a day. Alerts you've cancelled are never sent late.",
            "Delivered" to "You'll see Sent, then Delivered once your contact's phone has it.",
        ),
    )
    val signal = HelpTopic(
        "limits", "What ImSafe can't do",
        "Please read this once.",
        Icons.Rounded.SignalCellularAlt,
        listOf(
            "Not an emergency service" to "ImSafe tells the people you choose. It doesn't contact the police or ambulance. If you're in danger, call 999.",
            "Needs signal and battery" to "Without phone signal texts wait until you have it. A flat or switched-off phone can't send anything.",
            "Location accuracy" to "Indoors or underground, the location can be rough. The text says how accurate it is.",
        ),
        "Can't speak on a 999 call? Dial 999, listen, then press 55 when asked. This is the police Silent Solution.",
    )
    val privacy = HelpTopic(
        "privacy", "Your privacy",
        "What's kept, and where.",
        Icons.Rounded.Lock,
        listOf(
            "On your phone" to "Your contacts, settings and history stay on this phone. There's no ImSafe account and nothing is sent to us.",
            "Location" to "ImSafe looks for your location when you send something, and while a walk, shift or alert is running. It's only ever sent to your own contacts.",
            "Photos" to "Photos go to your own Google Drive, never to anyone else's server.",
            "Updates" to "ImSafe only looks at torusapps.com for a newer version when you tap Check for updates in Settings, About. Nothing about you is sent.",
        ),
    )

    val walk = HelpTopic(
        "walk", "Walk me home",
        "A timer that gets help if you don't arrive.",
        Icons.AutoMirrored.Rounded.DirectionsWalk,
        listOf(
            "Choose where you're going" to "Pick a saved place, search a postcode or tap the map. ImSafe works out the walking time and adds extra for stops. Or choose Just a timer.",
            "Walk" to "ImSafe keeps finding your location with the screen off. When two good locations in a row are within about 50 m of where you're going, the walk ends by itself. If the location is too rough to be sure, end it with your PIN. You can add time whenever you like.",
            "If you don't arrive" to "Your phone asks \"Are you OK?\" with an alarm. Enter your PIN to say you're fine.",
            "If you don't answer" to "Your contacts are texted your location and rung one after another, with the speaker on so they can hear. They get a new location every few minutes until you cancel with your PIN.",
        ),
        "Hold mode is for dark stretches: keep your thumb on the screen, and if it's pulled away and you don't enter your PIN in 10 seconds, the alert goes.",
    )
    val danger = HelpTopic(
        "danger", "Danger PIN",
        "A second PIN for when someone makes you cancel.",
        Icons.Rounded.Lock,
        listOf(
            "What it does" to "Entering your danger PIN during a walk, shift or alert looks exactly like entering your normal PIN. Behind the scenes your contacts get a hidden alert with your location.",
            "What happens next" to "They get your location every few minutes for half an hour, whatever is done in the app afterwards. Their phones aren't rung and your phone makes no sound.",
            "Good to know" to "Texts ImSafe sends also show in your Messages app, as they do for any app that sends texts.",
        ),
        "Turn it on in Settings › Walk me home › Danger PIN. It must be different from your normal PIN.",
    )

    val panic = HelpTopic(
        "panic", "Panic triggers",
        "Raise the alarm without unlocking your phone.",
        Icons.Rounded.Vibration,
        listOf(
            "Choose a trigger" to "In Settings › Panic triggers, switch on either or both: shake the phone hard five times, or press the side button five times so the screen goes on and off. Both are off until you choose. Try them in Test mode first.",
            "It buzzes twice" to "So you know it worked without looking. \"Are you OK?\" then shows for a few seconds, so a knock in a bag can be cancelled with your PIN.",
            "Then your contacts are alerted" to "Exactly like a missed walk: a text with your location, calls on speaker, and updates until you cancel.",
        ),
        "Shake and the side button need a small notification to stay on, because Android requires one for anything that listens all the time.",
    )
    val siren = HelpTopic(
        "siren", "Siren",
        "A loud alarm and flashing light to draw attention.",
        Icons.Rounded.Campaign,
        listOf(
            "Start it" to "Tap Siren on the Home screen, or set the quick settings tile to Siren so it works from the lock screen.",
            "Full volume" to "It plays at full alarm volume even on silent, flashes the torch and the screen, and asks anyone nearby to call 999.",
            "Stop it" to "Press Stop. Your volume goes back to how it was. \"Alert my contacts too\" starts an alert as well.",
        ),
    )
    val fakeCall = HelpTopic(
        "fakecall", "Fake call",
        "A pretend call to give you a reason to leave.",
        Icons.Rounded.Phone,
        listOf(
            "Set it up" to "Choose who's calling and how soon. \"Mum\" in 10 seconds is the usual choice.",
            "It rings like a real call" to "Your normal ringtone, over the lock screen, with Answer and Decline. Answer and it shows a call timer, so you can talk and walk away.",
            "Nobody is told" to "It's only on your phone. No one is called and no text is sent.",
        ),
        "The Fake call button on the 4×2 widget starts one without opening the app.",
    )
    val lone = HelpTopic(
        "lone", "Lone working",
        "Regular check-ins while you work alone.",
        Icons.Rounded.Engineering,
        listOf(
            "Start a shift" to "Tap Lone working on Home and choose how often ImSafe should check on you, from every 15 minutes to every 2 hours.",
            "Check in" to "When it's time, \"Are you OK?\" shows with an alarm. Enter your PIN and the next check is set. You can check in early from the notification or the shift screen.",
            "If you don't answer" to "Your contacts are alerted with your location, the same as a missed walk.",
            "Fall detection" to "If you switch it on, a fall followed by lying still starts the check straight away. The shift screen shows whether it's working on your phone.",
        ),
        "Switch it on in Settings › Advanced › Lone working. End the shift with your PIN when you finish.",
    )
    val test = HelpTopic(
        "test", "Test mode",
        "Practise without worrying anyone.",
        Icons.Rounded.Science,
        listOf(
            "Turn it on" to "Settings › Test mode. It lasts an hour, and Home shows a banner while it's on.",
            "Try everything" to "Walks, checks, alerts, panic triggers and photos all run as normal, and show exactly what would be sent.",
            "Nothing goes" to "No alerts, photos or links are sent and nobody is rung. History marks each one \"Test - not sent\". The one exception is an invite to a new contact, which is always real.",
            "When it ends" to "Any practice walk or alert ends too, and your phone tells you, so a practice never turns into a real alert.",
        ),
    )
    val widgets = HelpTopic(
        "widgets", "Widgets and tile",
        "ImSafe on your home screen and in quick settings.",
        Icons.Rounded.Widgets,
        listOf(
            "Photo (1×1)" to "One tap sends a photo and your location.",
            "Walk (2×1)" to "Starts a walk, then shows a live countdown with +10 min.",
            "ImSafe (4×2)" to "Ready or not, your countdown, and Photo, Taxi, Walk and Fake call.",
            "Quick settings tile" to "Swipe down from the top of the screen. Choose what it does in Settings › Widgets and tile.",
        ),
    )

    val all = listOf(walk, photo, taxi, contacts, panic, siren, fakeCall, drive, danger, lone, test, widgets, texts, signal, privacy)
    fun byKey(key: String) = all.firstOrNull { it.key == key }
}

/** A gentle moving picture at the top of each help topic. */
@Composable
private fun TopicIllustration(topic: HelpTopic) {
    val t = rememberInfiniteTransition(label = "help")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "p")
    val accent = MaterialTheme.colorScheme.primary
    val ring = Safety.colors.muted
    Box(
        Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(22.dp)).background(Safety.colors.cardRaised),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height / 2)
            for (k in 0..2) {
                val q = (p + k / 3f) % 1f
                drawCircle(
                    color = accent.copy(alpha = (1f - q) * 0.35f),
                    radius = 26.dp.toPx() + q * size.height * 0.5f,
                    center = c,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
            drawCircle(ring.copy(alpha = 0.15f), radius = 38.dp.toPx(), center = c)
        }
        IconBadge(topic.icon, tint = MaterialTheme.colorScheme.onPrimary, background = accent, size = 60.dp)
    }
}

@Composable
fun TopicBody(topic: HelpTopic, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        TopicIllustration(topic)
        Spacer(Modifier.height(18.dp))
        Text(topic.title, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(4.dp))
        Text(topic.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        topic.steps.forEachIndexed { i, (title, body) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape).background(Safety.colors.cardRaised),
                    contentAlignment = Alignment.Center,
                ) { Text("${i + 1}", style = MaterialTheme.typography.labelLarge) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(2.dp))
                    Text(body, style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
                }
            }
        }
        topic.tip?.let {
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Safety.colors.warnSoft).padding(14.dp)) {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** Shown the first time a feature is opened. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirstUseSheet(topic: HelpTopic, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Safety.colors.card) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 18.dp).navigationBarsPadding(),
        ) {
            Text("HOW THIS WORKS", style = MaterialTheme.typography.labelSmall, color = Safety.colors.muted)
            Spacer(Modifier.height(10.dp))
            TopicBody(topic)
            Spacer(Modifier.height(18.dp))
            PrimaryButton("Got it", onClick = onDismiss)
        }
    }
}

@Composable
fun HelpScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    Scaffold(topBar = { TopBar("Help", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Rounded.Shield, tint = MaterialTheme.colorScheme.onPrimary, background = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(14.dp))
                Text(
                    "Short guides to every part of ImSafe. Each one takes under a minute.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            GroupCard {
                HelpTopics.all.forEachIndexed { i, t ->
                    if (i > 0) Divider()
                    SettingRow(t.title, t.summary, icon = t.icon, onClick = { onOpen(t.key) })
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun HelpTopicScreen(key: String, onBack: () -> Unit) {
    val topic = HelpTopics.byKey(key) ?: HelpTopics.photo
    Scaffold(topBar = { TopBar("Help", onBack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            TopicBody(topic)
            Spacer(Modifier.height(28.dp))
        }
    }
}
