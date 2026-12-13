package com.morpheus.deals.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.morpheus.deals.data.Item
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.StoreId
import com.morpheus.deals.data.TrackedProduct
import com.morpheus.deals.scrape.Candidate
import com.morpheus.deals.scrape.StoreSearch
import com.morpheus.deals.scrape.Units
import com.morpheus.deals.work.Checker
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ItemDetailScreen(itemId: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val state by Repo.state.collectAsState()
    val busy by Checker.busy.collectAsState()
    val itm = state.items.firstOrNull { it.id == itemId } ?: return
    val scope = rememberCoroutineScope()

    var renaming by remember { mutableStateOf(false) }
    var unitsFor by remember { mutableStateOf<TrackedProduct?>(null) }
    var sizeFor by remember { mutableStateOf<TrackedProduct?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var query by remember(itemId) { mutableStateOf(StoreSearch.queryFrom(itm.best?.title ?: itm.products.firstOrNull()?.title ?: itm.name)) }
    val results = remember(itemId) { mutableStateMapOf<StoreId, Result<List<Candidate>>>() }
    val searching = remember(itemId) { mutableStateMapOf<StoreId, Boolean>() }
    val sorted = itm.products.sortedBy { it.unitCents ?: Double.MAX_VALUE }
    val bestId = itm.best?.id

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Column(Modifier.weight(1f)) {
                    Text(itm.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Compared per ${itm.unitLabel}", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { renaming = true }) { Text("Edit") }
            }
            TargetField(itm)
        }

        items(sorted, key = { it.id }) { p ->
            ProductCard(
                item = itm, p = p, best = p.id == bestId, busy = p.id in busy,
                onRefresh = { Checker.startRefresh(ctx, itm.id, p.id) },
                onOpen = { openUrl(ctx, p.url) },
                onUnits = { unitsFor = p },
                onSize = { sizeFor = p },
                onRemove = { Repo.removeProduct(itm.id, p.id) },
            )
        }

        item {
            Text("Find at my other stores", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                label = { Text("Search for") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            val sourceTitle = itm.best?.title ?: itm.products.firstOrNull()?.title ?: itm.name
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StoreId.main.filter { StoreSearch.searchUrl(it, "x") != null }.forEach { store ->
                    OutlinedButton(
                        enabled = searching[store] != true,
                        onClick = {
                            searching[store] = true
                            scope.launch {
                                results[store] = StoreSearch.find(ctx, store, query, sourceTitle)
                                searching[store] = false
                            }
                        },
                    ) { Text(if (searching[store] == true) "Searching…" else store.label) }
                }
            }
            Text(
                "Chief: search isn't built in yet. Share a product link from Chief's site to add it.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        results.forEach { (store, res) ->
            item(key = "res-$store") {
                Column {
                    Text(store.label, fontWeight = FontWeight.SemiBold)
                    res.onFailure { Text(it.message ?: "Search failed", color = MaterialTheme.colorScheme.error) }
                    res.onSuccess { list ->
                        if (list.isEmpty()) Text("No matching products found. Try a shorter search.")
                        list.forEach { c ->
                            val already = itm.products.any { it.url.substringBefore("?") == c.url.substringBefore("?") }
                            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(c.title, style = MaterialTheme.typography.bodyMedium)
                                    Row {
                                        TextButton(enabled = !already, onClick = {
                                            val np = TrackedProduct(store = c.store, url = c.url, title = c.title, parsedUnits = Units.parse(c.title))
                                            Repo.addProduct(itm.id, np)
                                            Checker.startRefreshAllFor(ctx, itm.id, np.url)
                                        }) { Text(if (already) "Tracking" else "✓ Same item — track it") }
                                        TextButton(onClick = { openUrl(ctx, c.url) }) { Text("View") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            TextButton(onClick = { confirmDelete = true }) {
                Text("Delete this item", color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (renaming) {
        var name by remember { mutableStateOf(itm.name) }
        var unit by remember { mutableStateOf(itm.unitLabel) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Edit item") },
            text = {
                Column {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Compare per (can, diaper…)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Repo.updateItem(itm.id) { it.copy(name = name.trim().ifBlank { it.name }, unitLabel = unit.trim().ifBlank { "unit" }) }
                    renaming = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }

    unitsFor?.let { p ->
        var text by remember(p.id) { mutableStateOf((p.unitCount ?: "").toString()) }
        AlertDialog(
            onDismissRequest = { unitsFor = null },
            title = { Text("How many ${itm.unitLabel}s?") },
            text = {
                Column {
                    Text(p.title, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = text, onValueChange = { text = it.filter(Char::isDigit) },
                        label = { Text("Count in this pack") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Repo.updateProduct(itm.id, p.id) { it.copy(unitOverride = text.toIntOrNull()?.takeIf { n -> n > 0 }) }
                    unitsFor = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { unitsFor = null }) { Text("Cancel") } },
        )
    }

    sizeFor?.let { p ->
        var text by remember(p.id) { mutableStateOf(p.variant ?: "") }
        AlertDialog(
            onDismissRequest = { sizeFor = null },
            title = { Text("Size / option") },
            text = {
                Column {
                    Text("For pages that list several sizes. The app reads only this size's price.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("e.g. Size 5 (blank = none)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = text.trim().ifBlank { null }
                    // Apply to every location row of this same page.
                    Repo.updateItem(itm.id) { cur ->
                        cur.copy(products = cur.products.map { if (it.url == p.url && it.variant == p.variant) it.copy(variant = v, parsedUnits = null) else it })
                    }
                    sizeFor = null
                    Checker.startRefreshAllFor(ctx, itm.id, p.url)
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { sizeFor = null }) { Text("Cancel") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${itm.name}?") },
            text = { Text("This stops tracking it at every store.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; Repo.removeItem(itm.id); onBack() }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TargetField(item: Item) {
    var text by remember(item.id) { mutableStateOf(item.targetUnitCents?.let { "%.1f".format(it) } ?: "") }
    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v.filter { it.isDigit() || it == '.' }
            val cents = text.toDoubleOrNull()
            Repo.updateItem(item.id) { it.copy(targetUnitCents = cents) }
        },
        label = { Text("Also alert me at or below (¢ per ${item.unitLabel})") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProductCard(
    item: Item, p: TrackedProduct, best: Boolean, busy: Boolean,
    onRefresh: () -> Unit, onOpen: () -> Unit, onUnits: () -> Unit, onSize: () -> Unit, onRemove: () -> Unit,
) {
    val colors = if (best) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else CardDefaults.cardColors()
    Card(Modifier.fillMaxWidth(), colors = colors) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(storeLabel(p), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                SpacerW(8)
                if (best) Pill("BEST DEAL")
                if (p.isDeal || item.hitsTarget(p)) Pill("ON SALE")
            }
            if (p.title.isNotBlank()) Text(p.title, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            p.variant?.let { Text("Size: $it", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold) }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(money(p.priceCents), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                p.regularCents?.let {
                    SpacerW(8)
                    Text(money(it), textDecoration = TextDecoration.LineThrough)
                }
                p.unitCents?.let {
                    SpacerW(8)
                    Text("${perUnit(it)}/${item.unitLabel}")
                }
            }
            Text(
                "${p.unitCount?.let { "$it ${item.unitLabel}s" } ?: "Count unknown — tap Count"} · checked ${ago(p.lastChecked)}",
                style = MaterialTheme.typography.bodySmall,
            )
            p.dealLabel?.let { Text(it, fontWeight = FontWeight.SemiBold) }
            p.saleEnds?.let { Text("Ends $it", style = MaterialTheme.typography.bodySmall) }
            p.usualCents?.let { Text("Usual price: ${money(it)}", style = MaterialTheme.typography.bodySmall) }
            p.priceSource?.let { Text("Price from: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            p.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            FlowRow {
                TextButton(onClick = onRefresh, enabled = !busy) { Text(if (busy) "Checking…" else "Refresh") }
                TextButton(onClick = onOpen) { Text("Open") }
                TextButton(onClick = onUnits) { Text("Count") }
                TextButton(onClick = onSize) { Text("Size") }
                TextButton(onClick = onRemove) { Text("Remove") }
            }
        }
    }
}
