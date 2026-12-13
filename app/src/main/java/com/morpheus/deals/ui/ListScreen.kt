package com.morpheus.deals.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.morpheus.deals.MainActivity
import com.morpheus.deals.data.AppState
import com.morpheus.deals.data.Item
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.StoreId
import com.morpheus.deals.data.TrackedProduct
import com.morpheus.deals.scrape.Extracted
import com.morpheus.deals.scrape.Extractor
import com.morpheus.deals.scrape.Matcher
import com.morpheus.deals.scrape.PageLoader
import com.morpheus.deals.scrape.PageResult
import com.morpheus.deals.scrape.Sizes
import com.morpheus.deals.scrape.StoreSearch
import com.morpheus.deals.work.AutoFinder
import com.morpheus.deals.work.Checker

@Composable
fun ListScreen(state: AppState, pad: PaddingValues, onOpen: (String) -> Unit, onAddLink: (String) -> Unit) {
    val searching by AutoFinder.status.collectAsState()
    var showLink by remember { mutableStateOf(false) }

    LazyColumn(contentPadding = screenPad(pad), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            ScreenHeader("Your list", "${state.items.size} items · every price, every store") {
                GlassButton("Add", Icons.Filled.Link, { showLink = true })
            }
        }
        if (state.items.isEmpty()) item {
            EmptyGlass(
                Icons.Filled.AutoAwesome, "Start your list",
                "Share a product from Costco, Walmart, Meijer or Target to Morpheus Deals, or tap Add and paste a link.",
            )
        }
        items(state.items, key = { it.id }) { item ->
            ItemSummaryCard(item, searching = searching[item.id], onClick = { onOpen(item.id) })
        }
    }

    if (showLink) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showLink = false },
            containerColor = Palette.Panel,
            title = { Text("Add by link", style = Type.title) },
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

/**
 * Shown when a link is shared into the app. It reads the page first, then needs at most two taps:
 * the size (only if the page sells several) and Add. Your other stores are searched automatically.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddProductDialog(url: String, items: List<Item>, onDone: (String?) -> Unit) {
    val ctx = LocalContext.current
    val store = StoreId.fromUrl(url)
    var page by remember { mutableStateOf<PageResult?>(null) }
    var info by remember { mutableStateOf<Extracted?>(null) }
    var size by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<String?>(null) }
    var targetTouched by remember { mutableStateOf(false) }

    LaunchedEffect(url) {
        val p = PageLoader(ctx).load(url, settleMs = 5000)
        page = p
        info = if (p.error == null) Extractor.extract(store, p) else null
    }

    val sizes = page?.sizes ?: emptyList()
    val title = info?.title?.takeIf { it.isNotBlank() } ?: page?.title?.takeIf { it.isNotBlank() }
    val needsSize = sizes.size > 1

    // Pick the matching item on your list automatically (same product, same size).
    fun bestItemFor(sz: String?): String? {
        val t = title ?: return null
        return items.firstOrNull { item ->
            val itemTitle = item.products.firstOrNull { it.title.isNotBlank() }?.title ?: item.name
            val sameSize = sz == null || item.wantedSize == null || Sizes.same(item.wantedSize, sz)
            sameSize && Matcher.score(itemTitle.replace(Regex("(?i)size\\s*\\d+"), ""), null, t.replace(Regex("(?i)size\\s*\\d+"), "")) >= Matcher.AUTO &&
                (sz == null || item.wantedSize == null || Sizes.same(item.wantedSize, sz))
        }?.id
    }
    LaunchedEffect(title, size) {
        if (!targetTouched) target = bestItemFor(size)
    }

    AlertDialog(
        onDismissRequest = { onDone(null) },
        containerColor = Palette.Panel,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StoreDot(store, 16.dp)
                Text("  Add from ${store.label}", style = Type.title)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (page == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Palette.Teal, strokeWidth = 2.dp)
                        Text("  Reading the page…", style = Type.body, color = Palette.Sub)
                    }
                } else {
                    Text(title?.let { Sizes.retitle(it, size ?: "").takeIf { size != null } ?: it } ?: url, style = Type.body, color = Palette.Text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (!needsSize) info?.priceCents?.let { Text(money(it), style = Type.title, color = Palette.Gold) }
                }
                if (needsSize) {
                    Spacer(Modifier.height(14.dp))
                    SectionLabel("Which size?")
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        sizes.forEach { sz ->
                            val on = Sizes.same(sz, size)
                            if (on) GlowButton(sz, null, { size = sz })
                            else GlassButton(sz, null, { size = sz })
                        }
                    }
                }
                if (page != null && items.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    SectionLabel("Add to")
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val newLabel = "New item"
                        if (target == null) GlowButton(newLabel, null, { targetTouched = true; target = null }, brush = TealBrush, glow = Palette.Teal, textColor = androidx.compose.ui.graphics.Color(0xFF00281F))
                        else GlassButton(newLabel, null, { targetTouched = true; target = null })
                        items.forEach { item ->
                            if (target == item.id) GlowButton(item.name, null, { targetTouched = true; target = item.id }, brush = TealBrush, glow = Palette.Teal, textColor = androidx.compose.ui.graphics.Color(0xFF00281F))
                            else GlassButton(item.name, null, { targetTouched = true; target = item.id })
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Your other stores are found and checked automatically.", style = Type.small, color = Palette.Teal)
            }
        },
        confirmButton = {
            val ready = page != null && (!needsSize || size != null)
            TextButton(enabled = ready, onClick = {
                val chosenSize = size ?: Sizes.wanted(title)
                val product = TrackedProduct(store = store, url = url, variant = chosenSize, title = title ?: "")
                val existing = target
                val itemId = if (existing == null) {
                    val base = title?.let { StoreSearch.queryFrom(it.replace(Regex("(?i)\\bsizes?\\s*\\d{1,2}(\\s*[-–]\\s*\\d{1,2})?"), " ")) }
                        ?.takeIf { it.length >= 4 }
                    val name = listOfNotNull(base, chosenSize).joinToString(" ").ifBlank { Checker.NEW_ITEM }.take(44)
                    val item = Item(name = name, unitLabel = Checker.guessUnit(title ?: ""), products = listOf(product))
                    Repo.addItem(item)
                    item.id
                } else {
                    Repo.addProduct(existing, product)
                    existing
                }
                Checker.startRefreshAllFor(ctx, itemId, url, nameNewItem = true)
                AutoFinder.start(ctx, itemId)
                onDone(itemId)
            }) { Text(if (needsSize && size == null) "Pick a size" else "Add") }
        },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel") } },
    )
}
