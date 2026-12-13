package com.morpheus.deals.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.morpheus.deals.data.Repo
import com.morpheus.deals.work.AutoFinder

enum class Tab(val label: String, val icon: ImageVector) {
    DEALS("Deals", Icons.Filled.LocalOffer),
    LIST("List", Icons.Filled.Checklist),
    STORES("Stores", Icons.Filled.Storefront),
    MORE("More", Icons.Filled.MoreHoriz),
}

/** Aurora background + content + floating glass nav. Used by the app and by the screenshot tests. */
@Composable
fun AppFrame(tab: Tab, onTab: (Tab) -> Unit, content: @Composable (PaddingValues) -> Unit) {
    Box(Modifier.fillMaxSize().background(Palette.Void)) {
        AuroraBackground()
        val insets = WindowInsets.systemBars.asPaddingValues()
        content(PaddingValues(top = insets.calculateTopPadding() + 10.dp, bottom = insets.calculateBottomPadding() + 112.dp))
        // Fade the list out behind the floating bar.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(insets.calculateBottomPadding() + 150.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Palette.Void.copy(alpha = 0.85f), Palette.Void))),
        )
        // Same for the status bar area at the top.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(insets.calculateTopPadding() + 8.dp)
                .background(Brush.verticalGradient(listOf(Palette.Void.copy(alpha = 0.9f), Color.Transparent))),
        )
        GlassNavBar(
            tab, onTab,
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp),
        )
    }
}

@Composable
fun GlassNavBar(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .height(74.dp)
            .glass(RoundedCornerShape(30.dp), glow = Palette.Violet, elevation = 28.dp, base = 0.88f),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { t ->
            val on = t == selected
            Column(
                Modifier
                    .weight(1f)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(t) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .then(
                            if (on) Modifier
                                .background(Brush.radialGradient(listOf(Palette.Gold.copy(alpha = 0.42f), Palette.Gold.copy(alpha = 0.10f), Color.Transparent)), CircleShape)
                            else Modifier,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(t.icon, contentDescription = t.label, tint = if (on) Palette.GoldHi else Palette.Faint, modifier = Modifier.size(23.dp))
                }
                Text(
                    t.label,
                    style = Type.small.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Medium),
                    color = if (on) Palette.Gold else Palette.Faint,
                )
            }
        }
    }
}

@Composable
fun AppRoot(shared: MutableState<String?>, openItem: MutableState<String?>) {
    val ctx = LocalContext.current
    val state by Repo.state.collectAsState()
    var tab by rememberSaveable { mutableStateOf(Tab.DEALS) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // First launch of this version: go find every item at every store.
        if (Look.live) {
            Repo.state.value.items.filter { it.lastAutoSearch == 0L }.forEach { AutoFinder.start(ctx, it.id) }
            // Re-read any store whose pack size is missing (new count detection may find it now).
            val stale = System.currentTimeMillis() - 30 * 60_000
            Repo.state.value.items.forEach { item ->
                item.products.filter { it.priceCents != null && it.unitCount == null && it.lastChecked < stale }
                    .forEach { com.morpheus.deals.work.Checker.startRefresh(ctx, item.id, it.id) }
            }
        }
    }

    BackHandler(enabled = openItem.value != null) { openItem.value = null }

    val itemId = openItem.value?.takeIf { id -> state.items.any { it.id == id } }
    AppFrame(tab, onTab = { openItem.value = null; tab = it }) { pad ->
        AnimatedContent(
            targetState = itemId?.let { "item:$it" } ?: tab.name,
            transitionSpec = { (fadeIn(tween(260)) + scaleIn(tween(260), initialScale = 0.97f)) togetherWith fadeOut(tween(140)) },
            label = "screen",
        ) { key ->
            if (key.startsWith("item:")) {
                ItemScreen(state, key.removePrefix("item:"), pad, onBack = { openItem.value = null })
            } else when (Tab.valueOf(key)) {
                Tab.DEALS -> DealsScreen(state, pad, onOpen = { openItem.value = it })
                Tab.LIST -> ListScreen(state, pad, onOpen = { openItem.value = it }, onAddLink = { shared.value = it })
                Tab.STORES -> StoresScreen(state, pad)
                Tab.MORE -> MoreScreen(state, pad, onTrack = { shared.value = it })
            }
        }
    }

    shared.value?.let { url ->
        AddProductDialog(url = url, items = state.items, onDone = { newId ->
            shared.value = null
            if (newId != null) openItem.value = newId
        })
    }
}
