package com.morpheus.deals.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.morpheus.deals.MainActivity
import com.morpheus.deals.data.AppState
import com.morpheus.deals.data.Item
import com.morpheus.deals.data.Repo
import com.morpheus.deals.data.StoreId
import com.morpheus.deals.data.TrackedProduct
import com.morpheus.deals.work.AutoFinder
import com.morpheus.deals.work.Checker

@Composable
fun ListScreen(state: AppState, pad: PaddingValues, onOpen: (String) -> Unit, onAddLink: (String) -> Unit) {
    val searching by AutoFinder.status.collectAsState()
    var showLink by remember { mutableStateOf(false) }

    LazyColumn(contentPadding = screenPad(pad), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            ScreenHeader("Your list", "${state.items.size} items · every price, every store") {
                GlassButton("Add", Icons.Filled.Link, { showLink = true })
            }
        }
        if (state.items.isEmpty()) item {
            EmptyGlass(
                Icons.Filled.AutoAwesome, "Start your list",
                "Share a product from Costco, Walmart, Meijer or Target to Morpheus Deals, or tap Add and paste a link.",
            )
        }
        items(state.items, key = { it.id }) { item ->
            ItemSummaryCard(item, searching = searching[item.id], onClick = { onOpen(item.id) })
        }
    }

    if (showLink) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showLink = false },
            containerColor = Palette.Panel,
            title = { Text("Add by link", style = Type.title) },
            text = {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = { Text("Product page link") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    MainActivity.findUrl(text)?.let(onAddLink)
                    showLink = false
                }) { Text("Next") }
            },
            dismissButton = { TextButton(onClick = { showLink = false }) { Text("Cancel") } },
        )
    }
}

/** Shown when a link is shared into the app. Adding it also searches your other stores automatically. */
@Composable
fun AddProductDialog(url: String, items: List<Item>, onDone: (String?) -> Unit) {
    val ctx = LocalContext.current
    val store = StoreId.fromUrl(url)
    var target by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var size by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { onDone(null) },
        containerColor = Palette.Panel,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StoreDot(store, 16.dp)
                Spacer(Modifier.height(0.dp))
                Text("  Add ${store.label} product", style = Type.title)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(url, style = Type.small, color = Palette.Faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = size, onValueChange = { size = it },
                    label = { Text("Size, if the page has several (Size 5)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                SectionLabel("Add to")
                Row(
                    Modifier.fillMaxWidth().selectable(selected = target == null, onClick = { target = null }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = target == null, onClick = { target = null })
                    Text("A new item", style = Type.body)
                }
                if (target == null) {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Name (filled in from the page)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                }
                items.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = target == item.id, onClick = { target = item.id }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = target == item.id, onClick = { target = item.id })
                        Text(item.name, style = Type.body)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Your other stores are searched automatically.", style = Type.small, color = Palette.Teal)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val product = TrackedProduct(store = store, url = url, variant = size.trim().ifBlank { null })
                val existing = target
                val itemId = if (existing == null) {
                    val item = Item(name = name.trim().ifBlank { Checker.NEW_ITEM }, products = listOf(product))
                    Repo.addItem(item)
                    item.id
                } else {
                    Repo.addProduct(existing, product)
                    existing
                }
                Checker.startRefreshAllFor(ctx, itemId, url, nameNewItem = existing == null)
                AutoFinder.start(ctx, itemId)
                onDone(itemId)
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel") } },
    )
}
