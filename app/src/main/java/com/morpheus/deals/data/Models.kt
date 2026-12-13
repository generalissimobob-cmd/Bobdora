package com.morpheus.deals.data

import java.net.URI
import java.util.UUID

enum class StoreId(val label: String, val hosts: List<String>, val homeUrl: String) {
    COSTCO("Costco", listOf("costco.com"), "https://www.costco.com/"),
    WALMART("Walmart", listOf("walmart.com"), "https://www.walmart.com/"),
    MEIJER("Meijer", listOf("meijer.com"), "https://www.meijer.com/"),
    CHIEF("Chief", listOf("chiefmarkets.com"), "https://www.chiefmarkets.com/"),
    TARGET("Target", listOf("target.com"), "https://www.target.com/"),
    OTHER("Other", emptyList(), "");

    companion object {
        fun fromUrl(url: String): StoreId {
            val host = runCatching { URI(url.trim()).host?.lowercase() ?: "" }.getOrDefault("")
            return entries.firstOrNull { s -> s.hosts.any { host == it || host.endsWith(".$it") } } ?: OTHER
        }

        /** Stores shown in the app, in priority order. */
        val main = listOf(COSTCO, WALMART, MEIJER, CHIEF, TARGET)
    }
}

/** A physical store or "Online". Prices are read for whichever store is selected on the store's own website. */
data class Location(
    val id: String = newId(),
    val store: StoreId,
    val name: String,
    val primary: Boolean = false,
)

data class PricePoint(val time: Long, val priceCents: Int)

/** One product page at one store, e.g. "Huggies Size 4, 192 ct" on costco.com. */
data class TrackedProduct(
    val id: String = newId(),
    val store: StoreId,
    val url: String,
    val title: String = "",
    val priceCents: Int? = null,
    val regularCents: Int? = null,
    val parsedUnits: Int? = null,
    val unitOverride: Int? = null,
    val onSale: Boolean = false,
    val saleText: String? = null,
    val saleEnds: String? = null,
    val upc: String? = null,
    val lastChecked: Long = 0,
    val error: String? = null,
    val notifiedKey: String? = null,
    val history: List<PricePoint> = emptyList(),
) {
    val unitCount: Int? get() = unitOverride ?: parsedUnits

    /** Price per unit (per can, per diaper) in cents. */
    val unitCents: Double?
        get() {
            val p = priceCents ?: return null
            val u = unitCount ?: return null
            return if (u > 0) p.toDouble() / u else null
        }

    /** Median price seen over time (needs a few checks first). */
    val usualCents: Int?
        get() {
            val prices = history.map { it.priceCents }.sorted()
            return if (prices.size < 3) null else prices[prices.size / 2]
        }

    val belowUsual: Boolean
        get() {
            val u = usualCents ?: return false
            val p = priceCents ?: return false
            return p < u * 0.95
        }

    val isDeal: Boolean get() = error == null && (onSale || belowUsual)

    val dealLabel: String?
        get() = when {
            onSale -> saleText ?: "On sale"
            belowUsual -> "Below usual price"
            else -> null
        }
}

/** Something you buy, e.g. "Coke 12 oz cans", tracked at one or more stores. */
data class Item(
    val id: String = newId(),
    val name: String,
    val unitLabel: String = "unit",
    val targetUnitCents: Double? = null,
    val products: List<TrackedProduct> = emptyList(),
) {
    /** Lowest price per unit across every store and pack size. */
    val best: TrackedProduct?
        get() = products.filter { it.unitCents != null && it.error == null }.minByOrNull { it.unitCents!! }

    fun hitsTarget(p: TrackedProduct): Boolean {
        val t = targetUnitCents ?: return false
        val u = p.unitCents ?: return false
        return p.error == null && u <= t
    }

    val dealProducts: List<TrackedProduct>
        get() = products.filter { it.isDeal || hitsTarget(it) }
            .sortedBy { it.unitCents ?: Double.MAX_VALUE }
}

data class Settings(
    val updateUrl: String = "",
    val checkHour: Int = 7,
    val lastFullCheck: Long = 0,
)

data class AppState(
    val items: List<Item> = emptyList(),
    val locations: List<Location> = emptyList(),
    val settings: Settings = Settings(),
)

fun newId(): String = UUID.randomUUID().toString().take(12)

fun defaultLocations(): List<Location> = listOf(
    Location(store = StoreId.COSTCO, name = "Online (costco.com)", primary = true),
    Location(store = StoreId.COSTCO, name = "Perrysburg"),
    Location(store = StoreId.WALMART, name = "Napoleon", primary = true),
    Location(store = StoreId.WALMART, name = "Defiance"),
)
