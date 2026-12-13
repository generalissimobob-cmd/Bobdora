package com.morpheus.deals.scrape

/** Diaper-style sizes: "Size 5", "Size Newborn". Ranges like "Sizes 3 - 7" are not a size. */
object Sizes {
    private val rx = Regex("""(?i)\bsize\s*(\d{1,2}|newborn|nb)\b(?!\s*[-–]\s*\d)""")

    /** "5" / "newborn" for the first size a text mentions. */
    fun first(text: String?): String? = text?.let { rx.find(it)?.groupValues?.get(1)?.lowercase()?.let(::norm) }

    fun all(text: String?): List<String> =
        text?.let { t -> rx.findAll(t).map { norm(it.groupValues[1].lowercase()) }.distinct().toList() } ?: emptyList()

    /** Normalized key for a size label ("Size 5" -> "5"). */
    fun key(label: String?): String? = first(label) ?: label?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    fun same(a: String?, b: String?): Boolean = a != null && b != null && key(a) == key(b)

    /** Display label for a key: "5" -> "Size 5". */
    fun label(key: String): String = "Size " + if (key == "newborn") "Newborn" else key.uppercase()

    /** The size a name asks for, e.g. "Huggies Size 5" -> "Size 5". */
    fun wanted(name: String?): String? = first(name)?.let(::label)

    /** Rewrites a title to the chosen size: "Huggies Plus Size 3, 204-count" -> "Huggies Plus Size 5". */
    fun retitle(title: String, wanted: String): String {
        val k = key(wanted) ?: return title
        return if (rx.containsMatchIn(title)) {
            rx.replace(title, label(k)).replace(Regex("""(?i),?\s*\d{1,4}\s*-?\s*(?:count|ct)\b"""), "")
        } else "$title · ${label(k)}"
    }

    private fun norm(k: String) = if (k == "nb") "newborn" else k
}
