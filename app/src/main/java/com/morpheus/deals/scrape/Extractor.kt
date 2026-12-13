package com.morpheus.deals.scrape

import com.morpheus.deals.data.StoreId
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.math.roundToInt

data class Extracted(
    val title: String,
    val priceCents: Int?,
    val regularCents: Int?,
    val onSale: Boolean,
    val saleText: String?,
    val saleEnds: String?,
    val units: Int?,
    val upc: String?,
    val debug: List<String>,
    val window: String,
)

/**
 * Turns a rendered page into a price. Order of trust:
 *  1. Structured product data (JSON-LD) the store publishes for Google.
 *  2. Store-specific wording near the product title ("Your Price", "Now $", "$7 OFF", "Was $").
 *  3. Price meta tags.
 */
object Extractor {

    private const val D = """\$\s?(\d{1,4}(?:,\d{3})*(?:\.\d{2})?)"""
    private val wasRx = Regex("""(?i)\b(?:was|reg\.?|regular(?:\s+price)?|list(?:\s+price)?|compare\s+at)\s*:?\s*$D""")
    private val nowRx = Regex("""(?i)\b(?:now|current\s+price(?:\s+is)?|sale\s+price|price)\s*:?\s*$D""")
    private val yourPriceRx = Regex("""(?i)your\s+price\s*:?\s*$D""")
    private val onlinePriceRx = Regex("""(?i)online\s+price\s*:?\s*$D""")
    private val offRx = Regex("""(?i)$D\s*off\b""")
    private val lessRx = Regex("""(?i)\bless\s*:?\s*-?\s*$D""")
    private val saveRx = Regex("""(?i)\b(?:save|you\s+save)\s*$D""")
    private val pctRx = Regex("""(?i)\b(\d{1,2})%\s*off\b""")
    private val dateRx = Regex("""(?i)\b(?:valid|price\s+valid|offer\s+valid|ends?|expires?|through|thru|until)\s*:?\s*((?:\d{1,2}/\d{1,2}(?:/\d{2,4})?)(?:\s*[-–]\s*\d{1,2}/\d{1,2}(?:/\d{2,4})?)?|[A-Z][a-z]{2,8}\.?\s+\d{1,2}(?:,\s*\d{4})?)""")
    private val anyPriceRx = Regex(D)
    private val strongSaleRx = Regex("""\b(Rollback|Clearance|Instant Savings|Manufacturer's Savings|Member Savings|mPerks)\b""")

    fun extract(store: StoreId, page: PageResult): Extracted {
        val dbg = mutableListOf<String>()

        // 1. JSON-LD
        val products = mutableListOf<JSONObject>()
        page.ld.forEach { raw ->
            runCatching { findProducts(JSONTokener(raw.trim()).nextValue(), products) }
        }
        val ldProduct = products.firstOrNull { offerPrice(it.opt("offers")) != null } ?: products.firstOrNull()
        val ldName = ldProduct?.optString("name")?.takeIf { it.isNotBlank() }
        val ldPrice = ldProduct?.let { offerPrice(it.opt("offers")) }
        val upc = ldProduct?.let { p ->
            listOf("gtin12", "gtin13", "gtin14", "gtin", "gtin8", "upc").firstNotNullOfOrNull { k ->
                p.optString(k).takeIf { it.isNotBlank() }
            }
        } ?: page.metas.entries.firstOrNull { it.key.contains("gtin", true) || it.key.contains("upc", true) }?.value
        dbg += "JSON-LD products: ${products.size}, price: ${ldPrice?.let(::fmt) ?: "none"}"

        val title = ldName ?: cleanTitle(page.title)

        // 2. Text near the title
        val window = windowAround(page.text, title)
        val yourPrice = yourPriceRx.find(window)?.money()
        val onlinePrice = onlinePriceRx.find(window)?.money()
        val nowPrice = nowRx.find(window)?.money()
        val wasPrice = wasRx.find(window)?.money()
        val offAmt = offRx.find(window)?.money()
        val lessAmt = lessRx.find(window)?.money()
        val saveAmt = saveRx.find(window)?.money()
        val pct = pctRx.find(window)?.groupValues?.get(1)?.toIntOrNull()
        val strong = strongSaleRx.find(window)?.value
        val ends = dateRx.find(window)?.groupValues?.get(1)
        dbg += "Text: your=${yourPrice?.let(::fmt)} online=${onlinePrice?.let(::fmt)} now=${nowPrice?.let(::fmt)} was=${wasPrice?.let(::fmt)} off=${offAmt?.let(::fmt)} less=${lessAmt?.let(::fmt)} save=${saveAmt?.let(::fmt)} pct=$pct tag=$strong ends=$ends"

        // 3. Meta tags
        val metaPrice = page.metas.entries
            .firstOrNull { it.key.contains("price", true) && !it.key.contains("currency", true) }
            ?.value?.let { money(it) }
        dbg += "Meta price: ${metaPrice?.let(::fmt) ?: "none"}"

        // Decide the price you'd pay
        var price: Int? = when (store) {
            StoreId.COSTCO -> yourPrice ?: ldPrice ?: onlinePrice ?: metaPrice
            StoreId.WALMART -> nowPrice ?: ldPrice ?: metaPrice
            else -> ldPrice ?: nowPrice ?: metaPrice
        }
        if (price == null) price = anyPriceRx.find(window)?.money()

        val listed = price
        var regular: Int? = wasPrice ?: if (onlinePrice != null && listed != null && onlinePrice > listed) onlinePrice else null
        val discount = offAmt ?: lessAmt ?: saveAmt

        // Costco-style "$7 OFF" with no separate "Your Price": listed price is before the discount.
        if (discount != null && price != null && regular == null && yourPrice == null && discount < price) {
            regular = price
            price -= discount
            dbg += "Applied discount ${fmt(discount)} to listed price"
        }
        if (regular != null && price != null && regular <= price) regular = null

        val onSale = price != null && (regular != null || discount != null || pct != null || strong != null)
        val saleText = when {
            !onSale -> null
            discount != null -> "${fmt(discount)} off"
            strong != null && regular != null -> "$strong — was ${fmt(regular)}"
            regular != null -> "Was ${fmt(regular)}"
            pct != null -> "$pct% off"
            else -> strong
        }

        return Extracted(
            title = title,
            priceCents = price,
            regularCents = regular,
            onSale = onSale,
            saleText = saleText,
            saleEnds = if (onSale) ends else null,
            units = Units.parse(title),
            upc = upc,
            debug = dbg,
            window = window.take(1500),
        )
    }

    // ---------- helpers ----------

    private fun findProducts(any: Any?, out: MutableList<JSONObject>) {
        when (any) {
            is JSONArray -> for (i in 0 until any.length()) findProducts(any.opt(i), out)
            is JSONObject -> {
                val type = any.opt("@type")
                val isProduct = when (type) {
                    is String -> type.equals("Product", true) || type.equals("ProductGroup", true)
                    is JSONArray -> (0 until type.length()).any { type.optString(it).equals("Product", true) }
                    else -> false
                }
                if (isProduct) out += any
                listOf("@graph", "mainEntity", "hasVariant", "itemListElement", "item").forEach { k ->
                    any.opt(k)?.let { findProducts(it, out) }
                }
            }
        }
    }

    private fun offerPrice(o: Any?): Int? = when (o) {
        is JSONArray -> (0 until o.length()).mapNotNull { offerPrice(o.opt(it)) }.minOrNull()
        is JSONObject -> money(o.optString("price"))
            ?: money(o.optString("lowPrice"))
            ?: o.optJSONObject("priceSpecification")?.let { money(it.optString("price")) }
            ?: o.opt("offers")?.let { offerPrice(it) }
        else -> null
    }

    private fun windowAround(text: String, title: String): String {
        val key = title.take(28)
        val idx = if (key.length >= 8) text.indexOf(key, ignoreCase = true) else -1
        return if (idx >= 0) text.substring(idx, minOf(text.length, idx + 3500)) else text.take(6000)
    }

    private fun cleanTitle(t: String): String =
        t.substringBefore(" | ").substringBefore(" - Walmart").substringBefore(" : Target").trim()

    private fun MatchResult.money(): Int? = money(groupValues[1])

    fun money(s: String?): Int? {
        if (s.isNullOrBlank()) return null
        val v = s.replace(",", "").replace("$", "").trim().toDoubleOrNull() ?: return null
        if (v <= 0 || v > 100_000) return null
        return (v * 100).roundToInt()
    }

    fun fmt(cents: Int): String = "$" + "%.2f".format(cents / 100.0)
}

/** Pulls the count out of a product name: "24 Pack", "198 ct", "12 Pack (Pack of 2)" -> 24. */
object Units {
    private val countRx = Regex("""(?i)(\d{1,4})\s*[- ]?\s*(?:count|ct\b|pack\b|pk\b|cans\b|bottles\b|diapers\b|rolls\b|pods\b|wipes\b|bags\b)""")
    private val timesRx = Regex("""(?i)\b(\d{1,3})\s*[x×]\s*\d""")
    private val packOfRx = Regex("""(?i)pack\s+of\s+(\d{1,3})""")

    fun parse(title: String): Int? {
        val packOf = packOfRx.find(title)?.groupValues?.get(1)?.toIntOrNull()
        val base = countRx.findAll(title).mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in 1..5000 }.maxOrNull()
            ?: timesRx.find(title)?.groupValues?.get(1)?.toIntOrNull()
            ?: return packOf
        // "12 Pack (Pack of 2)" -> 24, but "24 Pack ... Pack of 24" -> 24
        return if (packOf != null && packOf != base) base * packOf else base
    }
}
