package com.morpheus.deals.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.morpheus.deals.data.AppState
import com.morpheus.deals.data.Item
import com.morpheus.deals.data.TrackedProduct
import com.morpheus.deals.work.Checker

@Composable
fun DealsScreen(state: AppState, pad: PaddingValues, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val status by Checker.status.collectAsState()
    val deals = state.items.mapNotNull { item -> item.dealProducts.firstOrNull()?.let { item to it } }
    val stores = state.items.flatMap { i -> i.products.map { it.store } }.distinct().size
    val broken = state.items.sumOf { i -> i.products.count { it.error != null } }

    LazyColumn(contentPadding = screenPad(pad), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            ScreenHeader(
                "Deals",
                when {
                    deals.isEmpty() -> "Watching ${state.items.size} items · checked ${ago(state.settings.lastFullCheck)}"
                    else -> "${deals.size} on sale now · checked ${ago(state.settings.lastFullCheck)}"
                },
            )
        }
        item {
            GlowButton(status ?: "Check every store now", Icons.Filled.Bolt, { Checker.startCheckAll(ctx) }, enabled = status == null)
        }
        when {
            state.items.isEmpty() -> item {
                EmptyGlass(
                    Icons.Filled.AutoAwesome, "Start your list",
                    "Open a product in any store's app, tap Share, and pick Morpheus Deals. The app finds it at your other stores on its own.",
                )
            }
            deals.isEmpty() -> item {
                EmptyGlass(
                    Icons.Filled.AutoAwesome, "Nothing on sale right now",
                    "Watching ${state.items.size} items across $stores stores. You'll get a notification the moment one drops.",
                )
            }
        }
        items(deals, key = { it.first.id }) { (item, p) -> DealCard(item, p) { onOpen(item.id) } }
        if (deals.isEmpty() && state.items.isNotEmpty()) {
            item { SectionLabel("Best prices right now") }
            items(state.items, key = { "best-" + it.id }) { item -> ItemSummaryCard(item, onClick = { onOpen(item.id) }) }
        }
        if (broken > 0) item {
            Text(
                "$broken store page(s) couldn't be read. Open the item to see why.",
                style = Type.small, color = Palette.Danger, modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
    }
}

@Composable
private fun DealCard(item: Item, p: TrackedProduct, onClick: () -> Unit) {
    GlassCard(glow = Palette.Rose, onClick = onClick, modifier = Modifier.shine()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.name, style = Type.title, color = Palette.Text, modifier = Modifier.weight(1f), maxLines = 1)
            Pill(if (p.onSale) "Sale" else "Deal", RoseBrush, textColor = androidx.compose.ui.graphics.Color.White, pulse = true)
        }
        Spacer(Modifier.height(6.dp))
        StoreTag(p.store, storeLabel(p))
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            GradientText(money(p.priceCents), Type.bigPrice, GoldBrush)
            p.regularCents?.let {
                Spacer(Modifier.width(10.dp))
                Text(money(it), style = Type.body.copy(textDecoration = TextDecoration.LineThrough), color = Palette.Faint, modifier = Modifier.padding(bottom = 6.dp))
            }
        }
        packText(p, item)?.let { Text("for $it", style = Type.body, color = Palette.Sub) }
        val save = p.regularCents?.let { r -> p.priceCents?.let { r - it } }
        if (save != null && save > 0) {
            val pct = (save * 100.0 / p.regularCents!!).toInt()
            Text("Save ${money(save)} · $pct% off", style = Type.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), color = Palette.Teal)
        } else p.dealLabel?.let { Text(it, style = Type.body, color = Palette.Teal) }
        unitWithPack(p, item)?.let { Text(it, style = Type.small, color = Palette.Sub) }
        p.saleEnds?.let {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Schedule, contentDescription = null, tint = Palette.Gold, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("Ends $it", style = Type.small, color = Palette.GoldHi)
            }
        }
    }
}

/** The card used on the List tab: headline price, which store and pack, and who else carries it. */
@Composable
fun ItemSummaryCard(item: Item, searching: String? = null, onClick: () -> Unit) {
    val top = item.headline
    val onSale = item.dealProducts.isNotEmpty()
    GlassCard(glow = if (onSale) Palette.Rose else Palette.Violet, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.name, style = Type.title, color = Palette.Text, modifier = Modifier.weight(1f), maxLines = 1)
            if (onSale) Pill("Sale", RoseBrush, textColor = androidx.compose.ui.graphics.Color.White, pulse = true)
        }
        Spacer(Modifier.height(10.dp))
        if (top == null) {
            Text(
                if (item.products.any { it.lastChecked == 0L }) "Checking prices…" else "No price yet",
                style = Type.body, color = Palette.Sub,
            )
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    GradientText(money(top.priceCents), Type.price, if (onSale) GoldBrush else TitleBrush)
                    packText(top, item)?.let { Text("for $it", style = Type.small, color = Palette.Sub) }
                }
                top.unitCents?.let { u ->
                    Column(horizontalAlignment = Alignment.End) {
                        GradientText(perUnit(u), Type.price, TealBrush)
                        Text("per ${item.unitLabel}", style = Type.small, color = Palette.Sub)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            StoreTag(top.store, storeLabel(top) + if (item.best != null) " · best per ${item.unitLabel}" else " · lowest price")
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val stores = item.products.map { it.store }.distinct()
            stores.forEach { StoreDot(it, 11.dp); Spacer(Modifier.width(5.dp)) }
            Spacer(Modifier.width(4.dp))
            Text(
                searching ?: "${stores.size} store${if (stores.size == 1) "" else "s"}" +
                    (if (item.pending.isNotEmpty()) " · ${item.pending.size} to confirm" else "") +
                    (if (item.products.any { it.priceCents != null && it.unitCount == null && it.error == null }) " · pack size needed" else "") +
                    (if (item.products.any { it.error != null }) " · some pages unreadable" else ""),
                style = Type.small, color = if (searching != null) Palette.Cyan else Palette.Faint, maxLines = 1,
            )
        }
    }
}
