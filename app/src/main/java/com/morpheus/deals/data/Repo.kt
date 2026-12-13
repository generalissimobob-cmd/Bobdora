package com.morpheus.deals.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Single source of truth. Everything lives in one JSON file on the phone. */
object Repo {
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state

    private var file: File? = null
    private val lock = Any()

    fun init(ctx: Context) {
        synchronized(lock) {
            if (file != null) return
            val f = File(ctx.applicationContext.filesDir, "deals.json")
            file = f
            val loaded = runCatching {
                if (f.exists()) JsonCodec.decode(f.readText()) else null
            }.getOrNull() ?: AppState()
            StoreId.customStores = loaded.customStores
            _state.value = loaded
        }
        migrate()
    }

    private const val SEED_VERSION = 5

    private fun migrate() {
        val v = state.value.settings.seedVersion
        if (v >= SEED_VERSION) return
        update { s0 ->
            var s = s0
            // v2: Napoleon/Defiance locations and the starter items (Huggies 4 & 5, Coke, Mountain Dew).
            if (v < 2) {
                val starters = starterItems().filter { st -> s.items.none { it.name.equals(st.name, ignoreCase = true) } }
                s = s.copy(
                    locations = defaultLocations(),
                    items = s.items.map { it.copy(products = it.products.map { p -> p.copy(locationId = null) }) } + starters,
                )
            }
            // v3: sizes. Drop store matches found for the wrong size, re-read the rest, re-search.
            if (v < 3) {
                s = s.copy(items = s.items.map { item ->
                    val want = com.morpheus.deals.scrape.Sizes.key(item.wantedSize)
                    val first = item.products.firstOrNull()
                    val kept = if (want == null) item.products else item.products.filter { p ->
                        val pageSize = com.morpheus.deals.scrape.Sizes.first(p.title)
                        p.url == first?.url || pageSize == null || pageSize == want
                    }
                    item.copy(
                        products = kept.map { it.copy(lastChecked = 0, error = null) },
                        unitLabel = if (item.unitLabel == "unit") com.morpheus.deals.work.Checker.guessUnit(item.name + " " + (first?.title ?: "")) else item.unitLabel,
                        lastAutoSearch = 0,
                        pending = emptyList(),
                        storeNotes = emptyMap(),
                    )
                })
            }
            // v4: Target is online-only, like Costco: one "Online" location, one row per Target page.
            if (v < 4) {
                s = s.copy(
                    locations = s.locations.filterNot { it.store == StoreId.TARGET } +
                        Location(store = StoreId.TARGET, name = "Online (target.com)", primary = true),
                    items = s.items.map { item ->
                        val seen = mutableSetOf<String>()
                        item.copy(products = item.products.mapNotNull { p ->
                            if (p.store != StoreId.TARGET) return@mapNotNull p
                            val key = p.url + "|" + p.variant
                            if (!seen.add(key)) null else p.copy(locationId = null)
                        })
                    },
                )
            }
            // v5: search reading got fixed, so re-search every store that came up empty.
            if (v < 5) {
                s = s.copy(items = s.items.map { if (it.storeNotes.isNotEmpty()) it.copy(lastAutoSearch = 0) else it })
            }
            s.copy(settings = s.settings.copy(seedVersion = SEED_VERSION))
        }
    }

    fun locationName(id: String?): String? = id?.let { lid -> state.value.locations.firstOrNull { it.id == lid }?.name }

    /**
     * Makes one row per set-up location: if Walmart Napoleon and Walmart Defiance are both set up,
     * every Walmart product gets a Napoleon row and a Defiance row so they compare side by side.
     */
    fun expandLocations() = update { s ->
        val setUp = s.locations.filter { it.isSetUp && !StoreId.live(it.store).onlineOnly }
        val validIds = s.locations.map { it.id }.toSet()
        s.copy(items = s.items.map { item ->
            val out = mutableListOf<TrackedProduct>()
            val byKey = item.products
                .map { if (it.locationId != null && it.locationId !in validIds) it.copy(locationId = null) else it }
                .groupBy { Triple(it.store, it.url, it.variant) }
            for ((key, rows) in byKey) {
                val locs = setUp.filter { it.store == key.first }
                if (locs.isEmpty()) { out += rows; continue }
                val pool = rows.toMutableList()
                for (loc in locs) {
                    val have = pool.firstOrNull { it.locationId == loc.id }
                        ?: pool.firstOrNull { it.locationId == null }?.copy(locationId = loc.id)
                    if (have != null) {
                        pool.removeAll { it.id == have.id }
                        out += have
                    } else {
                        val base = rows.first()
                        out += base.copy(
                            id = newId(), locationId = loc.id, priceCents = null, regularCents = null,
                            onSale = false, saleText = null, saleEnds = null, lastChecked = 0, error = null,
                            notifiedKey = null, history = emptyList(), priceSource = null,
                        )
                    }
                }
                // Rows for locations that were removed: keep any still pointing at a real location.
                out += pool.filter { it.locationId != null }
            }
            item.copy(products = out)
        })
    }

    fun update(change: (AppState) -> AppState) {
        synchronized(lock) {
            val next = change(_state.value)
            StoreId.customStores = next.customStores
            _state.value = next
            file?.let { f ->
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(JsonCodec.encode(next))
                tmp.renameTo(f)
            }
        }
    }

    fun item(itemId: String): Item? = state.value.items.firstOrNull { it.id == itemId }

    fun product(itemId: String, productId: String): TrackedProduct? =
        item(itemId)?.products?.firstOrNull { it.id == productId }

    fun updateItem(itemId: String, change: (Item) -> Item) = update { s ->
        s.copy(items = s.items.map { if (it.id == itemId) change(it) else it })
    }

    fun updateProduct(itemId: String, productId: String, change: (TrackedProduct) -> TrackedProduct) =
        updateItem(itemId) { item ->
            item.copy(products = item.products.map { if (it.id == productId) change(it) else it })
        }

    fun addItem(item: Item) = update { it.copy(items = it.items + item) }

    fun removeItem(itemId: String) = update { s -> s.copy(items = s.items.filterNot { it.id == itemId }) }

    fun addProduct(itemId: String, product: TrackedProduct) =
        updateItem(itemId) {
            it.copy(
                products = it.products + product,
                pending = it.pending.filterNot { p -> p.store == product.store },
                storeNotes = it.storeNotes - product.store,
            )
        }

    fun removeProduct(itemId: String, productId: String) =
        updateItem(itemId) { it.copy(products = it.products.filterNot { p -> p.id == productId }) }

    fun updateSettings(change: (Settings) -> Settings) = update { it.copy(settings = change(it.settings)) }

    /** Adds a store from the Stores tab (and an "Online" location if it's online-only). */
    fun addCustomStore(store: StoreId) = update { s ->
        if (s.customStores.any { it == store } || StoreId.builtins.any { b -> b.hosts.any { it in store.hosts } }) s
        else s.copy(
            customStores = s.customStores + store,
            locations = s.locations + if (store.onlineOnly) listOf(Location(store = store, name = "Online", primary = true)) else emptyList(),
        )
    }

    /** Saves what the app learned about an added store (its real name, its search address). */
    fun updateCustomStore(store: StoreId) = update { s ->
        s.copy(
            customStores = s.customStores.map { if (it == store) store else it },
            items = s.items.map { i -> i.copy(products = i.products.map { p -> if (p.store == store) p.copy(store = store) else p }) },
            locations = s.locations.map { if (it.store == store) it.copy(store = store) else it },
        )
    }

    fun removeCustomStore(store: StoreId) = update { s ->
        s.copy(
            customStores = s.customStores.filterNot { it == store },
            locations = s.locations.filterNot { it.store == store },
            items = s.items.map { i ->
                i.copy(
                    products = i.products.filterNot { it.store == store },
                    pending = i.pending.filterNot { it.store == store },
                    storeNotes = i.storeNotes - store,
                )
            },
        )
    }
}
