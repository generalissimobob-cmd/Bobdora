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
    val priceSource: String?,
    val variantMissing: Boolean = false,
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

    fun extract(store: StoreId, page: PageResult, variant: String? = null): Extracted {
        val dbg = mutableListOf<String>()
        val v = variant?.trim()?.takeIf { it.isNotEmpty() }
        val vRx = v?.let { Regex("""(?i)\b""" + Regex.escape(it).replace(" ", "\\E\\s*\\Q") + """\b(?![\d.])""") }

        // 1. JSON-LD
        val products = mutableListOf<JSONObject>()
        page.ld.forEach { raw ->
            runCatching { findProducts(JSONTokener(raw.trim()).nextValue(), products) }
        }
        val ldProduct = products.firstOrNull { offerPrices(it.opt("offers")).isNotEmpty() } ?: products.firstOrNull()
        val ldName = ldProduct?.optString("name")?.takeIf { it.isNotBlank() }
        var ldPrice: Int? = null
        var source: String? = null
        if (vRx != null) {
            // A product/variant whose name mentions the size, or an offer that mentions it.
            val variantProduct = products.firstOrNull { vRx.containsMatchIn(it.optString("name")) && offerPrices(it.opt("offers")).isNotEmpty() }
            val fromVariant = variantProduct?.let { offerPrices(it.opt("offers")).minOrNull() }
            val fromOffer = products.asSequence().flatMap { offerObjects(it.opt("offers")) }
                .firstOrNull { vRx.containsMatchIn(it.toString()) }?.let { singlePrice(it) }
            ldPrice = fromVariant ?: fromOffer
            if (ldPrice != null) source = "Product data for $v"
        } else if (ldProduct != null) {
            val all = offerPrices(ldProduct.opt("offers")).distinct()
            ldPrice = all.minOrNull()
            if (ldPrice != null) source = if (all.size > 1) "Lowest of ${all.size} options — set a size if this page has several" else "Product data"
        }
        val upc = ldProduct?.let { p ->
            listOf("gtin12", "gtin13", "gtin14", "gtin", "gtin8", "upc").firstNotNullOfOrNull { k ->
                p.optString(k).takeIf { it.isNotBlank() }
            }
        } ?: page.metas.entries.firstOrNull { it.key.contains("gtin", true) || it.key.contains("upc", true) }?.value
        dbg += "JSON-LD products: ${products.size}, price: ${ldPrice?.let(::fmt) ?: "none"}" + (v?.let { " (looking for $it)" } ?: "")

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

        // Size-specific price in the page text, e.g. "Size 5 ... $49.99"
        val variantTextPrice = vRx?.let { rx ->
            rx.findAll(page.text).mapNotNull { m ->
                val after = page.text.substring(m.range.last + 1, minOf(page.text.length, m.range.last + 120))
                anyPriceRx.find(after)?.money()
            }.firstOrNull()
        }
        dbg += "Size text price: ${variantTextPrice?.let(::fmt) ?: "none"}"

        // Decide the price you'd pay
        var price: Int?
        if (v != null) {
            // With a size set, only trust prices tied to that size.
            price = ldPrice ?: variantTextPrice
            if (price != null && source == null) source = "Page text next to \"$v\""
        } else {
            val (pp, src) = when (store) {
                StoreId.COSTCO -> pick(yourPrice to "\"Your Price\"", ldPrice to source, onlinePrice to "\"Online Price\"", metaPrice to "Price tag data")
                StoreId.WALMART -> pick(nowPrice to "\"Now/Current price\"", ldPrice to source, metaPrice to "Price tag data")
                else -> pick(ldPrice to source, nowPrice to "\"Now/Price\" text", metaPrice to "Price tag data")
            }
            price = pp
            source = src
            if (price == null) {
                price = anyPriceRx.find(window)?.money()
                if (price != null) source = "First price near the product name (less reliable)"
            }
        }

        val listed = price
        var regular: Int? = wasPrice ?: if (onlinePrice != null && listed != null && onlinePrice > listed) onlinePrice else null
        val discount = offAmt ?: lessAmt ?: saveAmt

        // Costco-style "$7 OFF": only applied when the sale dates are visible too,
        // so an unrelated promo on the page can't lower the price.
        if (discount != null && ends != null && price != null && regular == null && yourPrice == null && discount < price) {
            regular = price
            price -= discount
            dbg += "Applied discount ${fmt(discount)} to listed price"
        }
        if (regular != null && price != null && regular <= price) regular = null

        val onSale = price != null && (regular != null || (discount != null && ends != null) || pct != null || strong != null)
        val saleText = when {
            !onSale -> null
            discount != null && ends != null -> "${fmt(discount)} off"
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
            units = variantUnits(page.text, v)
                ?: if (v == null) (Units.parse(title) ?: Units.fromText(window) ?: Units.fromText(page.text.take(20000))) else null,
            upc = upc,
            debug = dbg + "Price source: ${source ?: "none"}",
            window = window.take(1500),
            priceSource = source,
            variantMissing = v != null && price == null,
        )
    }

    private fun pick(vararg options: Pair<Int?, String?>): Pair<Int?, String?> =
        options.firstOrNull { it.first != null } ?: (null to null)

    /** Costco lists counts like "Size 5 - Total Quantity156 Count(s)". */
    private fun variantUnits(text: String, v: String?): Int? {
        if (v == null) return null
        val rx = Regex("""(?i)""" + Regex.escape(v) + """\s*-?\s*Total\s+Quantity\s*(\d{1,4})""")
        return rx.find(text)?.groupValues?.get(1)?.toIntOrNull()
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

    private fun offerObjects(o: Any?): List<JSONObject> = when (o) {
        is JSONArray -> (0 until o.length()).flatMap { offerObjects(o.opt(it)) }
        is JSONObject -> listOf(o) + (o.opt("offers")?.let { offerObjects(it) } ?: emptyList())
        else -> emptyList()
    }

    private fun singlePrice(o: JSONObject): Int? = money(o.optString("price"))
        ?: money(o.optString("lowPrice"))
        ?: o.optJSONObject("priceSpecification")?.let { money(it.optString("price")) }

    private fun offerPrices(o: Any?): List<Int> = offerObjects(o).mapNotNull { singlePrice(it) }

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

    private val textRx = listOf(
        Regex("""(?i)count\s+per\s+pack\s*:?\s*(\d{1,4})"""),
        Regex("""(?i)case\s+count\s*:?\s*(\d{1,4})"""),
        Regex("""(?i)package\s+quantity(?:\s*\(count\))?\s*:?\s*(\d{1,4})"""),
        Regex("""(?i)\bquantity\s*:?\s*(\d{1,4})\s*(?:can|count|ct|bottle|diaper|roll|pod|wipe)"""),
        Regex("""(?i)(\d{1,4})\s+total\s+(?:cans|count|diapers|bottles|rolls|pods)"""),
        Regex("""(?i)\bpack\s+size\s*:?\s*(\d{1,4})"""),
    )

    /** Counts printed in a product's details, e.g. "Count Per Pack: 24" or "Quantity35 Can(s)". */
    fun fromText(text: String): Int? = textRx.firstNotNullOfOrNull { rx ->
        rx.find(text)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 2..5000 }
    }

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
