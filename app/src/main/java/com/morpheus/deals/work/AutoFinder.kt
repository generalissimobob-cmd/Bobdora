package com.morpheus.deals.work

import android.content.Context
import com.morpheus.deals.data.PendingMatch
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.StoreId
import com.morpheus.deals.data.TrackedProduct
import com.morpheus.deals.scrape.Matcher
import com.morpheus.deals.scrape.StoreSearch
import com.morpheus.deals.scrape.Units
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Finds an item at every store you shop, on its own. Sure matches are added and priced;
 * unsure ones wait for a one-tap ✓/✗; stores without it get a "not found" note.
 */
object AutoFinder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runLock = Mutex()

    /** itemId -> what it's doing right now ("Searching Walmart…"). */
    val status = MutableStateFlow<Map<String, String>>(emptyMap())

    private const val STALE_MS = 7L * 24 * 3600_000

    fun isStale(lastAutoSearch: Long) = System.currentTimeMillis() - lastAutoSearch > STALE_MS

    fun start(context: Context, itemId: String) {
        if (itemId in status.value) return
        setStatus(itemId, "Queued for store search…")
        val app = context.applicationContext
        scope.launch { run(app, itemId) }
    }

    suspend fun run(context: Context, itemId: String) {
        runLock.withLock {
            try {
                search(context, itemId)
            } finally {
                status.value = status.value - itemId
            }
        }
    }

    private suspend fun search(context: Context, itemId: String) {
        setStatus(itemId, "Reading your product…")
        var item = Repo.item(itemId) ?: return
        var source = item.products.firstOrNull { it.title.isNotBlank() && !it.auto }
            ?: item.products.firstOrNull { it.title.isNotBlank() }
        if (source == null) {
            item.products.firstOrNull()?.let { Checker.refreshProduct(context, itemId, it.id) }
            item = Repo.item(itemId) ?: return
            source = item.products.firstOrNull { it.title.isNotBlank() }
        }
        // Auto-found rows that turned out to be the wrong size are dropped and searched again.
        val wrong = item.products.filter { it.auto && it.error?.startsWith("Wrong size") == true }
        if (wrong.isNotEmpty()) {
            Repo.updateItem(itemId) { it.copy(products = it.products.filterNot { p -> p in wrong }) }
            item = Repo.item(itemId) ?: return
        }

        val variant = item.wantedSize ?: source?.variant
        val baseTitle = (source?.title?.takeIf { it.isNotBlank() } ?: item.name)
            .replace(Regex("""(?i)\bsizes?\s*(\d{1,2}|newborn|nb)(\s*[-–]\s*\d{1,2})?"""), " ")
        val sourceTitle = baseTitle + (variant?.let { " $it" } ?: "")
        val query = (StoreSearch.queryFrom(baseTitle) + (variant?.let { " $it" } ?: "")).trim()

        val have = item.products.map { it.store }.toSet()
        val notes = item.storeNotes.filterKeys { it !in have }.toMutableMap()
        val pending = item.pending.filter { it.store !in have }.toMutableList()
        val added = mutableListOf<TrackedProduct>()

        for (store in StoreId.main) {
            if (store in have) continue
            if (StoreSearch.searchUrl(store, "x") == null) {
                notes[store] = "${store.label}'s site search isn't supported here. Tap Look myself."
                continue
            }
            setStatus(itemId, "Searching ${store.label}…")
            val result = StoreSearch.find(context, store, query, sourceTitle)
            pending.removeAll { it.store == store }
            result.onFailure { notes[store] = it.message ?: "Couldn't search ${store.label}. Tap Look myself." }
            result.onSuccess { list ->
                val judged = list.map { it to Matcher.score(sourceTitle, variant, it.title) }
                    .filter { it.second > 0.0 }
                    .sortedByDescending { it.second }
                val top = judged.firstOrNull()
                if (top != null && top.second >= Matcher.AUTO) {
                    val c = top.first
                    added += TrackedProduct(
                        store = store, url = c.url, title = c.title, parsedUnits = Units.parse(c.title),
                        variant = variant, auto = true,
                    )
                    notes.remove(store)
                } else {
                    val maybes = judged.filter { it.second >= Matcher.MAYBE }.take(2)
                    if (maybes.isNotEmpty()) {
                        pending += maybes.map { (c, sc) -> PendingMatch(store = store, title = c.title, url = c.url, score = sc) }
                        notes.remove(store)
                    } else {
                        notes[store] = "Not found in ${store.label}'s search results. Tap Look myself to double-check."
                    }
                }
            }
        }

        Repo.updateItem(itemId) {
            it.copy(
                products = it.products + added,
                pending = pending,
                storeNotes = notes,
                lastAutoSearch = System.currentTimeMillis(),
            )
        }
        added.forEach { Checker.startRefreshAllFor(context, itemId, it.url) }
    }

    /** ✓ on a possible match. */
    fun accept(context: Context, itemId: String, match: PendingMatch) {
        val item = Repo.item(itemId) ?: return
        val variant = item.wantedSize ?: item.products.firstOrNull { it.variant != null }?.variant
        val product = TrackedProduct(
            store = match.store, url = match.url, title = match.title, parsedUnits = Units.parse(match.title),
            variant = variant,
        )
        Repo.updateItem(itemId) {
            it.copy(
                products = it.products + product,
                pending = it.pending.filterNot { p -> p.store == match.store },
                storeNotes = it.storeNotes - match.store,
            )
        }
        Checker.startRefreshAllFor(context, itemId, product.url)
    }

    /** ✗ on a possible match. */
    fun reject(itemId: String, match: PendingMatch) {
        Repo.updateItem(itemId) { item ->
            val left = item.pending.filterNot { it.id == match.id }
            val notes = if (left.none { it.store == match.store }) item.storeNotes + (match.store to "No match picked at ${match.store.label}. Tap Look myself.") else item.storeNotes
            item.copy(pending = left, storeNotes = notes)
        }
    }

    private fun setStatus(itemId: String, text: String) {
        status.value = status.value + (itemId to text)
    }
}
