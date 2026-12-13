package com.morpheus.deals.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.morpheus.deals.data.Repo

enum class Tab(val label: String, val icon: ImageVector) {
    DEALS("Deals", Icons.Filled.LocalOffer),
    ITEMS("My Items", Icons.Filled.Checklist),
    STORES("Stores", Icons.Filled.Storefront),
    TEST("Test", Icons.Filled.Science),
    SETTINGS("Settings", Icons.Filled.Settings),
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
    }

    BackHandler(enabled = openItem.value != null) { openItem.value = null }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t && openItem.value == null,
                        onClick = { openItem.value = null; tab = t },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label, maxLines = 1) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val itemId = openItem.value
            if (itemId != null && state.items.any { it.id == itemId }) {
                ItemDetailScreen(itemId = itemId, onBack = { openItem.value = null })
            } else when (tab) {
                Tab.DEALS -> DealsScreen(state, onOpen = { openItem.value = it })
                Tab.ITEMS -> ItemsScreen(state, onOpen = { openItem.value = it }, onAddLink = { shared.value = it })
                Tab.STORES -> StoresScreen(state)
                Tab.TEST -> TestScreen(onAdd = { shared.value = it })
                Tab.SETTINGS -> SettingsScreen(state)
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
