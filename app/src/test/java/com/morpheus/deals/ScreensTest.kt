package com.morpheus.deals

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.morpheus.deals.data.AppState
import com.morpheus.deals.data.Item
import com.morpheus.deals.data.Location
import com.morpheus.deals.data.PendingMatch
import com.morpheus.deals.data.PricePoint
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.Settings
import com.morpheus.deals.data.StoreId
import com.morpheus.deals.data.TrackedProduct
import com.morpheus.deals.ui.AppFrame
import com.morpheus.deals.ui.DealsScreen
import com.morpheus.deals.ui.ItemScreen
import com.morpheus.deals.ui.ListScreen
import com.morpheus.deals.ui.Look
import com.morpheus.deals.ui.MoreScreen
import com.morpheus.deals.ui.MorpheusTheme
import com.morpheus.deals.ui.StoresScreen
import com.morpheus.deals.ui.Tab
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders every screen with sample data to PNGs (app/build/screens) for design review. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi", application = android.app.Application::class)
class ScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private val now = System.currentTimeMillis()
    private val hr = 3600_000L

    private val napoleon = Location(id = "wn", store = StoreId.WALMART, name = "Napoleon", primary = true, cookies = "x=1", setupAt = now - 30 * hr)
    private val defiance = Location(id = "wd", store = StoreId.WALMART, name = "Defiance", cookies = "x=2", setupAt = now - 30 * hr)
    private val targetD = Location(id = "td", store = StoreId.TARGET, name = "Online (target.com)", primary = true)
    private val dollarGeneral = StoreId.customFrom("dollargeneral.com", true)!!.copy(label = "Dollar General", searchTemplate = "https://www.dollargeneral.com/search?q={q}")
    private val costco = Location(id = "co", store = StoreId.COSTCO, name = "Online (costco.com)", primary = true)
    private val chief = Location(id = "cn", store = StoreId.CHIEF, name = "Napoleon", primary = true)
    private val meijer = Location(id = "md", store = StoreId.MEIJER, name = "Defiance", primary = true)

    private fun hist(vararg c: Int) = c.mapIndexed { i, v -> PricePoint(now - (c.size - i) * 24 * hr, v) }

    private val coke = Item(
        id = "coke", name = "Coke 12 oz cans", unitLabel = "can", lastAutoSearch = now,
        products = listOf(
            TrackedProduct(id = "c1", store = StoreId.COSTCO, url = "u1", title = "Coca-Cola Classic, 12 fl oz, 35-count", priceCents = 1549, parsedUnits = 35, lastChecked = now - 2 * hr, history = hist(1649, 1649, 1549, 1549), priceSource = "Product data"),
            TrackedProduct(id = "c2", store = StoreId.WALMART, locationId = "wn", url = "u2", title = "Coca-Cola Soda Pop Cans, 12 fl oz, 24 Pack", priceCents = 1537, parsedUnits = 24, lastChecked = now - 2 * hr, history = hist(1597, 1537, 1537)),
            TrackedProduct(id = "c3", store = StoreId.WALMART, locationId = "wd", url = "u2", title = "Coca-Cola Soda Pop Cans, 12 fl oz, 24 Pack", priceCents = 1497, regularCents = 1537, onSale = true, saleText = "Rollback — was $15.37", parsedUnits = 24, lastChecked = now - 2 * hr, history = hist(1537, 1537, 1497)),
            TrackedProduct(id = "c4", store = StoreId.TARGET, locationId = "td", url = "u3", title = "Coca-Cola Soda - 24pk/12 fl oz Cans", priceCents = 1529, parsedUnits = 24, lastChecked = now - 3 * hr),
        ),
        pending = listOf(PendingMatch(id = "p1", store = StoreId.MEIJER, title = "Coca-Cola Original Taste Soda, 24 ct, 12 fl oz", url = "u4", score = 0.6)),
        storeNotes = mapOf(
            StoreId.CHIEF to "Chief's site search isn't supported here. Tap Look myself.",
            dollarGeneral to "Not found in Dollar General's search results. Tap Look myself to double-check.",
        ),
    )
    private val huggies5 = Item(
        id = "h5", name = "Huggies Size 5", unitLabel = "diaper", lastAutoSearch = now,
        products = listOf(
            TrackedProduct(id = "h1", store = StoreId.COSTCO, url = "u5", variant = "Size 5", title = "Huggies Plus Diapers Size 5", priceCents = 4499, regularCents = 4999, onSale = true, saleText = "$5.00 off", saleEnds = "12/24/26", parsedUnits = 156, lastChecked = now - hr, history = hist(4999, 4999, 4999, 4499), priceSource = "Picked Size 5 on the page · \"Your Price\""),
            TrackedProduct(id = "h2", store = StoreId.WALMART, locationId = "wn", url = "u6", title = "Huggies Plus Diapers Size 5 (27+ Pounds), 156 Count", priceCents = 6447, parsedUnits = 156, lastChecked = now - hr),
            TrackedProduct(id = "h3", store = StoreId.WALMART, locationId = "wd", url = "u6", title = "Huggies Plus Diapers Size 5 (27+ Pounds), 156 Count", priceCents = 6447, parsedUnits = 156, lastChecked = now - hr),
            TrackedProduct(id = "h4", store = StoreId.TARGET, locationId = "td", url = "u7", title = "Huggies Plus Diapers - Size 3 - 204ct", error = "Wrong size: this page is Size 3, not Size 5. Finding the right one…", auto = true, lastChecked = now - hr),
        ),
    )
    private val huggies4 = Item(
        id = "h4i", name = "Huggies Size 4", unitLabel = "diaper", lastAutoSearch = 0,
        products = listOf(
            TrackedProduct(id = "h41", store = StoreId.COSTCO, url = "u5", variant = "Size 4", title = "Huggies Plus Diapers Size 4", priceCents = 4999, lastChecked = now - hr, priceSource = "Picked Size 4 on the page · \"Your Price\""),
            TrackedProduct(id = "h42", store = StoreId.WALMART, locationId = "wn", url = "u10", title = "Huggies Plus Diapers Size 4 (22-37 Pounds), 180 Count", priceCents = 6799, parsedUnits = 180, lastChecked = now - hr),
        ),
    )
    private val dew = Item(
        id = "dew", name = "Mountain Dew 12 oz cans", unitLabel = "can", lastAutoSearch = now,
        products = listOf(
            TrackedProduct(id = "d1", store = StoreId.WALMART, locationId = "wn", url = "u8", title = "Mountain Dew Citrus Soda, 12 fl oz 24 Pack Cans", priceCents = 1248, parsedUnits = 24, lastChecked = now - 2 * hr),
            TrackedProduct(id = "d2", store = StoreId.TARGET, locationId = "td", url = "u9", title = "Mountain Dew Soda - 24pk/12 fl oz Cans", priceCents = 1399, parsedUnits = 24, lastChecked = now - 2 * hr),
        ),
    )

    private val sample = AppState(
        items = listOf(huggies5, coke, huggies4, dew),
        locations = listOf(costco, napoleon, defiance, meijer, chief, targetD, Location(id = "dg", store = dollarGeneral, name = "Online", primary = true)),
        settings = Settings(lastFullCheck = now - 2 * hr, seedVersion = 99),
        customStores = listOf(dollarGeneral),
    )

    @Before
    fun setUp() {
        Look.live = false
        Repo.update { sample }
    }

    private fun shoot(name: String, tab: Tab, content: @androidx.compose.runtime.Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit) {
        compose.setContent { MorpheusTheme { AppFrame(tab, {}) { pad -> content(pad) } } }
        compose.onRoot().captureRoboImage("build/screens/$name.png")
    }

    @Test fun a_deals() = shoot("1-deals", Tab.DEALS) { DealsScreen(sample, it) {} }

    @Test fun b_list() = shoot("2-list", Tab.LIST) { ListScreen(sample, it, {}, {}) }

    @Config(qualifiers = "w412dp-h2100dp-xxhdpi")
    @Test fun c_item_coke() = shoot("3-item-coke", Tab.LIST) { ItemScreen(sample, "coke", it) {} }

    @Config(qualifiers = "w412dp-h1700dp-xxhdpi")
    @Test fun d_item_huggies() = shoot("4-item-huggies", Tab.LIST) { ItemScreen(sample, "h5", it) {} }

    @Config(qualifiers = "w412dp-h2000dp-xxhdpi")
    @Test fun e_stores() = shoot("5-stores", Tab.STORES) { StoresScreen(sample, it) }

    @Config(qualifiers = "w412dp-h1500dp-xxhdpi")
    @Test fun f_more() = shoot("6-more", Tab.MORE) { MoreScreen(sample, it) {} }

    @Config(qualifiers = "w412dp-h1500dp-xxhdpi")
    @Test fun h_item_huggies4() = shoot("8-item-huggies4", Tab.LIST) { ItemScreen(sample, "h4i", it) {} }

    @Test fun g_item_coke_phone() = shoot("7-item-coke-phone", Tab.LIST) { ItemScreen(sample, "coke", it) {} }
}
