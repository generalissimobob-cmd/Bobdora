package com.morpheus.deals.scrape

import android.content.Context
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.StoreId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Learns an added store with no AI: opens its home page once, takes its real name, and finds how
 * its search works — from the standard OpenSearch file many sites publish, else from its search box,
 * else a common address. Then the automatic store search can use it like any built-in store.
 */
object StoreSetup {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** store id -> status ("Learning…", "Ready", "Couldn't reach site"). */
    val status = MutableStateFlow<Map<String, String>>(emptyMap())

    fun learn(context: Context, store: StoreId) {
        val app = context.applicationContext
        status.value = status.value + (store.name to "Learning the site…")
        scope.launch {
            val page = PageLoader(app).load(store.homeUrl, settleMs = 5000)
            if (page.error != null) {
                // Still usable: prices from shared links work; search falls back to a common address.
                Repo.updateCustomStore(store.copy(searchTemplate = store.searchTemplate ?: guessTemplate(store)))
                status.value = status.value + (store.name to "Couldn't open the site to learn it. Shared links still work.")
                return@launch
            }
            val name = siteName(page)?.takeIf { it.length in 2..30 } ?: store.label
            val template = page.openSearchUrl?.let { openSearchTemplate(it) }
                ?: page.searchForm
                ?: guessTemplate(store)
            Repo.updateCustomStore(store.copy(label = name, searchTemplate = template))
            status.value = status.value + (store.name to "Ready")
        }
    }

    private fun siteName(page: PageResult): String? {
        page.metas.entries.firstOrNull { it.key.contains("site_name", true) }?.value?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        return page.title.split('|', '-', '–', '—', ':').map { it.trim() }.filter { it.length in 2..30 }.minByOrNull { it.length }
    }

    private fun guessTemplate(store: StoreId): String = store.homeUrl.trimEnd('/') + "/search?q={q}"

    /** Reads <Url type="text/html" template="…{searchTerms}…"> from an OpenSearch description. */
    private suspend fun openSearchTemplate(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 8000 }
            val xml = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            Regex("""<Url[^>]*type="text/html"[^>]*template="([^"]+)"""", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)
                ?: Regex("""<Url[^>]*template="([^"]+)"[^>]*type="text/html"""", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)
        }.getOrNull()
            ?.replace("&amp;", "&")
            ?.replace("{searchTerms}", "{q}")
            ?.replace(Regex("""\{[a-zA-Z:]+\?\}"""), "")
            ?.takeIf { it.contains("{q}") }
    }
}
