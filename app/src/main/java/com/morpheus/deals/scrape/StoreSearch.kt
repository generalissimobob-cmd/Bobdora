package com.morpheus.deals.scrape

import android.content.Context
import com.morpheus.deals.data.StoreId
import java.net.URI
import java.net.URLEncoder

data class Candidate(val store: StoreId, val title: String, val url: String, val score: Int)

/**
 * Finds the same product at another store: runs the store's own website search, scrolls so every
 * result loads, reads each result box (name and price, not just the link), and ranks them.
 */
object StoreSearch {

    fun searchUrl(store: StoreId, query: String): String? {
        val q = URLEncoder.encode(query, "UTF-8")
        val s = StoreId.live(store)
        return when (s) {
            StoreId.WALMART -> "https://www.walmart.com/search?q=$q"
            StoreId.COSTCO -> "https://www.costco.com/s?keyword=$q"
            StoreId.MEIJER -> "https://www.meijer.com/shopping/search.html?text=$q"
            StoreId.TARGET -> "https://www.target.com/s?searchTerm=$q"
            // Chief's online ordering runs on a separate platform that isn't searchable from here.
            StoreId.CHIEF, StoreId.OTHER -> null
            else -> s.searchTemplate?.replace("{q}", q)
        }
    }

    /** Where "Look myself" opens: the store's search for this item, or its home page. */
    fun browseUrl(store: StoreId, query: String): String = searchUrl(store, query) ?: StoreId.live(store).homeUrl

    private val navWords = Regex(
        """(?i)/(search|s|cart|account|login|signin|sign-in|help|stores?|store-locator|locations?|weekly-?ad|deals|c|cat|category|categories|browse|brand|brands|registry|orders?|lists?|coupons?|careers|about|privacy|terms)(/|\?|$)""",
    )

    /** Known product-page addresses for the built-in stores. */
    private fun knownProductLink(store: StoreId, url: String): Boolean = when (store) {
        StoreId.WALMART -> Regex("""walmart\.com/ip/""").containsMatchIn(url)
        StoreId.COSTCO -> Regex("""costco\.com/(?:.*\.product\.\d+\.html|p/)""").containsMatchIn(url)
        StoreId.MEIJER -> Regex("""meijer\.com/(?:shopping/)?product/""").containsMatchIn(url) ||
            Regex("""meijer\.com/.+/\d{6,}\.html""").containsMatchIn(url)
        StoreId.TARGET -> Regex("""target\.com/p/""").containsMatchIn(url)
        else -> false
    }

    /** Any link on the store's own site that isn't navigation and looks like a product page. */
    private fun genericProductLink(store: StoreId, url: String): Boolean {
        val host = StoreId.hostOf(url)
        val s = StoreId.live(store)
        val path = runCatching { URI(url).path ?: "" }.getOrDefault("")
        return s.hosts.any { host == it || host.endsWith(".$it") } && path.length > 3 && !navWords.containsMatchIn(path) &&
            (Regex("""\d{4,}""").containsMatchIn(path) ||
                Regex("""(?i)/(p|product|products|item|ip|dp|pd)/""").containsMatchIn(path) ||
                path.count { it == '-' } >= 3)
    }

    /**
     * @param report if given, gets a step-by-step account of what the search saw (for the search tester).
     */
    suspend fun find(
        context: Context, store: StoreId, query: String, sourceTitle: String,
        report: MutableList<String>? = null,
    ): Result<List<Candidate>> {
        val label = StoreId.live(store).label
        val url = searchUrl(store, query)
            ?: return Result.failure(IllegalStateException("$label's site search isn't supported. Tap Look myself."))
        report?.add("Search: $url")
        val started = System.currentTimeMillis()
        val page = PageLoader(context).load(url, settleMs = 3000, scroll = true, waitFor = PageLoader.COUNT_PRODUCTS_JS, timeoutMs = 90_000)
        report?.add("Loaded in ${(System.currentTimeMillis() - started) / 1000}s · ${page.waited ?: "no wait"} · in app window: ${PageLoader.host != null}")
        report?.add("Page: \"${page.title}\" · ${page.text.length} chars · ${page.links.size} links")
        page.error?.let { report?.add("Error: $it"); return Result.failure(IllegalStateException(it)) }

        val sourceUnits = Units.parse(sourceTitle)
        val words = tokens("$query $sourceTitle")

        fun collect(test: (String) -> Boolean): LinkedHashMap<String, String> {
            val byUrl = linkedMapOf<String, String>()
            page.links.forEachIndexed { i, (href, text) ->
                if (!test(href)) return@forEachIndexed
                val clean = href.substringBefore("#").let { if (store == StoreId.WALMART) it.substringBefore("?") else it }
                val card = page.cards.getOrNull(i).orEmpty()
                val title = bestLine(text, words) ?: bestLine(card, words) ?: return@forEachIndexed
                val prev = byUrl[clean]
                if (prev == null || score(title, words) > score(prev, words)) byUrl[clean] = title
            }
            return byUrl
        }
        var byUrl = collect { knownProductLink(store, it) }
        report?.add("Known product links: ${byUrl.size}")
        if (byUrl.isEmpty()) {
            byUrl = collect { genericProductLink(store, it) }
            report?.add("Product-looking links on the site: ${byUrl.size}")
        }
        if (report != null) {
            val sameSite = page.links.map { it.first }.filter { h -> StoreId.live(store).hosts.any { h.contains(it) } }.distinct()
            report.add("Sample of the site's links:")
            sameSite.take(15).forEach { report.add("  $it") }
        }
        if (byUrl.isEmpty()) {
            return Result.failure(IllegalStateException("Couldn't read $label's search results. Tap Look myself."))
        }
        val ranked = byUrl.map { (u, t) ->
            var sc = score(t, words) * 2
            val units = Units.parse(t)
            if (units != null && units == sourceUnits) sc += 4
            Candidate(store, t, u, sc)
        }.filter { it.score > 0 }.sortedByDescending { it.score }.take(12)
        report?.add("Results that mention your item: ${ranked.size}")
        ranked.forEach { c ->
            report?.add("  [${"%.2f".format(Matcher.score(sourceTitle, null, c.title))}] ${c.title}")
            report?.add("      ${c.url}")
        }
        return Result.success(ranked)
    }

    private val junkLine = Regex(
        """(?i)^(add|sponsored|rollback|sale|save|options|pickup|delivery|shipping|in stock|out of stock|see details|\d+(\.\d+)? out of)""",
    )

    /** The line of a result box that reads like a product name (not a price, rating or button). */
    private fun bestLine(text: String, words: Set<String>): String? =
        text.lines().map { it.trim() }
            .filter { it.length in 10..200 && !it.startsWith("$") && !junkLine.containsMatchIn(it) }
            .maxWithOrNull(compareBy<String>({ score(it, words) }, { it.length }))

    private fun score(text: String, words: Set<String>): Int {
        val t = tokens(text)
        return words.count { it in t }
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
