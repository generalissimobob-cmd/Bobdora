package com.morpheus.deals.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.morpheus.deals.data.AppState
import com.morpheus.deals.data.Item
import com.morpheus.deals.data.PendingMatch
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.StoreId
import com.morpheus.deals.data.TrackedProduct
import com.morpheus.deals.scrape.StoreSearch
import com.morpheus.deals.work.AutoFinder
import com.morpheus.deals.work.Checker

/** One item, every store: best deal up top, then each store ranked by price per unit. */
@Composable
fun ItemScreen(state: AppState, itemId: String, pad: PaddingValues, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val busy by Checker.busy.collectAsState()
    val searching by AutoFinder.status.collectAsState()
    val itm = state.items.firstOrNull { it.id == itemId } ?: return

    var menu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var unitsFor by remember { mutableStateOf<TrackedProduct?>(null) }
    var browse by remember { mutableStateOf<StoreId?>(null) }

    // Opening an item checks every store on its own (weekly at most).
    LaunchedEffect(itemId) {
        if (Look.live && AutoFinder.isStale(itm.lastAutoSearch)) AutoFinder.start(ctx, itemId)
    }

    val best = itm.best
    val worstUnit = itm.worst?.unitCents
    val rows = itm.products.sortedWith(compareBy<TrackedProduct>({ it.unitCents ?: Double.MAX_VALUE }, { it.priceCents ?: Int.MAX_VALUE }))
    val refreshing = itm.products.any { it.id in busy }
    val searchText = searching[itemId]

    LazyColumn(contentPadding = screenPad(pad), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                Spacer(Modifier.weight(1f))
                Box {
                    GlassIconButton(Icons.Filled.MoreVert, "Item options", { menu = true })
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Rename / compare per…") }, leadingIcon = { Icon(Icons.Filled.Edit, null) }, onClick = { menu = false; editing = true })
                        DropdownMenuItem(text = { Text("Delete item") }, leadingIcon = { Icon(Icons.Filled.Delete, null) }, onClick = { menu = false; confirmDelete = true })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            GradientText(itm.name, Type.screenTitle, TitleBrush, maxLines = 2)
            Text(
                "Compared per ${itm.unitLabel} · ${itm.products.map { it.store }.distinct().size} stores · checked ${ago(itm.products.maxOfOrNull { it.lastChecked } ?: 0)}",
                style = Type.small, color = Palette.Sub,
            )
        }

        item { HeroCard(itm, best, worstUnit) }

        if (searchText != null) item {
            GlassCard(glow = Palette.Cyan, strength = 0.8f, elevation = 10.dp, padding = PaddingValues(14.dp)) {
                Text(searchText, style = Type.small, color = Palette.Cyan)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Palette.Cyan, trackColor = Color.White.copy(alpha = 0.08f))
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("All stores", Modifier.weight(1f))
                GlassButton(
                    if (refreshing) "Checking…" else "Refresh all", Icons.Filled.Refresh,
                    { Checker.startRefreshItem(ctx, itemId) }, enabled = !refreshing,
                )
            }
        }

        items(rows, key = { it.id }) { p ->
            StoreRow(
                itm, p, isBest = p.id == best?.id, worstUnit = worstUnit, busy = p.id in busy,
                onRefresh = { Checker.startRefresh(ctx, itemId, p.id) },
                onOpen = { openUrl(ctx, p.url) },
                onUnits = { unitsFor = p },
                onRemove = { Repo.removeProduct(itemId, p.id) },
            )
        }

        if (itm.pending.isNotEmpty()) {
            item { SectionLabel("Possible matches — same thing?") }
            items(itm.pending, key = { it.id }) { m ->
                PendingRow(
                    m,
                    onYes = { AutoFinder.accept(ctx, itemId, m) },
                    onNo = { AutoFinder.reject(itemId, m) },
                    onView = { openUrl(ctx, m.url) },
                )
            }
        }

        if (itm.storeNotes.isNotEmpty()) {
            item { SectionLabel("Other stores") }
            items(itm.storeNotes.entries.toList(), key = { "note-" + it.key.name }) { (store, note) ->
                GlassCard(glow = storeColors(store).first, strength = 0.6f, elevation = 6.dp, padding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StoreDot(store, 12.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(StoreId.live(store).label, style = Type.body.copy(fontWeight = FontWeight.SemiBold), color = Palette.Text, modifier = Modifier.weight(1f))
                        GlassButton("Look myself", Icons.Filled.Search, { browse = store })
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(note.removeSuffix(" Tap Look myself.").removeSuffix(" Tap Look myself to double-check."), style = Type.small, color = Palette.Faint)
                }
            }
        }

        item { TargetCard(itm) }
    }

    // ---- dialogs ----
    if (editing) {
        var name by remember { mutableStateOf(itm.name) }
        var unit by remember { mutableStateOf(itm.unitLabel) }
        AlertDialog(
            onDismissRequest = { editing = false }, containerColor = Palette.Panel,
            title = { Text("Edit item", style = Type.title) },
            text = {
                Column {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    Text("Put the size in the name (Size 5) and every store is checked for that size.", style = Type.small, color = Palette.Faint)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Compare per (can, diaper…)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Repo.updateItem(itemId) { it.copy(name = name.trim().ifBlank { it.name }, unitLabel = unit.trim().ifBlank { "unit" }) }
                    editing = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
        )
    }

    unitsFor?.let { p ->
        var text by remember(p.id) { mutableStateOf((p.unitCount ?: "").toString()) }
        AlertDialog(
            onDismissRequest = { unitsFor = null }, containerColor = Palette.Panel,
            title = { Text("${plural(itm.unitLabel, 2).replaceFirstChar { it.uppercase() }} in this pack", style = Type.title) },
            text = {
                Column {
                    Text(p.title, style = Type.small, color = Palette.Sub)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = text, onValueChange = { text = it.filter(Char::isDigit) },
                        label = { Text("Count") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Repo.updateItem(itemId) { cur ->
                        cur.copy(products = cur.products.map {
                            if (it.url == p.url && it.variant == p.variant) it.copy(unitOverride = text.toIntOrNull()?.takeIf { n -> n > 0 }) else it
                        })
                    }
                    unitsFor = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { unitsFor = null }) { Text("Cancel") } },
        )
    }

    browse?.let { store ->
        val base = itm.products.firstOrNull { it.title.isNotBlank() }?.title ?: itm.name
        val query = (StoreSearch.queryFrom(base.replace(Regex("(?i)\\bsizes?\\s*\\d{1,2}(\\s*[-–]\\s*\\d{1,2})?"), " ")) +
            (itm.wantedSize?.let { " $it" } ?: "")).trim()
        BrowseDialog(
            startUrl = StoreSearch.browseUrl(store, query),
            store = store,
            onAdd = { url ->
                val product = TrackedProduct(store = StoreId.fromUrl(url).takeIf { it != StoreId.OTHER } ?: store, url = url, variant = itm.wantedSize)
                Repo.addProduct(itemId, product)
                Checker.startRefreshAllFor(ctx, itemId, url)
                browse = null
            },
            onClose = { browse = null },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false }, containerColor = Palette.Panel,
            title = { Text("Delete ${itm.name}?", style = Type.title) },
            text = { Text("This stops tracking it at every store.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; Repo.removeItem(itemId); onBack() }) { Text("Delete", color = Palette.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun HeroCard(item: Item, best: TrackedProduct?, worstUnit: Double?) {
    val headline = best ?: item.cheapest
    val incomplete = item.products.any { it.priceCents != null && it.unitCount == null && it.error == null }
    GlassCard(glow = Palette.Teal, elevation = 30.dp, modifier = Modifier.shine(), padding = PaddingValues(22.dp)) {
        Text(
            when {
                incomplete -> "BEST SO FAR · NOT EVERY STORE COMPARED"
                best != null -> "BEST DEAL RIGHT NOW"
                else -> "LOWEST PRICE RIGHT NOW"
            },
            style = Type.label, color = if (incomplete) Palette.GoldHi else Palette.Teal,
        )
        Spacer(Modifier.height(6.dp))
        if (headline == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Palette.Teal, strokeWidth = 2.5.dp)
                Spacer(Modifier.width(12.dp))
                Text("Checking every store…", style = Type.title, color = Palette.Text)
            }
            return@GlassCard
        }
        if (best != null) {
            Row(verticalAlignment = Alignment.Bottom) {
                GradientText(perUnit(best.unitCents!!), Type.hero, TealBrush)
                Spacer(Modifier.width(8.dp))
                Text("per ${item.unitLabel}", style = Type.title, color = Palette.TealHi, modifier = Modifier.padding(bottom = 8.dp))
            }
        } else {
            GradientText(money(headline.priceCents), Type.hero, TealBrush)
        }
        Spacer(Modifier.height(4.dp))
        StoreTag(headline.store, storeLabel(headline), style = Type.body.copy(fontWeight = FontWeight.SemiBold), color = Palette.Text)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            GradientText(money(headline.priceCents), Type.title, GoldBrush)
            packText(headline, item)?.let {
                Spacer(Modifier.width(6.dp))
                Text("for $it", style = Type.body, color = Palette.Sub)
            }
            headline.regularCents?.let {
                Spacer(Modifier.width(10.dp))
                Text(money(it), style = Type.body.copy(textDecoration = TextDecoration.LineThrough), color = Palette.Faint)
            }
        }
        if (headline.isDeal) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill(headline.dealLabel ?: "Sale", RoseBrush, textColor = Color.White, pulse = true)
                headline.saleEnds?.let { Text("  ends $it", style = Type.small, color = Palette.GoldHi) }
            }
        }
        val missing = item.products.filter { it.priceCents != null && it.unitCount == null && it.error == null }
        if (missing.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                missing.joinToString(", ") { storeLabel(it) } + " not compared yet — pack size needed below",
                style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = Palette.GoldHi,
            )
        }
        if (best != null && worstUnit != null && worstUnit > best.unitCents!! + 0.05) {
            Spacer(Modifier.height(10.dp))
            Text(
                "${perUnit(worstUnit - best.unitCents!!)} per ${item.unitLabel} less than the priciest store",
                style = Type.small, color = Palette.Sub,
            )
        }
        if (best == null) {
            Spacer(Modifier.height(8.dp))
            Text("Pack counts aren't known yet, so this is the lowest shelf price. Tap ⋮ › Pack count on a store to compare per ${item.unitLabel}.", style = Type.small, color = Palette.Sub)
        }
    }
}

@Composable
private fun StoreRow(
    item: Item, p: TrackedProduct, isBest: Boolean, worstUnit: Double?, busy: Boolean,
    onRefresh: () -> Unit, onOpen: () -> Unit, onUnits: () -> Unit, onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val glow = when {
        isBest -> Palette.Teal
        p.isDeal -> Palette.Rose
        else -> storeColors(p.store).first.copy(alpha = 0.7f)
    }
    GlassCard(glow = glow, strength = if (isBest) 1.1f else 0.85f, elevation = if (isBest) 22.dp else 12.dp, padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StoreDot(p.store, 14.dp)
                    Spacer(Modifier.width(9.dp))
                    Text(storeLabel(p), style = Type.title.copy(fontSize = Type.body.fontSize), color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (isBest) {
                        Spacer(Modifier.width(8.dp))
                        val incomplete = item.products.any { it.priceCents != null && it.unitCount == null && it.error == null }
                        Pill(if (incomplete) "So far" else "Best", TealBrush, textColor = Color(0xFF00281F))
                    }
                    else if (p.isDeal) { Spacer(Modifier.width(8.dp)); Pill("Sale", RoseBrush, textColor = Color.White) }
                }
                if (p.title.isNotBlank()) {
                    Text(p.title, style = Type.small, color = Palette.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box {
                Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                    TextButton(onClick = { menu = true }, modifier = Modifier.size(34.dp), contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Filled.MoreVert, "Store options", tint = Palette.Sub)
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Refresh") }, leadingIcon = { Icon(Icons.Filled.Refresh, null) }, onClick = { menu = false; onRefresh() })
                    DropdownMenuItem(text = { Text("Open store page") }, leadingIcon = { Icon(Icons.Filled.Public, null) }, onClick = { menu = false; onOpen() })
                    DropdownMenuItem(text = { Text("Pack count") }, leadingIcon = { Icon(Icons.Filled.Inventory2, null) }, onClick = { menu = false; onUnits() })
                    DropdownMenuItem(text = { Text("Remove store") }, leadingIcon = { Icon(Icons.Filled.Delete, null) }, onClick = { menu = false; onRemove() })
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (busy && p.priceCents == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), color = Palette.Cyan, strokeWidth = 2.dp)
                Text("  Checking ${p.store.label}…", style = Type.small, color = Palette.Cyan)
            }
        } else if (p.priceCents != null) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        GradientText(money(p.priceCents), Type.price, if (p.isDeal) GoldBrush else TitleBrush)
                        p.regularCents?.let {
                            Spacer(Modifier.width(8.dp))
                            Text(money(it), style = Type.small.copy(textDecoration = TextDecoration.LineThrough), color = Palette.Faint, modifier = Modifier.padding(bottom = 4.dp))
                        }
                    }
                    packText(p, item)?.let { Text("for $it", style = Type.small, color = Palette.Sub) }
                }
                p.unitCents?.let { u ->
                    Column(horizontalAlignment = Alignment.End) {
                        GradientText(perUnit(u), Type.price, if (isBest) TealBrush else TitleBrush)
                        Text("per ${item.unitLabel}", style = Type.small, color = Palette.Sub)
                    }
                }
            }
            if (p.unitCount == null && p.error == null) {
                Spacer(Modifier.height(10.dp))
                PackCountPrompt(item, p)
            }
            p.unitCents?.let { u ->
                if (worstUnit != null && worstUnit > 0) {
                    Spacer(Modifier.height(10.dp))
                    PriceBar((u / worstUnit).toFloat(), if (isBest) TealBrush else TitleBrush, if (isBest) Palette.Teal else Palette.Violet)
                }
            }
            if (p.history.size >= 2) {
                Spacer(Modifier.height(8.dp))
                Sparkline(p.history.takeLast(30).map { it.priceCents }, if (isBest) Palette.Teal else Palette.Violet)
            }
            val bits = listOfNotNull(
                p.dealLabel?.takeIf { p.isDeal },
                p.saleEnds?.let { "ends $it" },
                p.usualCents?.let { "usually ${money(it)}" },
                "checked ${ago(p.lastChecked)}",
            )
            Spacer(Modifier.height(6.dp))
            Text(bits.joinToString(" · "), style = Type.small, color = if (p.isDeal) Palette.GoldHi else Palette.Faint)
        }
        p.error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = Type.small, color = Palette.Danger)
        }
        p.priceSource?.let { Text("Price read from: $it", style = Type.small.copy(fontSize = Type.label.fontSize), color = Palette.Faint) }
    }
}

/** Asked once, only when a store's page doesn't say how many are in the pack. */
@Composable
private fun PackCountPrompt(item: Item, p: TrackedProduct) {
    var text by remember(p.id) { mutableStateOf("") }
    Column(
        Modifier
            .fillMaxWidth()
            .glass(androidx.compose.foundation.shape.RoundedCornerShape(18.dp), glow = Palette.Gold, elevation = 6.dp, strength = 0.8f)
            .padding(12.dp),
    ) {
        Text(
            "How many ${plural(item.unitLabel, 2)} in ${p.store.label}'s${item.wantedSize?.let { " $it" } ?: ""} pack?",
            style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = Palette.GoldHi,
        )
        Text("The page doesn't say. You only enter this once.", style = Type.small, color = Palette.Sub)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text, onValueChange = { text = it.filter(Char::isDigit).take(4) },
                placeholder = { Text("Count on the box") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            GlowButton("Save", Icons.Filled.Check, {
                val n = text.toIntOrNull()?.takeIf { it > 0 } ?: return@GlowButton
                // Same page = same pack, for every location row.
                Repo.updateItem(item.id) { cur ->
                    cur.copy(products = cur.products.map { if (it.url == p.url && it.variant == p.variant) it.copy(unitOverride = n) else it })
                }
            }, enabled = text.toIntOrNull() != null)
        }
    }
}

@Composable
private fun PendingRow(m: PendingMatch, onYes: () -> Unit, onNo: () -> Unit, onView: () -> Unit) {
    GlassCard(glow = Palette.Gold, strength = 0.8f, elevation = 10.dp, padding = PaddingValues(14.dp)) {
        StoreTag(m.store, StoreId.live(m.store).label, color = Palette.Text)
        Spacer(Modifier.height(4.dp))
        Text(m.title, style = Type.small, color = Palette.Sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlowButton("Same item", Icons.Filled.Check, onYes, brush = TealBrush, glow = Palette.Teal, textColor = Color(0xFF00281F))
            Spacer(Modifier.width(10.dp))
            GlassIconButton(Icons.Filled.Close, "Not a match", onNo, tint = Palette.Rose, glow = Palette.Rose, size = 42.dp)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onView) { Text("View", color = Palette.Sub) }
        }
    }
}

@Composable
private fun TargetCard(item: Item) {
    var text by remember(item.id) { mutableStateOf(item.targetUnitCents?.let { "%.1f".format(it) } ?: "") }
    GlassCard(glow = Palette.Gold, strength = 0.7f, elevation = 8.dp, padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.NotificationsActive, null, tint = Palette.Gold, modifier = Modifier.size(18.dp))
            Text("  Price alert", style = Type.body.copy(fontWeight = FontWeight.SemiBold), color = Palette.Text)
        }
        Text("Sales always alert you. Also alert when any store drops to this per-${item.unitLabel} price:", style = Type.small, color = Palette.Sub)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { v ->
                text = v.filter { it.isDigit() || it == '.' }
                val cents = text.toDoubleOrNull()
                Repo.updateItem(item.id) { it.copy(targetUnitCents = cents) }
            },
            label = { Text("¢ per ${item.unitLabel}") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
