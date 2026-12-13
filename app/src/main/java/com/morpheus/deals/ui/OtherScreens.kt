package com.morpheus.deals.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.morpheus.deals.BuildConfig
import com.morpheus.deals.data.AppState
import com.morpheus.deals.data.Location
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.StoreId
import com.morpheus.deals.scrape.Extracted
import com.morpheus.deals.scrape.Extractor
import com.morpheus.deals.scrape.PageLoader
import com.morpheus.deals.scrape.PageResult
import com.morpheus.deals.update.Updater
import com.morpheus.deals.work.Checker
import com.morpheus.deals.work.DailyCheckWorker
import kotlinx.coroutines.launch

// ---------------- Stores ----------------

@Composable
fun StoresScreen(state: AppState) {
    var site by remember { mutableStateOf<StoreId?>(null) }
    var setupFor by remember { mutableStateOf<Location?>(null) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader("Stores", "Home ZIP 43527")
            Text(
                "Open site: sign in (Costco may need it). Set up: pick that location's store on the website, " +
                    "then tap Save. Every set-up location gets its own price row, so Walmart Napoleon and " +
                    "Walmart Defiance compare side by side.",
                style = MaterialTheme.typography.bodyMedium,
            )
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
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(store.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Button(onClick = onOpen) { Text("Open site") }
            }
            if (locations.isEmpty()) Text("No locations saved yet.", style = MaterialTheme.typography.bodySmall)
            locations.forEach { loc ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = loc.primary, onClick = {
                        Repo.update { s ->
                            s.copy(locations = s.locations.map {
                                if (it.store == store) it.copy(primary = it.id == loc.id) else it
                            })
                        }
                    })
                    Column(Modifier.weight(1f)) {
                        Text(loc.name + if (loc.primary) "  (main)" else "")
                        Text(
                            if (loc.isSetUp) "Set up ✓ ${ago(loc.setupAt)}" else "Not set up — uses whatever store the site has picked",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (store != StoreId.COSTCO) {
                        TextButton(onClick = { onSetup(loc) }) { Text(if (loc.isSetUp) "Redo" else "Set up") }
                    }
                    IconButton(onClick = {
                        Repo.update { s -> s.copy(locations = s.locations.filterNot { it.id == loc.id }) }
                        Repo.expandLocations()
                    }) { Icon(Icons.Filled.Delete, contentDescription = "Remove") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it },
                    label = { Text("Add location (e.g. Defiance)") }, singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    val n = newName.trim()
                    if (n.isNotEmpty()) {
                        Repo.update { s ->
                            s.copy(locations = s.locations + Location(store = store, name = n, primary = s.locations.none { it.store == store }))
                        }
                        newName = ""
                    }
                }) { Text("Add") }
            }
        }
    }
}

/**
 * A full-screen browser for signing in and picking your store. Shares cookies with the price checker.
 * With a location: you pick that store on the site, tap Save, and the app remembers it for that location.
 */
@Composable
fun SiteDialog(store: StoreId, location: Location?, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(
                        if (location != null) "Pick the ${location.name} ${store.label} on the site, then tap Save"
                        else "${store.label} — sign in & pick your store",
                        modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(onClick = {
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
                    }) { Text(if (location != null) "Save" else "Done") }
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
}

// ---------------- Test ----------------

private val testLinks = listOf(
    "Walmart Coke 24pk" to "https://www.walmart.com/ip/10535216",
    "Target Coke 24pk" to "https://www.target.com/p/-/A-13219265",
    "Costco Huggies" to "https://www.costco.com/p/-/1914462",
    "Meijer search" to "https://www.meijer.com/shopping/search.html?text=coca%20cola%2024%20pack",
    "Chief site" to "https://www.chiefmarkets.com/",
)

/** Paste any product link and see exactly what the app can read from it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TestScreen(onAdd: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var size by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf<PageResult?>(null) }
    var ex by remember { mutableStateOf<Extracted?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            ScreenHeader("Test a page", "See what the app can read before you track it")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                testLinks.forEach { (label, link) -> OutlinedButton(onClick = { url = link }) { Text(label) } }
            }
            OutlinedTextField(
                value = url, onValueChange = { url = it }, label = { Text("Product link") },
                modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            OutlinedTextField(
                value = size, onValueChange = { size = it }, label = { Text("Size (optional, e.g. Size 5)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            Row {
                Button(enabled = !running && url.startsWith("http"), onClick = {
                    running = true; page = null; ex = null
                    scope.launch {
                        val p = PageLoader(ctx).load(url.trim())
                        page = p
                        ex = if (p.error == null) Extractor.extract(StoreId.fromUrl(url), p, size.trim().ifBlank { null }) else null
                        running = false
                    }
                }) { Text(if (running) "Loading (up to 30s)…" else "Run test") }
                TextButton(enabled = url.startsWith("http"), onClick = { onAdd(url.trim()) }) { Text("Track this") }
            }
        }
        page?.let { p ->
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Store: ${StoreId.fromUrl(p.url).label}", fontWeight = FontWeight.Bold)
                        p.error?.let { Text("Error: $it", color = MaterialTheme.colorScheme.error) }
                        Text("Page title: ${p.title}")
                        Text("Text length: ${p.text.length} · product data blocks: ${p.ld.size} · links: ${p.links.size}")
                        ex?.let { e ->
                            Text("Product: ${e.title}", fontWeight = FontWeight.SemiBold)
                            Text("Price: ${money(e.priceCents)}   Regular: ${money(e.regularCents)}")
                            Text("Price from: ${e.priceSource ?: "not found"}")
                            Text("On sale: ${if (e.onSale) "YES — ${e.saleText}" else "no"}" + (e.saleEnds?.let { " · ends $it" } ?: ""))
                            val unit = e.units?.let { u -> e.priceCents?.let { perUnit(it.toDouble() / u) } }
                            Text("Count: ${e.units ?: "unknown"}" + (unit?.let { " · $it each" } ?: ""))
                            e.upc?.let { Text("UPC: $it") }
                            Text("Details:", fontWeight = FontWeight.SemiBold)
                            e.debug.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
                            Text("Text near the product:", fontWeight = FontWeight.SemiBold)
                            Text(e.window, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Settings ----------------

@Composable
fun SettingsScreen(state: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by Checker.status.collectAsState()
    var updateUrl by remember { mutableStateOf(state.settings.updateUrl) }
    var updateMsg by remember { mutableStateOf<String?>(null) }
    val hour = state.settings.checkHour

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("Settings", "Version ${BuildConfig.VERSION_NAME}") }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("Daily check", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { setHour(ctx, (hour + 23) % 24) }) { Text("−") }
                        Text(hourLabel(hour), style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = { setHour(ctx, (hour + 1) % 24) }) { Text("+") }
                    }
                    Text("Android may run it a little later to save battery.", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { Checker.startCheckAll(ctx) }, enabled = status == null) { Text(status ?: "Check everything now") }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("App updates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Address of version.json published from your PC (see README). Example: " +
                            "http://your-pc-name:8787/version.json",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = updateUrl, onValueChange = { updateUrl = it },
                        label = { Text("Update address") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    Row {
                        TextButton(onClick = { Repo.updateSettings { it.copy(updateUrl = updateUrl.trim()) }; updateMsg = "Saved" }) { Text("Save") }
                        TextButton(onClick = {
                            Repo.updateSettings { it.copy(updateUrl = updateUrl.trim()) }
                            if (!ctx.packageManager.canRequestPackageInstalls()) {
                                updateMsg = "Allow Morpheus Deals to install updates, then come back and tap again."
                                ctx.startActivity(
                                    Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            } else {
                            updateMsg = "Checking…"
                            scope.launch {
                                updateMsg = try {
                                    val info = Updater.fetch(updateUrl.trim())
                                    if (info.versionCode > Updater.currentVersion(ctx)) {
                                        Updater.install(ctx, info)
                                        "Installing ${info.versionName}…"
                                    } else "You're on the latest version."
                                } catch (e: Exception) {
                                    "Couldn't reach the update address: ${e.message}"
                                }
                            }
                            }
                        }) { Text("Check for update") }
                    }
                    updateMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}

private fun setHour(ctx: android.content.Context, h: Int) {
    Repo.updateSettings { it.copy(checkHour = h) }
    DailyCheckWorker.schedule(ctx, h)
}

private fun hourLabel(h: Int): String {
    val ampm = if (h < 12) "AM" else "PM"
    val hh = if (h % 12 == 0) 12 else h % 12
    return "$hh:00 $ampm"
}
