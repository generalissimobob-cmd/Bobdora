package com.morpheus.deals.scrape

/**
 * Decides whether a search result at another store is the same thing you're tracking.
 * Same brand + same product words + same can size + same diaper size = auto-match.
 * A different flavor (Diet, Zero, Cherry…) or container (bottles vs cans) is never a match.
 */
object Matcher {
    const val AUTO = 0.75
    const val MAYBE = 0.4

    private val stop = setOf(
        "oz", "fl", "pack", "pk", "count", "ct", "cans", "can", "the", "and", "with", "size", "sizes", "of",
        "for", "new", "soda", "pop", "soft", "drink", "drinks", "each", "total", "baby", "original", "classic",
        "regular", "citrus", "taste", "pounds", "lbs", "lb", "select", "more", "options", "packaging", "may", "vary",
        "fridge", "box", "case", "value", "bulk", "jumbo", "giant", "mega", "super", "economy",
    )
    private val flavors = setOf(
        "diet", "zero", "sugar", "cherry", "vanilla", "caffeine", "lime", "orange", "baja", "blast", "code", "red",
        "voltage", "livewire", "kickstart", "frost", "bite", "mini", "lemon", "ginger", "cream", "spiced", "berry",
        "grape", "strawberry", "mango", "pineapple", "major", "melon", "liter", "liters", "2l", "rise",
    )
    private val lines = setOf(
        "little", "movers", "snugglers", "snug", "dry", "skin", "essentials", "special", "delivery", "overnites",
        "overnight", "pull", "ups", "pants", "sensitive", "pure", "natural", "swimmers", "goodnites", "training",
    )
    private val synonyms = mapOf(
        "coke" to listOf("coca", "cola"),
        "mtn" to listOf("mountain"),
        "cocacola" to listOf("coca", "cola"),
    )

    fun tokens(s: String): Set<String> =
        s.lowercase().replace("coca-cola", "coca cola").split(Regex("""[^a-z0-9.]+"""))
            .map { it.trim('.') }
            .filter { it.length >= 2 && !it.first().isDigit() }
            .flatMap { synonyms[it] ?: listOf(it) }
            .toSet()

    private fun ounces(s: String): Set<Double> =
        Regex("""(?i)(\d+(?:\.\d+)?)\s*(?:fl\.?\s*)?oz""").findAll(s).mapNotNull { it.groupValues[1].toDoubleOrNull() }.toSet()

    private fun container(s: String): String? {
        val t = s.lowercase()
        return when {
            Regex("""\bcans?\b""").containsMatchIn(t) -> "can"
            Regex("""\bbottles?\b""").containsMatchIn(t) -> "bottle"
            else -> null
        }
    }

    private val sizeRx = Regex("""(?i)\bsize\s*(\d{1,2}|newborn|nb)\b(?!\s*-)""")

    fun mentionsVariant(title: String, variant: String): Boolean {
        val want = sizeRx.find(variant)?.groupValues?.get(1)?.lowercase()
        if (want != null) return sizeRx.findAll(title).any { it.groupValues[1].lowercase() == want }
        return title.contains(variant, ignoreCase = true)
    }

    /** 0.0 (different thing) .. 1.0 (same thing). */
    fun score(sourceTitle: String, variant: String?, candidate: String): Double {
        val src = tokens(sourceTitle) - stop
        val cand = tokens(candidate) - stop
        if (src.isEmpty() || cand.isEmpty()) return 0.0

        // Brand must match.
        val brand = tokens(sourceTitle).firstOrNull { it !in stop } ?: return 0.0
        if (brand !in cand) return 0.0

        // Different flavor = different product.
        if ((cand - src).any { it in flavors }) return 0.0
        if ((src - cand).any { it in flavors }) return 0.0

        // Same can/bottle size and container.
        val so = ounces(sourceTitle)
        val co = ounces(candidate)
        if (so.isNotEmpty() && co.isNotEmpty() && so.intersect(co).isEmpty()) return 0.0
        val sc = container(sourceTitle)
        val cc = container(candidate)
        if (sc != null && cc != null && sc != cc) return 0.0

        var score = src.count { it in cand }.toDouble() / src.size

        // Diaper sizes: must be the same size; a multi-size page is only a "maybe".
        if (variant != null) {
            val otherSize = sizeRx.findAll(candidate).any() && !mentionsVariant(candidate, variant)
            if (otherSize) return 0.0
            if (!mentionsVariant(candidate, variant)) score = minOf(score, 0.6)
        }
        // A different product line (Little Movers vs Plus) needs your OK.
        if ((cand - src).any { it in lines }) score = minOf(score, 0.6)
        return score
    }
}
