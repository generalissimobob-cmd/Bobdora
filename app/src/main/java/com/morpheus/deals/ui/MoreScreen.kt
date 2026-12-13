package com.morpheus.deals.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import com.morpheus.deals.BuildConfig
import com.morpheus.deals.data.AppState
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.StoreId
import com.morpheus.deals.scrape.Extracted
import com.morpheus.deals.scrape.Extractor
import com.morpheus.deals.scrape.PageLoader
import com.morpheus.deals.scrape.PageResult
import com.morpheus.deals.scrape.StoreSearch
import com.morpheus.deals.update.Updater
import com.morpheus.deals.work.Checker
import com.morpheus.deals.work.DailyCheckWorker
import kotlinx.coroutines.launch

private val testLinks = listOf(
    "Costco Huggies" to "https://www.costco.com/p/-/1914462",
    "Walmart Coke" to "https://www.walmart.com/ip/10535216",
    "Target Coke" to "https://www.target.com/p/-/A-13219265",
    "Costco Coke" to "https://www.costco.com/p/-/854330",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoreScreen(state: AppState, pad: PaddingValues, onTrack: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by Checker.status.collectAsState()
    var updateUrl by remember { mutableStateOf(state.settings.updateUrl) }
    var updateMsg by remember { mutableStateOf<String?>(null) }
    val hour = state.settings.checkHour

    var url by remember { mutableStateOf("") }
    var size by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf<PageResult?>(null) }
    var ex by remember { mutableStateOf<Extracted?>(null) }

    LazyColumn(contentPadding = screenPad(pad), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { ScreenHeader("More", "Morpheus Deals ${BuildConfig.VERSION_NAME}") }

        item {
            GlassCard(glow = Palette.Gold) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Schedule, null, tint = Palette.Gold, modifier = Modifier.size(20.dp))
                    Text("  Daily check", style = Type.title, color = Palette.Text)
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassIconButton(Icons.Filled.Remove, "Earlier", { setHour(ctx, (hour + 23) % 24) })
                    Spacer(Modifier.width(18.dp))
                    GradientText(hourLabel(hour), Type.bigPrice, GoldBrush)
                    Spacer(Modifier.width(18.dp))
                    GlassIconButton(Icons.Filled.Add, "Later", { setHour(ctx, (hour + 1) % 24) })
                }
                Spacer(Modifier.height(8.dp))
                Text("Checks every store once a day and searches for your items at new stores weekly. Android may run it a little late to save battery.", style = Type.small, color = Palette.Sub)
                Spacer(Modifier.height(12.dp))
                GlowButton(status ?: "Check everything now", Icons.Filled.Bolt, { Checker.startCheckAll(ctx) }, enabled = status == null)
            }
        }

        item {
            GlassCard(glow = Palette.Cyan) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.SystemUpdate, null, tint = Palette.Cyan, modifier = Modifier.size(20.dp))
                    Text("  App updates", style = Type.title, color = Palette.Text)
                }
                Spacer(Modifier.height(6.dp))
                Text("Address of version.json on your PC over Tailscale, e.g. http://your-pc:8787/version.json", style = Type.small, color = Palette.Sub)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = updateUrl, onValueChange = { updateUrl = it },
                    label = { Text("Update address") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Spacer(Modifier.height(10.dp))
                Row {
                    GlassButton("Save", null, { Repo.updateSettings { it.copy(updateUrl = updateUrl.trim()) }; updateMsg = "Saved" })
                    Spacer(Modifier.width(10.dp))
                    GlassButton("Check for update", Icons.Filled.SystemUpdate, {
                        Repo.updateSettings { it.copy(updateUrl = updateUrl.trim()) }
                        if (!ctx.packageManager.canRequestPackageInstalls()) {
                            updateMsg = "Allow Morpheus Deals to install updates, then tap again."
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
                    })
                }
                updateMsg?.let { Spacer(Modifier.height(6.dp)); Text(it, style = Type.small, color = Palette.Teal) }
            }
        }

        item { SearchTester(state) }

        item {
            GlassCard(glow = Palette.Violet) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Science, null, tint = Palette.Violet, modifier = Modifier.size(20.dp))
                    Text("  Test a product page", style = Type.title, color = Palette.Text)
                }
                Spacer(Modifier.height(6.dp))
                Text("See exactly what the app reads from any link.", style = Type.small, color = Palette.Sub)
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    testLinks.forEach { (label, link) -> GlassButton(label, null, { url = link }) }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = url, onValueChange = { url = it }, label = { Text("Product link") },
                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    value = size, onValueChange = { size = it }, label = { Text("Size (optional, Size 5)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlowButton(if (running) "Loading…" else "Run test", Icons.Filled.Science, {
                        running = true; page = null; ex = null
                        scope.launch {
                            val p = PageLoader(ctx).load(url.trim())
                            page = p
                            ex = if (p.error == null) Extractor.extract(StoreId.fromUrl(url), p, size.trim().ifBlank { null }) else null
                            running = false
                        }
                    }, enabled = !running && url.startsWith("http"), brush = RoseBrush, glow = Palette.Rose, textColor = androidx.compose.ui.graphics.Color.White)
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { onTrack(url.trim()) }, enabled = url.startsWith("http")) { Text("Track this") }
                }
                page?.let { p ->
                    Spacer(Modifier.height(12.dp))
                    Text("${StoreId.fromUrl(p.url).label} · ${p.text.length} chars · ${p.ld.size} data blocks", style = Type.small, color = Palette.Faint)
                    p.error?.let { Text(it, style = Type.small, color = Palette.Danger) }
                    ex?.let { e ->
                        Text(e.title, style = Type.body.copy(fontWeight = FontWeight.SemiBold), color = Palette.Text)
                        Row(verticalAlignment = Alignment.Bottom) {
                            GradientText(money(e.priceCents), Type.bigPrice, GoldBrush)
                            e.regularCents?.let { Text("  was ${money(it)}", style = Type.body, color = Palette.Faint) }
                        }
                        Text("Price from: ${e.priceSource ?: "not found"}", style = Type.small, color = Palette.Sub)
                        Text("On sale: ${if (e.onSale) "yes — ${e.saleText}" else "no"}" + (e.saleEnds?.let { " · ends $it" } ?: ""), style = Type.small, color = Palette.Sub)
                        val each = e.units?.let { u -> e.priceCents?.let { perUnit(it.toDouble() / u) } }
                        Text("Pack: ${e.units ?: "unknown"}" + (each?.let { " · $it each" } ?: ""), style = Type.small, color = Palette.Sub)
                        Spacer(Modifier.height(6.dp))
                        e.debug.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Palette.Faint) }
                        Spacer(Modifier.height(6.dp))
                        Text(e.window.take(900), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Palette.Faint)
                    }
                }
            }
        }
    }
}

/** Runs one store's search exactly like the automatic search does, and shows what it saw. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchTester(state: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var store by remember { mutableStateOf(StoreId.MEIJER) }
    var query by remember { mutableStateOf("Coca Cola") }
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<List<String>>(emptyList()) }

    GlassCard(glow = Palette.Cyan) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, null, tint = Palette.Cyan, modifier = Modifier.size(20.dp))
            Text("  Test a store search", style = Type.title, color = Palette.Text)
        }
        Spacer(Modifier.height(6.dp))
        Text("Runs the same search the app does on its own and shows everything it saw.", style = Type.small, color = Palette.Sub)
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (StoreId.builtins + state.customStores).forEach { s ->
                if (s == store) GlowButton(s.label, null, { store = s }, brush = TealBrush, glow = Palette.Teal, textColor = androidx.compose.ui.graphics.Color(0xFF00281F))
                else GlassButton(s.label, null, { store = s })
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Search for") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlowButton(if (running) "Searching… (up to 30s)" else "Run search", Icons.Filled.Search, {
                running = true
                report = emptyList()
                scope.launch {
                    val lines = mutableListOf<String>()
                    val r = StoreSearch.find(ctx, store, query.trim(), query.trim(), lines)
                    r.onFailure { lines += "Result: ${it.message}" }
                    r.onSuccess { lines += "Result: ${it.size} candidate(s)" }
                    report = lines
                    running = false
                }
            }, enabled = !running && query.isNotBlank(), brush = TealBrush, glow = Palette.Teal, textColor = androidx.compose.ui.graphics.Color(0xFF00281F))
            Spacer(Modifier.width(8.dp))
            if (report.isNotEmpty()) TextButton(onClick = {
                clipboard.setText(androidx.compose.ui.text.AnnotatedString("Morpheus Deals ${BuildConfig.VERSION_NAME} search report\n" + report.joinToString("\n")))
            }) { Text("Copy report") }
        }
        if (report.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            report.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Palette.Sub) }
        }
    }
}

private fun setHour(ctx: Context, h: Int) {
    Repo.updateSettings { it.copy(checkHour = h) }
    DailyCheckWorker.schedule(ctx, h)
}

private fun hourLabel(h: Int): String {
    val ampm = if (h < 12) "AM" else "PM"
    val hh = if (h % 12 == 0) 12 else h % 12
    return "$hh:00 $ampm"
}
