package com.morpheus.deals.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.morpheus.deals.data.Repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val versionCode: Long, val versionName: String, val apkUrl: String)

/**
 * Self-updater. Your PC publishes version.json + the APK (scripts/publish.ps1) and serves
 * them over Tailscale (scripts/serve.ps1). The app checks that address daily and installs
 * newer builds itself. After the first install, Android usually needs no tap at all.
 */
object Updater {

    fun currentVersion(context: Context): Long =
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))

    suspend fun fetch(versionUrl: String): UpdateInfo = withContext(Dispatchers.IO) {
        val conn = (URL(versionUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            useCaches = false
        }
        try {
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val j = JSONObject(body)
            UpdateInfo(
                versionCode = j.getLong("versionCode"),
                versionName = j.optString("versionName"),
                apkUrl = URL(URL(versionUrl), j.optString("apk", "morpheus-deals.apk")).toString(),
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun install(context: Context, info: UpdateInfo) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 60_000
            }
            try {
                conn.inputStream.use { input ->
                    session.openWrite("morpheus-deals.apk", 0, -1).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
            } finally {
                conn.disconnect()
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(
                context, sessionId, Intent(context, InstallReceiver::class.java), flags,
            )
            session.commit(pending.intentSender)
        }
    }

    /** Called by the daily worker: installs silently if a newer build is published. */
    suspend fun backgroundCheck(context: Context) {
        val url = Repo.state.value.settings.updateUrl.trim()
        if (url.isBlank()) return
        if (!context.packageManager.canRequestPackageInstalls()) return
        val info = fetch(url)
        if (info.versionCode > currentVersion(context)) install(context, info)
    }
}
