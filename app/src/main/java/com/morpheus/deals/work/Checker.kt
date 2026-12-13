package com.morpheus.deals.work

import android.content.Context
import android.webkit.CookieManager
import com.morpheus.deals.data.StoreId
import com.morpheus.deals.data.PricePoint
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.TrackedProduct
import com.morpheus.deals.scrape.Extractor
import com.morpheus.deals.scrape.PageLoader
import com.morpheus.deals.scrape.StoreSearch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Reads product pages, saves prices, and sends alerts for new deals. */
object Checker {
    private val mutex = Mutex()
    /** One page load at a time, so one location's store cookies never leak into another's check. */
    private val loadMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Status text while a full check is running (null when idle). */
    val status = MutableStateFlow<String?>(null)

    /** Product ids currently being refreshed. */
    val busy = MutableStateFlow<Set<String>>(emptySet())

    fun startCheckAll(context: Context) {
        if (status.value != null) return
        val app = context.applicationContext
        scope.launch {
            status.value = "Checking…"
            try {
                checkAll(app)
            } finally {
                status.value = null
            }
        }
    }

    /** Refreshes one product now. For a brand-new item, also names it from the page. */
    fun startRefresh(context: Context, itemId: String, productId: String, nameNewItem: Boolean = false) {
        val app = context.applicationContext
        scope.launch {
            busy.value = busy.value + productId
            try {
                val p = refreshProduct(app, itemId, productId)
                if (nameNewItem && p != null && p.title.isNotBlank()) {
                    Repo.updateItem(itemId) { item ->
                        if (item.name == NEW_ITEM) item.copy(name = shortName(p.title), unitLabel = guessUnit(p.title)) else item
                    }
                }
                alertNewDeals(app)
            } finally {
                busy.value = busy.value - productId
            }
        }
    }

    const val NEW_ITEM = "New item"

    /** Refreshes every row of an item, then searches any stores it isn't at yet. */
    fun startRefreshItem(context: Context, itemId: String) {
        val app = context.applicationContext
        Repo.expandLocations()
        val item = Repo.item(itemId) ?: return
        scope.launch {
            item.products.forEach { p ->
                busy.value = busy.value + p.id
                try {
                    refreshProduct(app, itemId, p.id)
                } finally {
                    busy.value = busy.value - p.id
                }
            }
            alertNewDeals(app)
            AutoFinder.start(app, itemId)
        }
    }

    /** After adding a product: make its per-location rows, then check them all. */
    fun startRefreshAllFor(context: Context, itemId: String, url: String, nameNewItem: Boolean = false) {
        Repo.expandLocations()
        Repo.item(itemId)?.products?.filter { it.url == url }?.forEach {
            startRefresh(context, itemId, it.id, nameNewItem)
        }
    }

    /** Puts a saved location's store cookies back so the website shows that store's prices. */
    fun applyCookies(store: StoreId, snapshot: String) {
        val cm = CookieManager.getInstance()
        val domain = "." + (store.hosts.firstOrNull() ?: return)
        snapshot.split(";").map { it.trim() }.filter { it.contains('=') }.forEach { kv ->
            cm.setCookie(store.homeUrl, "$kv; Domain=$domain; Path=/")
        }
        cm.flush()
    }

    fun captureCookies(store: StoreId): String? = CookieManager.getInstance().getCookie(store.homeUrl)

    private fun shortName(title: String): String {
        val q = StoreSearch.queryFrom(title)
        return (if (q.length >= 6) q else title).take(40)
    }

    fun guessUnit(title: String): String {
        val t = title.lowercase()
        return when {
            "diaper" in t -> "diaper"
            "wipe" in t -> "wipe"
            " can" in t || "cans" in t -> "can"
            "bottle" in t -> "bottle"
            "roll" in t -> "roll"
            "pod" in t -> "pod"
            else -> "unit"
        }
    }

    suspend fun refreshProduct(context: Context, itemId: String, productId: String): TrackedProduct? {
        val p = Repo.product(itemId, productId) ?: return null
        val item = Repo.item(itemId)
        val size = item?.sizeFor(p)
        val location = p.locationId?.let { id -> Repo.state.value.locations.firstOrNull { it.id == id } }
        val page = loadMutex.withLock {
            location?.cookies?.let { withContext(Dispatchers.Main) { applyCookies(p.store, it) } }
            PageLoader(context).load(p.url, select = size)
        }
        val now = System.currentTimeMillis()

        val updated: TrackedProduct = if (page.error != null) {
            p.copy(lastChecked = now, error = page.error)
        } else {
            val e = Extractor.extract(p.store, page, size, page.sizeSelected)
            if (e.priceCents == null) {
                p.copy(
                    lastChecked = now,
                    title = e.title.ifBlank { p.title },
                    priceCents = null, regularCents = null, onSale = false, saleText = null, saleEnds = null,
                    priceSource = null,
                    error = when {
                        e.wrongSize != null -> "Wrong size: this page is ${e.wrongSize}, not $size" +
                            if (p.auto) ". Finding the right one…" else ". Share the $size page instead."
                        e.variantMissing -> "Couldn't select $size on this page"
                        else -> "Couldn't find a price on the page (you may need to sign in)"
                    },
                )
            } else {
                val last = p.history.lastOrNull()
                val history = if (last == null || last.priceCents != e.priceCents || now - last.time > 20 * 3600_000L) {
                    (p.history + PricePoint(now, e.priceCents)).takeLast(180)
                } else p.history
                p.copy(
                    title = e.title.ifBlank { p.title },
                    priceCents = e.priceCents,
                    regularCents = e.regularCents,
                    parsedUnits = e.units ?: p.parsedUnits,
                    priceSource = e.priceSource,
                    onSale = e.onSale,
                    saleText = e.saleText,
                    saleEnds = e.saleEnds,
                    upc = e.upc ?: p.upc,
                    lastChecked = now,
                    error = null,
                    history = history,
                )
            }
        }
        Repo.updateProduct(itemId, productId) { updated.copy(unitOverride = it.unitOverride, notifiedKey = it.notifiedKey) }
        // "per unit" -> "per diaper"/"per can" once we know what it is.
        if (item != null && item.unitLabel == "unit") {
            val guess = guessUnit(item.name + " " + updated.title)
            if (guess != "unit") Repo.updateItem(itemId) { it.copy(unitLabel = guess) }
        }
        // A wrong-size match the app found on its own gets replaced automatically.
        if (updated.auto && updated.error?.startsWith("Wrong size") == true) AutoFinder.start(context, itemId)
        return updated
    }

    /** Checks everything, then alerts once per new deal. */
    suspend fun checkAll(context: Context): Int = mutex.withLock {
        Repo.expandLocations()
        val items = Repo.state.value.items
        val total = items.sumOf { it.products.size }
        var checked = 0
        for (item in items) {
            for (p in item.products) {
                if (status.value != null) status.value = "Checking ${checked + 1} of $total…"
                refreshProduct(context, item.id, p.id)
                checked++
            }
        }
        // Look for items at stores you haven't found them at yet (weekly).
        Repo.state.value.items.filter { AutoFinder.isStale(it.lastAutoSearch) }.forEach {
            if (status.value != null) status.value = "Searching stores for ${it.name}…"
            AutoFinder.run(context, it.id)
        }
        Repo.updateSettings { it.copy(lastFullCheck = System.currentTimeMillis()) }
        alertNewDeals(context)
        checked
    }

    fun alertNewDeals(context: Context) {
        for (item in Repo.state.value.items) {
            for (p in item.products) {
                val isDeal = p.isDeal || item.hitsTarget(p)
                val key = if (isDeal) "${p.priceCents}|${p.saleText}|${p.saleEnds}" else null
                if (isDeal && key != p.notifiedKey) {
                    Notifier.deal(context, item, p)
                }
                if (key != p.notifiedKey) {
                    Repo.updateProduct(item.id, p.id) { it.copy(notifiedKey = key) }
                }
            }
        }
    }
}
