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
    /** Set when the page is a different size than wanted and that size couldn't be picked, e.g. "Size 3". */
    val wrongSize: String? = null,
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

    /**
     * @param variant the size this product should be ("Size 5"), or null.
     * @param selected true when the size was tapped on the page before reading (so the shown price is that size's).
     */
    fun extract(store: StoreId, page: PageResult, variant: String? = null, selected: Boolean = false): Extracted {
        val dbg = mutableListOf<String>()
        val v = variant?.trim()?.takeIf { it.isNotEmpty() }
        val vKey = Sizes.key(v)

        // 1. JSON-LD
        val products = mutableListOf<JSONObject>()
        page.ld.forEach { raw ->
            runCatching { findProducts(JSONTokener(raw.trim()).nextValue(), products) }
        }
        val ldProduct = products.firstOrNull { offerPrices(it.opt("offers")).isNotEmpty() } ?: products.firstOrNull()
        val ldName = ldProduct?.optString("name")?.takeIf { it.isNotBlank() }
        val rawTitle = ldName ?: cleanTitle(page.title)
        val titleSize = Sizes.first(rawTitle) ?: Sizes.first(cleanTitle(page.title))
        val upc = ldProduct?.let { p ->
            listOf("gtin12", "gtin13", "gtin14", "gtin", "gtin8", "upc").firstNotNullOfOrNull { k ->
                p.optString(k).takeIf { it.isNotBlank() }
            }
        } ?: page.metas.entries.firstOrNull { it.key.contains("gtin", true) || it.key.contains("upc", true) }?.value

        // How to treat sizes on this page.
        val mode = when {
            v == null -> Mode.PLAIN
            selected -> Mode.SELECTED                       // we tapped the size; the page now shows it
            titleSize != null && titleSize == vKey -> Mode.PLAIN   // single-size page of the right size
            else -> Mode.VARIANT                            // must find that size's price in the data
        }
        dbg += "Size: wanted=${v ?: "-"} page=${titleSize ?: "-"} sizesOnPage=${page.sizes} pick=${page.selectResult ?: "-"} mode=$mode"

        // 2. Text near the title
        val window = windowAround(page.text, rawTitle)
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

        var price: Int? = null
        var source: String? = null
        var wrongSize: String? = null

        // The size's own entry in the product data, or "Size 5 … $49.99" in the page text.
        var variantPrice: Int? = null
        var variantSource: String? = null
        if (vKey != null) {
            val sizeRx = Regex("""(?i)\bsize\s*""" + Regex.escape(vKey) + """(?![\d.])""")
            val fromVariant = products.firstOrNull { sizeRx.containsMatchIn(it.optString("name")) && offerPrices(it.opt("offers")).isNotEmpty() }
                ?.let { offerPrices(it.opt("offers")).minOrNull() }
            val fromOffer = products.asSequence().flatMap { offerObjects(it.opt("offers")) }
                .firstOrNull { sizeRx.containsMatchIn(it.toString()) }?.let { singlePrice(it) }
            val fromText = sizeRx.findAll(page.text).mapNotNull { m ->
                val after = page.text.substring(m.range.last + 1, minOf(page.text.length, m.range.last + 120))
                anyPriceRx.find(after)?.money()
            }.firstOrNull()
            variantPrice = fromVariant ?: fromOffer ?: fromText
            variantSource = when {
                fromVariant != null || fromOffer != null -> "Product data for $v"
                fromText != null -> "Page text next to \"$v\""
                else -> null
            }
            dbg += "Size price: data=${(fromVariant ?: fromOffer)?.let(::fmt)} text=${fromText?.let(::fmt)}"
        }

        if (mode == Mode.VARIANT) {
            price = variantPrice
            source = variantSource
            if (price == null && titleSize != null && titleSize != vKey) wrongSize = Sizes.label(titleSize)
        }

        // A page that sells several sizes but where the wanted one couldn't be picked must not fall back
        // to "some" price — that's how a Size 3 price ended up on a Size 5 item.
        val multiSize = page.sizes.size > 1 || Sizes.all(page.text.take(40000)).size > 1
        val blockFallback = mode == Mode.VARIANT && multiSize
        if (price == null && wrongSize == null && !blockFallback) {
            // Normal page (or the size was tapped and the page now shows it).
            val ldAll = ldProduct?.let { offerPrices(it.opt("offers")).distinct() } ?: emptyList()
            val ldPrice = if (mode == Mode.SELECTED) null else ldAll.minOrNull()   // product data may still be the default size
            val ldSrc = if (ldAll.size > 1) "Lowest of ${ldAll.size} options" else "Product data"
            val (pp, src) = when (store) {
                StoreId.COSTCO -> pick(yourPrice to "\"Your Price\"", ldPrice to ldSrc, onlinePrice to "\"Online Price\"", metaPrice to "Price tag data")
                StoreId.WALMART -> pick(nowPrice to "\"Now/Current price\"", ldPrice to ldSrc, metaPrice to "Price tag data")
                else -> pick(ldPrice to ldSrc, nowPrice to "\"Now/Price\" text", metaPrice to "Price tag data")
            }
            price = pp ?: if (mode == Mode.SELECTED) variantPrice else null
            source = src ?: if (mode == Mode.SELECTED) variantSource else null
            if (price == null) {
                price = anyPriceRx.find(window)?.money()
                if (price != null) source = "First price near the product name (less reliable)"
            }
            if (mode == Mode.SELECTED && source != null) source = "Picked $v on the page · $source"
            if (mode == Mode.VARIANT && price != null) {
                source = "$source (page doesn't say which size)"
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

        val title = if (v != null && mode != Mode.PLAIN && wrongSize == null) Sizes.retitle(rawTitle, v) else rawTitle
        val units = when (mode) {
            Mode.PLAIN -> Units.parse(rawTitle) ?: Units.fromText(window) ?: Units.fromText(page.text.take(20000))
            else -> sizedUnits(page, products, vKey, mode == Mode.SELECTED, dbg)
        }

        return Extracted(
            title = title,
            priceCents = if (wrongSize != null) null else price,
            regularCents = regular,
            onSale = onSale && wrongSize == null,
            saleText = saleText,
            saleEnds = if (onSale) ends else null,
            units = units,
            upc = upc,
            debug = dbg + "Price source: ${source ?: "none"}",
            window = window.take(1500),
            priceSource = source,
            variantMissing = v != null && price == null && wrongSize == null,
            wrongSize = wrongSize,
        )
    }

    private enum class Mode { PLAIN, SELECTED, VARIANT }

    private fun pick(vararg options: Pair<Int?, String?>): Pair<Int?, String?> =
        options.firstOrNull { it.first != null } ?: (null to null)

    /**
     * Pack count for one size, trying (in order): the heading after the size was tapped, the size's
     * own product-data entry, "Size 4 - Total Quantity 180", "Size 4, 180-count", "180 Diapers, Size 4",
     * in visible text and in hidden spec sections.
     */
    private fun sizedUnits(page: PageResult, products: List<JSONObject>, k: String?, selected: Boolean, dbg: MutableList<String>): Int? {
        if (k == null) return null
        val size = """size\s*""" + Regex.escape(k) + """(?![\d.])"""
        // Gap that never crosses into another size ("Size 4 Size 5 … 104 Count" must not give Size 4 the 104).
        val gap = """(?:(?!size)[^\n$]){0,40}?"""
        val count = """(\d{2,4})\s*-?\s*(?:count|ct|diapers|pack|wipes|pull-?ups)\b"""
        val patterns = listOf(
            Regex("""(?i)$size\s*-?\s*total\s+quantity\s*:?\s*(\d{1,4})"""),
            Regex("""(?i)$size$gap$count"""),
            Regex("""(?i)$count$gap$size"""),
        )
        fun scan(label: String, text: String): Int? {
            if (text.isBlank()) return null
            for (rx in patterns) {
                val n = rx.find(text)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 2..2000 }
                if (n != null) { dbg += "Pack count $n from $label"; return n }
            }
            return null
        }
        // After tapping the size, the heading usually becomes "… Size 4, 180-count".
        if (selected && page.heading.isNotBlank()) {
            scan("heading", page.heading)?.let { return it }
            val headingSize = Sizes.first(page.heading)
            if (headingSize == k || headingSize == null) {
                Units.parse(page.heading)?.let { dbg += "Pack count $it from heading"; return it }
            }
        }
        products.firstOrNull { Regex("(?i)$size").containsMatchIn(it.optString("name")) }
            ?.let { Units.parse(it.optString("name")) }
            ?.let { dbg += "Pack count $it from product data"; return it }
        return scan("page text", page.text) ?: scan("hidden page text", page.fullText).also {
            if (it == null) dbg += "Pack count: not found for ${Sizes.label(k)}"
        }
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
