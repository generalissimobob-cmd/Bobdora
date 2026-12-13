package com.morpheus.deals.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.morpheus.deals.MainActivity
import com.morpheus.deals.data.AppState
import com.morpheus.deals.data.Item
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.StoreId
import com.morpheus.deals.data.TrackedProduct
import com.morpheus.deals.work.Checker

@Composable
fun DealsScreen(state: AppState, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val status by Checker.status.collectAsState()
    val deals = state.items.filter { it.dealProducts.isNotEmpty() }
    val broken = state.items.sumOf { i -> i.products.count { it.error != null } }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader("Deals", "Last full check: ${ago(state.settings.lastFullCheck)}")
            Spacer(Modifier.padding(4.dp))
            Button(onClick = { Checker.startCheckAll(ctx) }, enabled = status == null) {
                Text(status ?: "Check all now")
            }
        }
        when {
            state.items.isEmpty() -> item { EmptyHint() }
            deals.isEmpty() -> item {
                Text("Nothing on your list is on sale right now. Watching ${state.items.size} item(s).")
            }
        }
        items(deals, key = { it.id }) { item -> DealCard(item) { onOpen(item.id) } }
        if (broken > 0) item {
            Text(
                "$broken product page(s) couldn't be read. Open the item to see why.",
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun DealCard(item: Item, onClick: () -> Unit) {
    val top = item.dealProducts.first()
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("${storeLabel(top)} · ${money(top.priceCents)}" +
                (top.unitCents?.let { " · ${perUnit(it)}/${item.unitLabel}" } ?: ""))
            top.dealLabel?.let { Text(it, fontWeight = FontWeight.SemiBold) }
            top.saleEnds?.let { Text("Ends $it", style = MaterialTheme.typography.bodySmall) }
            val best = item.best
            if (best != null && best.id != top.id) {
                Text(
                    "Cheapest per ${item.unitLabel} right now: ${storeLabel(best)} at ${best.unitCents?.let(::perUnit)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (item.dealProducts.size > 1) {
                Text("+${item.dealProducts.size - 1} more deal(s)", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun EmptyHint() {
    Text(
        "Your list is empty. In the Costco, Walmart, Meijer or Target app (or your browser), open a product, " +
            "tap Share, and pick Morpheus Deals. You can also paste a link on the My Items tab.",
    )
}

@Composable
fun ItemsScreen(state: AppState, onOpen: (String) -> Unit, onAddLink: (String) -> Unit) {
    var showLink by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            ScreenHeader("My Items", "${state.items.size} item(s)")
            OutlinedButton(onClick = { showLink = true }) { Text("Add by link") }
        }
        if (state.items.isEmpty()) item { EmptyHint() }
        items(state.items, key = { it.id }) { item ->
            Card(Modifier.fillMaxWidth().clickable { onOpen(item.id) }) {
                Column(Modifier.padding(14.dp)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    val best = item.best
                    Text(
                        if (best != null) "Best: ${storeLabel(best)} · ${money(best.priceCents)} · ${best.unitCents?.let(::perUnit)}/${item.unitLabel}"
                        else "No price yet",
                    )
                    val stores = item.products.map { it.store.label }.distinct().joinToString(", ")
                    Text("Tracking at: $stores", style = MaterialTheme.typography.bodySmall)
                    if (item.dealProducts.isNotEmpty()) Text("ON SALE", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    if (item.products.any { it.error != null }) Text("Some pages couldn't be read", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    if (showLink) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showLink = false },
            title = { Text("Add by link") },
            text = {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = { Text("Product page link") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    MainActivity.findUrl(text)?.let(onAddLink)
                    showLink = false
                }) { Text("Next") }
            },
            dismissButton = { TextButton(onClick = { showLink = false }) { Text("Cancel") } },
        )
    }
}

/** Shown when a link is shared into the app. */
@Composable
fun AddProductDialog(url: String, items: List<Item>, onDone: (String?) -> Unit) {
    val ctx = LocalContext.current
    val store = StoreId.fromUrl(url)
    var target by remember { mutableStateOf<String?>(null) } // null = new item
    var name by remember { mutableStateOf("") }
    var size by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("Add ${store.label} product") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(url, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (store == StoreId.OTHER) {
                    Text("This store isn't one of the built-in ones. The app will still try to read its price.", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = size, onValueChange = { size = it },
                    label = { Text("Size, if the page has several (e.g. Size 5)") },
                    singleLine = true,
                )
                Spacer(Modifier.padding(6.dp))
                Text("Add to:", fontWeight = FontWeight.SemiBold)
                Row(
                    Modifier.fillMaxWidth().selectable(selected = target == null, onClick = { target = null }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = target == null, onClick = { target = null })
                    Text("A new item")
                }
                if (target == null) {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Name (optional — filled in from the page)") },
                        singleLine = true,
                    )
                }
                items.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = target == item.id, onClick = { target = item.id }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = target == item.id, onClick = { target = item.id })
                        Text(item.name)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val product = TrackedProduct(store = store, url = url, variant = size.trim().ifBlank { null })
                val existing = target
                val itemId = if (existing == null) {
                    val item = Item(name = name.trim().ifBlank { Checker.NEW_ITEM }, products = listOf(product))
                    Repo.addItem(item)
                    item.id
                } else {
                    Repo.addProduct(existing, product)
                    existing
                }
                Checker.startRefreshAllFor(ctx, itemId, url, nameNewItem = existing == null)
                onDone(itemId)
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel") } },
    )
}

@Composable
fun Pill(text: String) {
    Text(
        text,
        modifier = Modifier.padding(end = 6.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
fun SpacerW(w: Int) = Spacer(Modifier.width(w.dp))
