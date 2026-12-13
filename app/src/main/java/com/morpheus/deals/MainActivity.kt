package com.morpheus.deals

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.morpheus.deals.data.Repo
import com.morpheus.deals.ui.AppRoot
import com.morpheus.deals.ui.MorpheusTheme

class MainActivity : ComponentActivity() {

    /** A product link shared into the app, waiting to be added. */
    private val shared = mutableStateOf<String?>(null)

    /** Item to open (from a notification). */
    private val openItem = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        Repo.init(this)
        handle(intent)
        setContent {
            MorpheusTheme {
                AppRoot(shared = shared, openItem = openItem)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Lets the page reader run its hidden browser full-size inside this window while the app is open.
        com.morpheus.deals.scrape.PageLoader.host = findViewById(android.R.id.content)
    }

    override fun onPause() {
        com.morpheus.deals.scrape.PageLoader.host = null
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent == null) return
        intent.getStringExtra(EXTRA_ITEM)?.let { openItem.value = it }
        if (intent.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            findUrl(text)?.let { shared.value = it }
        }
    }

    companion object {
        const val EXTRA_ITEM = "item_id"

        fun findUrl(text: String): String? =
            Regex("""https?://[^\s"'<>]+""").find(text)?.value?.trimEnd('.', ',', ')')
    }
}
