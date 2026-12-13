package com.morpheus.deals.ui

import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.morpheus.deals.data.AppState
import com.morpheus.deals.data.Location
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.StoreId
import com.morpheus.deals.scrape.PageLoader
import com.morpheus.deals.work.Checker

@Composable
fun StoresScreen(state: AppState, pad: PaddingValues) {
    var site by remember { mutableStateOf<StoreId?>(null) }
    var setupFor by remember { mutableStateOf<Location?>(null) }

    LazyColumn(contentPadding = screenPad(pad), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            ScreenHeader("Stores", "Home 43527 · Napoleon first, then Defiance")
        }
        item {
            GlassCard(glow = Palette.Cyan, strength = 0.7f, elevation = 8.dp, padding = PaddingValues(16.dp)) {
                Text(
                    "Set up each location once: pick that store on the website and tap Save. Every set-up " +
                        "location gets its own price row, so Napoleon and Defiance compare side by side.",
                    style = Type.small, color = Palette.Sub,
                )
            }
        }
        StoreId.main.forEach { store ->
            item(key = store.name) {
                StoreCard(
                    store, state.locations.filter { it.store == store },
                    onOpen = { site = store }, onSetup = { setupFor = it },
                )
            }
        }
    }
    site?.let { s -> SiteDialog(store = s, location = null, onClose = { site = null }) }
    setupFor?.let { loc -> SiteDialog(store = loc.store, location = loc, onClose = { setupFor = null }) }
}

@Composable
private fun StoreCard(store: StoreId, locations: List<Location>, onOpen: () -> Unit, onSetup: (Location) -> Unit) {
    var newName by remember { mutableStateOf("") }
    GlassCard(glow = storeColors(store).first, strength = 0.9f) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StoreDot(store, 22.dp)
            Spacer(Modifier.width(12.dp))
            Text(store.label, style = Type.title, color = Palette.Text, modifier = Modifier.weight(1f))
            GlassButton(if (store == StoreId.COSTCO) "Sign in" else "Open site", Icons.Filled.Public, onOpen)
        }
        if (store == StoreId.COSTCO) {
            Spacer(Modifier.height(8.dp))
            Text("Costco's site only shows online prices, so Costco is compared online.", style = Type.small, color = Palette.Faint)
        }
        Spacer(Modifier.height(10.dp))
        locations.forEach { loc ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(20.dp)
                        .border(1.5.dp, if (loc.primary) Palette.Gold else Palette.Faint, CircleShape)
                        .padding(4.dp)
                        .background(if (loc.primary) Palette.Gold else Color.Transparent, CircleShape)
                        .clickable {
                            Repo.update { s ->
                                s.copy(locations = s.locations.map { if (it.store == store) it.copy(primary = it.id == loc.id) else it })
                            }
                        },
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(loc.name + if (loc.primary) "  · main" else "", style = Type.body.copy(fontWeight = FontWeight.SemiBold), color = Palette.Text)
                    Text(
                        when {
                            store == StoreId.COSTCO -> "Online prices"
                            loc.isSetUp -> "Set up ✓ ${ago(loc.setupAt)}"
                            else -> "Not set up yet"
                        },
                        style = Type.small, color = if (loc.isSetUp || store == StoreId.COSTCO) Palette.Teal else Palette.Faint,
                    )
                }
                if (store != StoreId.COSTCO) {
                    GlassButton(if (loc.isSetUp) "Redo" else "Set up", null, { onSetup(loc) }, tint = if (loc.isSetUp) Palette.Sub else Palette.GoldHi)
                }
                IconButton(onClick = {
                    Repo.update { s -> s.copy(locations = s.locations.filterNot { it.id == loc.id }) }
                    Repo.expandLocations()
                }) { Icon(Icons.Filled.Close, contentDescription = "Remove ${loc.name}", tint = Palette.Faint) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newName, onValueChange = { newName = it },
                label = { Text("Add a location") }, singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            GlassIconButton(Icons.Filled.Add, "Add location", {
                val n = newName.trim()
                if (n.isNotEmpty()) {
                    Repo.update { s ->
                        s.copy(locations = s.locations + Location(store = store, name = n, primary = s.locations.none { it.store == store }))
                    }
                    newName = ""
                }
            }, tint = Palette.Gold, glow = Palette.Gold)
        }
    }
}

/**
 * Full-screen browser for signing in and picking your store. Shares cookies with the price checker.
 * With a location: pick that store on the site, tap Save, and the app remembers it for that location.
 */
@Composable
fun SiteDialog(store: StoreId, location: Location?, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Palette.Deep)
                .safeDrawingPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                StoreDot(store, 16.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    if (location != null) "Pick the ${location.name} ${store.label}, then tap Save" else "${store.label} — sign in",
                    style = Type.body.copy(fontWeight = FontWeight.SemiBold), color = Palette.Text,
                    modifier = Modifier.weight(1f),
                )
                GlowButton(if (location != null) "Save" else "Done", null, {
                    CookieManager.getInstance().flush()
                    if (location != null) {
                        val snap = Checker.captureCookies(store)
                        Repo.update { s ->
                            s.copy(locations = s.locations.map {
                                if (it.id == location.id) it.copy(cookies = snap, setupAt = System.currentTimeMillis()) else it
                            })
                        }
                        Repo.expandLocations()
                    }
                    onClose()
                })
            }
            AndroidView(
                factory = { c ->
                    location?.cookies?.let { Checker.applyCookies(store, it) }
                    WebView(c).apply {
                        PageLoader.configure(this)
                        settings.loadsImagesAutomatically = true
                        webViewClient = WebViewClient()
                        loadUrl(store.homeUrl)
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}
