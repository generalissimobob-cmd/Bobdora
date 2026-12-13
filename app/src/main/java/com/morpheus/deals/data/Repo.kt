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
            _state.value = loaded
        }
        migrate()
    }

    private const val SEED_VERSION = 2

    /** One-time setup: Napoleon/Defiance locations and the starter items (Huggies 4 & 5, Coke, Mountain Dew). */
    private fun migrate() {
        if (state.value.settings.seedVersion >= SEED_VERSION) return
        update { s ->
            val starters = starterItems().filter { st -> s.items.none { it.name.equals(st.name, ignoreCase = true) } }
            s.copy(
                locations = defaultLocations(),
                items = s.items.map { it.copy(products = it.products.map { p -> p.copy(locationId = null) }) } + starters,
                settings = s.settings.copy(seedVersion = SEED_VERSION),
            )
        }
    }

    fun locationName(id: String?): String? = id?.let { lid -> state.value.locations.firstOrNull { it.id == lid }?.name }

    /**
     * Makes one row per set-up location: if Walmart Napoleon and Walmart Defiance are both set up,
     * every Walmart product gets a Napoleon row and a Defiance row so they compare side by side.
     */
    fun expandLocations() = update { s ->
        val setUp = s.locations.filter { it.isSetUp }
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
}
