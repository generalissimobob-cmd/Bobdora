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
            _state.value = runCatching {
                if (f.exists()) JsonCodec.decode(f.readText()) else null
            }.getOrNull() ?: AppState(locations = defaultLocations())
        }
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
        updateItem(itemId) { it.copy(products = it.products + product) }

    fun removeProduct(itemId: String, productId: String) =
        updateItem(itemId) { it.copy(products = it.products.filterNot { p -> p.id == productId }) }

    fun updateSettings(change: (Settings) -> Settings) = update { it.copy(settings = change(it.settings)) }
}
