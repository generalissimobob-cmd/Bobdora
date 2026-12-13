package com.morpheus.deals.ui

import android.graphics.Bitmap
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.morpheus.deals.data.AppState
import com.morpheus.deals.data.Location
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.StoreId
import com.morpheus.deals.scrape.PageLoader
import com.morpheus.deals.scrape.StoreSetup
import com.morpheus.deals.work.Checker

@Composable
fun StoresScreen(state: AppState, pad: PaddingValues) {
    var site by remember { mutableStateOf<StoreId?>(null) }
    var setupFor by remember { mutableStateOf<Location?>(null) }
    var adding by remember { mutableStateOf(false) }
    val learning by StoreSetup.status.collectAsState()

    LazyColumn(contentPadding = screenPad(pad), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            ScreenHeader("Stores", "Home 43527 · Napoleon first, then Defiance") {
                GlowButton("Add a store", Icons.Filled.Add, { adding = true })
            }
        }
        item {
            GlassCard(glow = Palette.Cyan, strength = 0.7f, elevation = 8.dp, padding = PaddingValues(16.dp)) {
                Text(
                    "Online stores are compared by their website price. For in-store chains, set up each location " +
                        "once (pick that store on the site, tap Save) and it gets its own price row.",
                    style = Type.small, color = Palette.Sub,
                )
            }
        }
        (StoreId.builtins + state.customStores).forEach { store ->
            item(key = store.name) {
                StoreCard(
                    store, state.locations.filter { it.store == store }, learning[store.name],
                    onOpen = { site = store }, onSetup = { setupFor = it },
                )
            }
        }
    }
    site?.let { s -> SiteDialog(store = s, location = null, onClose = { site = null }) }
    setupFor?.let { loc -> SiteDialog(store = loc.store, location = loc, onClose = { setupFor = null }) }
    if (adding) AddStoreDialog(onDone = { adding = false })
}

@Composable
private fun StoreCard(store: StoreId, locations: List<Location>, learning: String?, onOpen: () -> Unit, onSetup: (Location) -> Unit) {
    var newName by remember { mutableStateOf("") }
    var confirmRemove by remember { mutableStateOf(false) }
    GlassCard(glow = storeColors(store).first, strength = 0.9f) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StoreDot(store, 22.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(store.label, style = Type.title, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (store.custom) Text(store.hosts.firstOrNull() ?: "", style = Type.small, color = Palette.Faint)
            }
            GlassButton(if (store.onlineOnly) "Sign in" else "Open site", Icons.Filled.Public, onOpen)
        }
        learning?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = Type.small, color = if (it == "Ready") Palette.Teal else Palette.Cyan)
        }
        Spacer(Modifier.height(10.dp))
        if (store.onlineOnly) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(Palette.Teal, CircleShape))
                Spacer(Modifier.width(10.dp))
                Text("Online only · compared by ${store.hosts.firstOrNull() ?: "website"} price", style = Type.body, color = Palette.Teal)
            }
        } else {
            locations.forEach { loc ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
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
                            if (loc.isSetUp) "Set up ✓ ${ago(loc.setupAt)}" else "Not set up yet",
                            style = Type.small, color = if (loc.isSetUp) Palette.Teal else Palette.Faint,
                        )
                    }
                    GlassButton(if (loc.isSetUp) "Redo" else "Set up", null, { onSetup(loc) }, tint = if (loc.isSetUp) Palette.Sub else Palette.GoldHi)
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
        if (store.custom) {
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = { confirmRemove = true }) { Text("Remove ${store.label}", color = Palette.Danger) }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false }, containerColor = Palette.Panel,
            title = { Text("Remove ${store.label}?", style = Type.title) },
            text = { Text("Its prices come off every item on your list.") },
            confirmButton = { TextButton(onClick = { confirmRemove = false; Repo.removeCustomStore(store) }) { Text("Remove", color = Palette.Danger) } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

/** Type a website, pick online or in-store, done. The app learns the rest. */
@Composable
private fun AddStoreDialog(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var site by remember { mutableStateOf("") }
    var online by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDone, containerColor = Palette.Panel,
        title = { Text("Add a store", style = Type.title) },
        text = {
            Column {
                OutlinedTextField(
                    value = site, onValueChange = { site = it; error = null },
                    label = { Text("Website") }, placeholder = { Text("dollargeneral.com") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                error?.let { Text(it, style = Type.small, color = Palette.Danger) }
                Spacer(Modifier.height(14.dp))
                SectionLabel("How do you shop there?")
                Spacer(Modifier.height(8.dp))
                Row {
                    if (online) GlowButton("Online", null, { online = true }, brush = TealBrush, glow = Palette.Teal, textColor = Color(0xFF00281F))
                    else GlassButton("Online", null, { online = true })
                    Spacer(Modifier.width(10.dp))
                    if (!online) GlowButton("In the store", null, { online = false }, brush = TealBrush, glow = Palette.Teal, textColor = Color(0xFF00281F))
                    else GlassButton("In the store", null, { online = false })
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    if (online) "Compared by the website's price." else "You'll add Napoleon/Defiance after, and set each one up once.",
                    style = Type.small, color = Palette.Sub,
                )
                Spacer(Modifier.height(6.dp))
                Text("The app reads its prices and learns its search on its own. Your items get searched there next.", style = Type.small, color = Palette.Teal)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val store = StoreId.customFrom(site, online)
                when {
                    store == null -> error = "Type a website like dollargeneral.com"
                    StoreId.fromUrl(store.homeUrl) != StoreId.OTHER -> error = "${StoreId.fromUrl(store.homeUrl).label} is already on your list"
                    else -> {
                        Repo.addCustomStore(store)
                        StoreSetup.learn(ctx, store)
                        // Next search pass looks for every item there too.
                        Repo.update { s -> s.copy(items = s.items.map { it.copy(lastAutoSearch = 0) }) }
                        onDone()
                    }
                }
            }) { Text("Add store") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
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

/** "Look myself": the store's search inside the app. Tap the right product, then Add this page. */
@Composable
fun BrowseDialog(startUrl: String, store: StoreId, onAdd: (String) -> Unit, onClose: () -> Unit) {
    var current by remember { mutableStateOf(startUrl) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Palette.Deep)
                .safeDrawingPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = Palette.Sub) }
                StoreDot(store, 14.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    "Open the right product, then add it",
                    style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = Palette.Text,
                    modifier = Modifier.weight(1f), maxLines = 2,
                )
                GlowButton("Add this page", Icons.Filled.AddShoppingCart, { onAdd(current) })
            }
            AndroidView(
                factory = { c ->
                    WebView(c).apply {
                        PageLoader.configure(this)
                        settings.loadsImagesAutomatically = true
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) { current = url }
                            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) { current = url }
                        }
                        loadUrl(startUrl)
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}
