package com.morpheus.deals.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.morpheus.deals.MainActivity
import com.morpheus.deals.R
import com.morpheus.deals.data.Item
import com.morpheus.deals.data.TrackedProduct
import com.morpheus.deals.ui.money
import com.morpheus.deals.ui.priceForPack
import com.morpheus.deals.ui.storeLabel
import com.morpheus.deals.ui.unitText

object Notifier {
    private const val DEALS = "deals"
    private const val SYSTEM = "system"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(DEALS, "Deals", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(SYSTEM, "App updates", NotificationManager.IMPORTANCE_LOW))
    }

    fun deal(context: Context, item: Item, p: TrackedProduct) {
        val title = "${item.name}: ${p.dealLabel ?: "deal"} at ${storeLabel(p)}"
        val text = buildString {
            append(priceForPack(p, item))
            unitText(p, item)?.let { append(" · $it") }
            p.regularCents?.let { append(" · was ${money(it)}") }
            p.saleEnds?.let { append(" · ends $it") }
        }
        val open = PendingIntent.getActivity(
            context, item.id.hashCode(),
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_ITEM, item.id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        post(context, DEALS, (item.id + p.id).hashCode(), title, text, open)
    }

    fun simple(context: Context, id: Int, title: String, text: String, intent: PendingIntent?) =
        post(context, SYSTEM, id, title, text, intent)

    private fun post(context: Context, channel: String, id: Int, title: String, text: String, intent: PendingIntent?) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .apply { if (intent != null) setContentIntent(intent) }
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (_: SecurityException) {
        }
    }
}
