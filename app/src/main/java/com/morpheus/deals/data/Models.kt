package com.morpheus.deals.data

import java.net.URI
import java.util.UUID

/**
 * A store. Built-ins (Costco, Walmart, Meijer, Chief, Target) plus any you add on the Stores tab.
 * Two StoreIds are the same store when their [name] (stable id) matches.
 */
data class StoreId(
    /** Stable id: "COSTCO", or "custom:dollargeneral.com" for stores you add. */
    val name: String,
    val label: String,
    val hosts: List<String>,
    val homeUrl: String,
    /** Compared by its online price only (no store locations). */
    val onlineOnly: Boolean = false,
    /** For added stores: the site's search address with {q} where the words go. */
    val searchTemplate: String? = null,
    val custom: Boolean = false,
) {
    override fun equals(other: Any?): Boolean = other is StoreId && other.name == name
    override fun hashCode(): Int = name.hashCode()
    override fun toString(): String = name

    companion object {
        val COSTCO = StoreId("COSTCO", "Costco", listOf("costco.com"), "https://www.costco.com/", onlineOnly = true)
        val WALMART = StoreId("WALMART", "Walmart", listOf("walmart.com"), "https://www.walmart.com/")
        val MEIJER = StoreId("MEIJER", "Meijer", listOf("meijer.com"), "https://www.meijer.com/")
        val CHIEF = StoreId("CHIEF", "Chief", listOf("chiefmarkets.com"), "https://www.chiefmarkets.com/")
        val TARGET = StoreId("TARGET", "Target", listOf("target.com"), "https://www.target.com/", onlineOnly = true)
        val OTHER = StoreId("OTHER", "Other", emptyList(), "")

        val builtins = listOf(COSTCO, WALMART, MEIJER, CHIEF, TARGET)

        /** Stores you added; kept in sync with the saved state by [Repo]. */
        @Volatile
        var customStores: List<StoreId> = emptyList()

        /** Every store the app checks, in order. */
        val main: List<StoreId> get() = builtins + customStores

        fun valueOf(id: String): StoreId =
            (builtins + OTHER).firstOrNull { it.name == id }
                ?: customStores.firstOrNull { it.name == id }
                ?: throw IllegalArgumentException("Unknown store $id")

        /** The current version of a store (picks up a renamed or newly learned added store). */
        fun live(s: StoreId): StoreId = main.firstOrNull { it == s } ?: s

        fun hostOf(url: String): String =
            runCatching { URI(url.trim()).host?.lowercase()?.removePrefix("www.") ?: "" }.getOrDefault("")

        fun fromUrl(url: String): StoreId {
            val host = hostOf(url)
            return main.firstOrNull { s -> s.hosts.any { host == it || host.endsWith(".$it") } } ?: OTHER
        }

        /** A new added store from what you typed: "dollargeneral.com", "https://www.kroger.com/…". */
        fun customFrom(input: String, onlineOnly: Boolean): StoreId? {
            val raw = input.trim().let { if (it.startsWith("http")) it else "https://$it" }
            val host = hostOf(raw).takeIf { it.contains('.') } ?: return null
            val base = host.substringBeforeLast('.').substringAfterLast('.')
            val label = base.replace('-', ' ').split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            return StoreId("custom:$host", label, listOf(host), "https://www.$host/", onlineOnly = onlineOnly, custom = true)
        }
    }
}

/** A physical store or "Online". Prices are read for whichever store is selected on the store's own website. */
data class Location(
    val id: String = newId(),
    val store: StoreId,
    val name: String,
    val primary: Boolean = false,
    /** The store website's cookies saved right after you picked this store there ("Set up"). */
    val cookies: String? = null,
    val setupAt: Long = 0,
) {
    val isSetUp: Boolean get() = !cookies.isNullOrBlank()
}

data class PricePoint(val time: Long, val priceCents: Int)

/** One product page at one store, e.g. "Huggies Size 4, 192 ct" on costco.com. */
data class TrackedProduct(
    val id: String = newId(),
    val store: StoreId,
    val url: String,
    /** Size/option to read on multi-size pages, e.g. "Size 5". */
    val variant: String? = null,
    /** Which saved location this row is checked for (null = whatever store the website has selected). */
    val locationId: String? = null,
    val title: String = "",
    /** Where the price came from, shown on the card so a wrong price is easy to spot. */
    val priceSource: String? = null,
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
    /** Added by the automatic store search (so it can be replaced if it turns out wrong). */
    val auto: Boolean = false,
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

/** A product the automatic store search found but isn't sure about. One tap to confirm or dismiss. */
data class PendingMatch(
    val id: String = newId(),
    val store: StoreId,
    val title: String,
    val url: String,
    val score: Double,
)

/** Something you buy, e.g. "Coke 12 oz cans", tracked at one or more stores. */
data class Item(
    val id: String = newId(),
    val name: String,
    val unitLabel: String = "unit",
    val targetUnitCents: Double? = null,
    val products: List<TrackedProduct> = emptyList(),
    val pending: List<PendingMatch> = emptyList(),
    /** Per-store notes from the automatic search, e.g. "Not found at Meijer". */
    val storeNotes: Map<StoreId, String> = emptyMap(),
    val lastAutoSearch: Long = 0,
) {
    /** Lowest price per unit across every store and pack size. */
    val best: TrackedProduct?
        get() = products.filter { it.unitCents != null && it.error == null }.minByOrNull { it.unitCents!! }

    /** Lowest shelf price, for when pack counts aren't known yet. */
    val cheapest: TrackedProduct?
        get() = products.filter { it.priceCents != null && it.error == null }.minByOrNull { it.priceCents!! }

    /** The size this item is, from its name: "Huggies Size 5" -> "Size 5". */
    val wantedSize: String? get() = com.morpheus.deals.scrape.Sizes.wanted(name)

    /** The size to read for a product row: its own, else the item's. */
    fun sizeFor(p: TrackedProduct): String? = wantedSize ?: p.variant

    /** What to headline: best per unit, else cheapest price. */
    val headline: TrackedProduct? get() = best ?: cheapest

    /** Highest price per unit, for "you save" comparisons. */
    val worst: TrackedProduct?
        get() = products.filter { it.unitCents != null && it.error == null }.maxByOrNull { it.unitCents!! }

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
    val seedVersion: Int = 0,
)

data class AppState(
    val items: List<Item> = emptyList(),
    val locations: List<Location> = emptyList(),
    val settings: Settings = Settings(),
    /** Stores you added on the Stores tab. */
    val customStores: List<StoreId> = emptyList(),
)

fun newId(): String = UUID.randomUUID().toString().take(12)

/** Napoleon first; anything not in Napoleon is Defiance. Costco prices are online-only. */
fun defaultLocations(): List<Location> = listOf(
    Location(store = StoreId.COSTCO, name = "Online (costco.com)", primary = true),
    Location(store = StoreId.WALMART, name = "Napoleon", primary = true),
    Location(store = StoreId.WALMART, name = "Defiance"),
    Location(store = StoreId.MEIJER, name = "Defiance", primary = true),
    Location(store = StoreId.CHIEF, name = "Napoleon", primary = true),
    Location(store = StoreId.CHIEF, name = "Defiance"),
    Location(store = StoreId.TARGET, name = "Online (target.com)", primary = true),
)

/** Starter list: Huggies Size 4 and Size 5, Coke and Mountain Dew. */
fun starterItems(): List<Item> = listOf(
    Item(
        name = "Huggies Size 4", unitLabel = "diaper",
        products = listOf(TrackedProduct(store = StoreId.COSTCO, url = "https://www.costco.com/p/-/1914462", variant = "Size 4")),
    ),
    Item(
        name = "Huggies Size 5", unitLabel = "diaper",
        products = listOf(TrackedProduct(store = StoreId.COSTCO, url = "https://www.costco.com/p/-/1914462", variant = "Size 5")),
    ),
    Item(
        name = "Coke 12 oz cans", unitLabel = "can",
        products = listOf(
            TrackedProduct(store = StoreId.WALMART, url = "https://www.walmart.com/ip/10535216", parsedUnits = 24),
            TrackedProduct(store = StoreId.COSTCO, url = "https://www.costco.com/p/-/854330", parsedUnits = 35),
            TrackedProduct(store = StoreId.TARGET, url = "https://www.target.com/p/-/A-13219265", parsedUnits = 24),
        ),
    ),
    Item(
        name = "Mountain Dew 12 oz cans", unitLabel = "can",
        products = listOf(
            TrackedProduct(store = StoreId.WALMART, url = "https://www.walmart.com/ip/17787301", parsedUnits = 24),
        ),
    ),
)
