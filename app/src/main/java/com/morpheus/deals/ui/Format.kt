package com.morpheus.deals.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp
import com.morpheus.deals.data.Item
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.TrackedProduct

/** "Walmart – Napoleon" or just "Costco". */
fun storeLabel(p: TrackedProduct): String =
    com.morpheus.deals.data.StoreId.live(p.store).let { st ->
        st.label + if (st.onlineOnly) " – Online" else (Repo.locationName(p.locationId)?.let { " – $it" } ?: "")
    }

fun money(cents: Int?): String = cents?.let { "$" + "%.2f".format(it / 100.0) } ?: "—"

fun perUnit(cents: Double): String =
    if (cents < 100) "%.1f¢".format(cents) else "$" + "%.2f".format(cents / 100.0)

fun plural(label: String, n: Int): String =
    if (n == 1 || label.endsWith("s")) label else label + "s"

/** "35 cans" */
fun packText(p: TrackedProduct, item: Item): String? =
    p.unitCount?.let { "$it ${plural(item.unitLabel, it)}" }

/** "$15.49 for 35 cans" */
fun priceForPack(p: TrackedProduct, item: Item): String =
    money(p.priceCents) + (packText(p, item)?.let { " for $it" } ?: "")

/** "44.3¢/can" */
fun unitText(p: TrackedProduct, item: Item): String? =
    p.unitCents?.let { "${perUnit(it)}/${item.unitLabel}" }

/** "44.3¢ per can · 35-can pack" — every per-unit price says which pack it comes from. */
fun unitWithPack(p: TrackedProduct, item: Item): String? {
    val u = p.unitCents ?: return null
    val n = p.unitCount ?: return null
    return "${perUnit(u)} per ${item.unitLabel} · $n-${item.unitLabel} pack"
}

fun ago(time: Long): String {
    if (time == 0L) return "never"
    val mins = (System.currentTimeMillis() - time) / 60_000
    return when {
        mins < 1 -> "just now"
        mins < 60 -> "$mins min ago"
        mins < 48 * 60 -> "${mins / 60} hr ago"
        else -> "${mins / (24 * 60)} days ago"
    }
}

fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Screen padding: room for the status bar on top and the floating nav at the bottom. */
fun screenPad(p: PaddingValues) = PaddingValues(
    start = 18.dp, end = 18.dp, top = p.calculateTopPadding(), bottom = p.calculateBottomPadding(),
)
