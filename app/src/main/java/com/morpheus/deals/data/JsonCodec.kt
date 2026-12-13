package com.morpheus.deals.data

import org.json.JSONArray
import org.json.JSONObject

/** Saves and loads the whole app state as one JSON file. */
object JsonCodec {

    fun encode(s: AppState): String = JSONObject().apply {
        put("version", 1)
        put("items", JSONArray().apply { s.items.forEach { put(item(it)) } })
        put("locations", JSONArray().apply { s.locations.forEach { put(location(it)) } })
        put("customStores", JSONArray().apply {
            s.customStores.forEach { c ->
                put(
                    JSONObject().put("id", c.name).put("label", c.label).put("hosts", JSONArray(c.hosts))
                        .put("home", c.homeUrl).put("online", c.onlineOnly).putOpt("search", c.searchTemplate),
                )
            }
        })
        put(
            "settings",
            JSONObject()
                .put("updateUrl", s.settings.updateUrl)
                .put("checkHour", s.settings.checkHour)
                .put("lastFullCheck", s.settings.lastFullCheck)
                .put("seedVersion", s.settings.seedVersion),
        )
    }.toString()

    fun decode(text: String): AppState {
        val o = JSONObject(text)
        // Added stores first, so products and locations can refer to them.
        val custom = o.optJSONArray("customStores").objects().map { c ->
            val hosts = c.optJSONArray("hosts")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
            StoreId(
                name = c.optString("id"), label = c.optString("label"), hosts = hosts,
                homeUrl = c.optString("home"), onlineOnly = c.optBoolean("online", true),
                searchTemplate = c.str("search"), custom = true,
            )
        }
        StoreId.customStores = custom
        val items = o.optJSONArray("items").objects().map(::readItem)
        val locations = o.optJSONArray("locations").objects().map(::readLocation)
        val st = o.optJSONObject("settings") ?: JSONObject()
        return AppState(
            items = items,
            customStores = custom,
            locations = locations,
            settings = Settings(
                updateUrl = st.optString("updateUrl", ""),
                checkHour = st.optInt("checkHour", 7),
                lastFullCheck = st.optLong("lastFullCheck", 0),
                seedVersion = st.optInt("seedVersion", 0),
            ),
        )
    }

    private fun item(i: Item) = JSONObject().apply {
        put("id", i.id)
        put("name", i.name)
        put("unitLabel", i.unitLabel)
        putOpt("targetUnitCents", i.targetUnitCents)
        put("products", JSONArray().apply { i.products.forEach { put(product(it)) } })
        put("pending", JSONArray().apply {
            i.pending.forEach {
                put(JSONObject().put("id", it.id).put("store", it.store.name).put("title", it.title).put("url", it.url).put("score", it.score))
            }
        })
        put("storeNotes", JSONObject().apply { i.storeNotes.forEach { (k, v) -> put(k.name, v) } })
        put("lastAutoSearch", i.lastAutoSearch)
    }

    private fun product(p: TrackedProduct) = JSONObject().apply {
        put("id", p.id)
        put("store", p.store.name)
        put("url", p.url)
        putOpt("variant", p.variant)
        putOpt("locationId", p.locationId)
        put("title", p.title)
        putOpt("priceSource", p.priceSource)
        putOpt("priceCents", p.priceCents)
        putOpt("regularCents", p.regularCents)
        putOpt("parsedUnits", p.parsedUnits)
        putOpt("unitOverride", p.unitOverride)
        put("onSale", p.onSale)
        putOpt("saleText", p.saleText)
        putOpt("saleEnds", p.saleEnds)
        putOpt("upc", p.upc)
        put("lastChecked", p.lastChecked)
        putOpt("error", p.error)
        putOpt("notifiedKey", p.notifiedKey)
        put("auto", p.auto)
        put("history", JSONArray().apply {
            p.history.forEach { put(JSONArray().put(it.time).put(it.priceCents)) }
        })
    }

    private fun location(l: Location) = JSONObject()
        .put("id", l.id).put("store", l.store.name).put("name", l.name).put("primary", l.primary)
        .putOpt("cookies", l.cookies).put("setupAt", l.setupAt)

    private fun readItem(o: JSONObject) = Item(
        id = o.optString("id", newId()),
        name = o.optString("name", "Item"),
        unitLabel = o.optString("unitLabel", "unit"),
        targetUnitCents = o.dbl("targetUnitCents"),
        products = o.optJSONArray("products").objects().map(::readProduct),
        pending = o.optJSONArray("pending").objects().mapNotNull { m ->
            val store = runCatching { StoreId.valueOf(m.optString("store")) }.getOrNull() ?: return@mapNotNull null
            PendingMatch(m.optString("id", newId()), store, m.optString("title"), m.optString("url"), m.optDouble("score", 0.0))
        },
        storeNotes = o.optJSONObject("storeNotes")?.let { n ->
            n.keys().asSequence().mapNotNull { k ->
                runCatching { StoreId.valueOf(k) }.getOrNull()?.let { it to n.optString(k) }
            }.toMap()
        } ?: emptyMap(),
        lastAutoSearch = o.optLong("lastAutoSearch", 0),
    )

    private fun readProduct(o: JSONObject): TrackedProduct {
        val hist = o.optJSONArray("history")
        val points = mutableListOf<PricePoint>()
        if (hist != null) for (i in 0 until hist.length()) {
            val a = hist.optJSONArray(i) ?: continue
            points += PricePoint(a.optLong(0), a.optInt(1))
        }
        return TrackedProduct(
            id = o.optString("id", newId()),
            store = runCatching { StoreId.valueOf(o.optString("store")) }.getOrDefault(StoreId.OTHER),
            url = o.optString("url"),
            variant = o.str("variant"),
            locationId = o.str("locationId"),
            title = o.optString("title", ""),
            priceSource = o.str("priceSource"),
            priceCents = o.int("priceCents"),
            regularCents = o.int("regularCents"),
            parsedUnits = o.int("parsedUnits"),
            unitOverride = o.int("unitOverride"),
            onSale = o.optBoolean("onSale", false),
            saleText = o.str("saleText"),
            saleEnds = o.str("saleEnds"),
            upc = o.str("upc"),
            lastChecked = o.optLong("lastChecked", 0),
            error = o.str("error"),
            notifiedKey = o.str("notifiedKey"),
            auto = o.optBoolean("auto", false),
            history = points,
        )
    }

    private fun readLocation(o: JSONObject) = Location(
        id = o.optString("id", newId()),
        store = runCatching { StoreId.valueOf(o.optString("store")) }.getOrDefault(StoreId.OTHER),
        name = o.optString("name"),
        primary = o.optBoolean("primary", false),
        cookies = o.str("cookies"),
        setupAt = o.optLong("setupAt", 0),
    )

    private fun JSONArray?.objects(): List<JSONObject> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optJSONObject(it) }
    }

    private fun JSONObject.int(k: String): Int? = if (has(k) && !isNull(k)) optInt(k) else null
    private fun JSONObject.dbl(k: String): Double? = if (has(k) && !isNull(k)) optDouble(k) else null
    private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) optString(k) else null
}
