package com.morpheus.deals.scrape

import android.content.Context
import com.morpheus.deals.data.StoreId
import java.net.URLEncoder

data class Candidate(val store: StoreId, val title: String, val url: String, val score: Int)

/**
 * Finds the same product at another store: runs the store's own website search,
 * collects product links from the results, and ranks them against what you're tracking.
 * You confirm each match with one tap before it's tracked.
 */
object StoreSearch {

    fun searchUrl(store: StoreId, query: String): String? {
        val q = URLEncoder.encode(query, "UTF-8")
        return when (store) {
            StoreId.WALMART -> "https://www.walmart.com/search?q=$q"
            StoreId.COSTCO -> "https://www.costco.com/s?keyword=$q"
            StoreId.MEIJER -> "https://www.meijer.com/shopping/search.html?text=$q"
            StoreId.TARGET -> "https://www.target.com/s?searchTerm=$q"
            // Chief's online ordering runs on a separate platform; add its search once we've seen it on the phone.
            StoreId.CHIEF, StoreId.OTHER -> null
        }
    }

    private fun isProductLink(store: StoreId, url: String): Boolean = when (store) {
        StoreId.WALMART -> Regex("""walmart\.com/ip/""").containsMatchIn(url)
        StoreId.COSTCO -> Regex("""costco\.com/(?:.*\.product\.\d+\.html|p/)""").containsMatchIn(url)
        StoreId.MEIJER -> Regex("""meijer\.com/shopping/product/""").containsMatchIn(url)
        StoreId.TARGET -> Regex("""target\.com/p/""").containsMatchIn(url)
        else -> false
    }

    suspend fun find(context: Context, store: StoreId, query: String, sourceTitle: String): Result<List<Candidate>> {
        val url = searchUrl(store, query)
            ?: return Result.failure(IllegalStateException("Search isn't set up for ${store.label} yet — share a product link from ${store.label} instead."))
        val page = PageLoader(context).load(url, settleMs = 7000)
        page.error?.let { return Result.failure(IllegalStateException(it)) }

        val sourceUnits = Units.parse(sourceTitle)
        val words = tokens("$query $sourceTitle")
        val byUrl = linkedMapOf<String, String>()
        page.links.forEach { (href, text) ->
            if (!isProductLink(store, href)) return@forEach
            val clean = href.substringBefore("#").let { if (store == StoreId.WALMART) it.substringBefore("?") else it }
            val t = text.lines().map { it.trim() }.filter { it.length > 8 }.maxByOrNull { it.length } ?: return@forEach
            if ((byUrl[clean]?.length ?: 0) < t.length) byUrl[clean] = t
        }
        val ranked = byUrl.map { (u, t) ->
            val tw = tokens(t)
            var score = words.count { it in tw } * 2
            val units = Units.parse(t)
            if (units != null && units == sourceUnits) score += 4
            Candidate(store, t, u, score)
        }.filter { it.score > 0 }.sortedByDescending { it.score }.take(10)
        return Result.success(ranked)
    }

    /** A short search phrase from a product name: brand + key words, no sizes or marketing fluff. */
    fun queryFrom(title: String): String {
        val drop = setOf("soda", "pop", "fl", "oz", "pack", "pk", "count", "ct", "cans", "can", "the", "and", "with", "new")
        return title.replace(Regex("""[^\p{L}\p{N} ]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() && it.lowercase() !in drop && it.toIntOrNull() == null }
            .take(5)
            .joinToString(" ")
    }

    private fun tokens(s: String): Set<String> =
        s.lowercase().split(Regex("""[^a-z0-9]+""")).filter { it.length > 2 }.toSet()
}
