// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.ui.screens

import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.TilesOverlay
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.Place
import uk.jj.imsafe.location.Locator
import uk.jj.imsafe.ui.components.Divider
import uk.jj.imsafe.ui.components.PrimaryButton
import uk.jj.imsafe.ui.components.SecondaryButton
import uk.jj.imsafe.ui.theme.Safety
import uk.jj.imsafe.ui.theme.isDark
import uk.jj.imsafe.walk.FoundPlace
import uk.jj.imsafe.walk.Geocode

/**
 * Pick where you're going: search a postcode or address, or tap the map.
 * [saveOnly] is for adding a saved place from Settings.
 */
@Composable
fun MapPickScreen(saveOnly: Boolean, onBack: () -> Unit, onWalkHere: (Place) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val dark = isDark(ImSafeApp.graph.settings.value.theme)
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<FoundPlace>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<GeoPoint?>(null) }
    var pickedName by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }
    var saveDialog by remember { mutableStateOf(false) }
    var me by remember { mutableStateOf<GeoPoint?>(null) }

    val red = Safety.colors.alert.toArgb()
    val pinIcon: Drawable? = remember {
        ContextCompat.getDrawable(context, uk.jj.imsafe.R.drawable.ic_map_pin)
    }
    val map = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 4.0
            maxZoomLevel = 19.5
            controller.setZoom(6.0)
            controller.setCenter(GeoPoint(54.0, -2.5))
            if (dark) overlayManager.tilesOverlay.setColorFilter(TilesOverlay.INVERT_COLORS)
            overlays.add(CopyrightOverlay(context).apply { setTextColor(if (dark) 0xFFDDDDDD.toInt() else 0xFF333333.toInt()) })
        }
    }
    val marker = remember {
        Marker(map).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            pinIcon?.let { icon = it.mutate().apply { setTint(red) } }
            title = null
        }
    }

    fun drop(p: GeoPoint, name: String?) {
        picked = p
        pickedName = name
        marker.position = p
        if (!map.overlays.contains(marker)) map.overlays.add(marker)
        map.invalidate()
        if (name == null) {
            naming = true
            scope.launch {
                pickedName = Geocode.nameFor(p.latitude, p.longitude) ?: "Pinned place"
                naming = false
            }
        }
    }

    DisposableEffect(owner) {
        map.overlays.add(0, MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                drop(p, null); return true
            }

            override fun longPressHelper(p: GeoPoint): Boolean {
                drop(p, null); return true
            }
        }))
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose {
            owner.lifecycle.removeObserver(obs)
            map.onDetach()
        }
    }

    LaunchedEffect(Unit) {
        val f = Locator.current(context, 8_000) ?: Locator.lastKnown(context)
        if (f != null && picked == null) {
            val p = GeoPoint(f.latitude, f.longitude)
            me = p
            map.controller.setZoom(16.0)
            map.controller.setCenter(p)
            map.overlays.add(Marker(map).apply {
                position = p
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = ContextCompat.getDrawable(context, uk.jj.imsafe.R.drawable.ic_me_dot)
                setOnMarkerClickListener { _, _ -> true }
            })
            map.invalidate()
        }
    }

    fun runSearch() {
        if (query.isBlank() || searching) return
        searching = true
        searchError = null
        scope.launch {
            try {
                results = Geocode.search(query, me?.latitude, me?.longitude)
                if (results.isEmpty()) searchError = "Nothing found. Try a postcode, or tap the map."
            } catch (_: Exception) {
                results = emptyList()
                searchError = "Couldn't search - check your connection. You can still tap the map."
            }
            searching = false
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AndroidView(factory = { map }, modifier = Modifier.fillMaxSize())

        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp)) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Safety.colors.card).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                OutlinedTextField(
                    value = query, onValueChange = { query = it.take(80) },
                    placeholder = { Text("Postcode or address") }, singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                )
                if (searching) CircularProgressIndicator(Modifier.size(22.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                else IconButton(onClick = { runSearch() }) { Icon(Icons.Rounded.Search, "Search") }
            }
            if (results.isNotEmpty() || searchError != null) {
                Spacer(Modifier.height(8.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Safety.colors.card)) {
                    searchError?.let { Text(it, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall) }
                    results.forEachIndexed { i, r ->
                        if (i > 0) Divider()
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                val p = GeoPoint(r.latitude, r.longitude)
                                map.controller.setZoom(17.0)
                                map.controller.animateTo(p)
                                drop(p, r.title)
                                results = emptyList()
                            }.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.LocationOn, null, tint = Safety.colors.alert)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(r.title, style = MaterialTheme.typography.titleSmall)
                                if (r.detail.isNotBlank()) Text(r.detail, style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
                            }
                        }
                    }
                }
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().imePadding().padding(12.dp)
                .clip(RoundedCornerShape(24.dp)).background(Safety.colors.card).padding(16.dp),
        ) {
            val p = picked
            if (p == null) {
                Text("Tap the map where you're going", style = MaterialTheme.typography.titleMedium)
                Text("Or search for a postcode or address above.", style = MaterialTheme.typography.bodySmall, color = Safety.colors.muted)
            } else {
                Text(if (naming) "Finding the address…" else pickedName ?: "Pinned place", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                if (!saveOnly) {
                    PrimaryButton("Walk here", onClick = { onWalkHere(Place(pickedName ?: "Pinned place", p.latitude, p.longitude)) })
                    Spacer(Modifier.height(8.dp))
                }
                SecondaryButton(if (saveOnly) "Save this place" else "Save for next time", onClick = { saveDialog = true })
            }
        }
    }

    if (saveDialog) {
        val p = picked
        var name by remember { mutableStateOf(pickedName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { saveDialog = false },
            title = { Text("Save this place") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, label = { Text("Name, e.g. Home") }, singleLine = true)
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && p != null, onClick = {
                    if (p != null) {
                        val place = Place(name.trim(), p.latitude, p.longitude)
                        ImSafeApp.graph.settings.update { s -> s.copy(places = (s.places.filterNot { it.name.equals(place.name, true) } + place).takeLast(12)) }
                        pickedName = place.name
                        saveDialog = false
                        if (saveOnly) onBack()
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { saveDialog = false }) { Text("Cancel") } },
            containerColor = Safety.colors.card,
        )
    }
}
