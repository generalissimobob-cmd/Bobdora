package com.morpheus.deals.scrape

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/** What we pulled out of a fully rendered page. */
data class PageResult(
    val url: String,
    val title: String = "",
    val text: String = "",
    val ld: List<String> = emptyList(),
    val metas: Map<String, String> = emptyMap(),
    val links: List<Pair<String, String>> = emptyList(),
    val error: String? = null,
)

/**
 * Loads a page in a hidden WebView (a real Chrome engine) so the store's own scripts run,
 * waits for it to settle, then grabs the text, structured product data and links.
 * Shares cookies with the sign-in screen, so store logins and "my store" choices carry over.
 */
class PageLoader(private val context: Context) {

    suspend fun load(url: String, settleMs: Long = 6000, timeoutMs: Long = 60_000): PageResult =
        try {
            withContext(Dispatchers.Main) {
                withTimeout(timeoutMs) { loadInner(url, settleMs) }
            }
        } catch (e: TimeoutCancellationException) {
            PageResult(url, error = "Page took too long to load")
        } catch (e: Exception) {
            PageResult(url, error = "Couldn't load page: ${e.message}")
        }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun loadInner(url: String, settleMs: Long): PageResult =
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            val wv = WebView(context.applicationContext)
            configure(wv)
            var finished = false
            var grab: Runnable? = null

            fun finish(result: PageResult) {
                if (finished) return
                finished = true
                grab?.let { handler.removeCallbacks(it) }
                wv.stopLoading()
                wv.destroy()
                if (cont.isActive) cont.resume(result)
            }

            val grabber = Runnable {
                if (finished) return@Runnable
                wv.evaluateJavascript(GRAB_JS) { raw -> finish(parse(url, raw)) }
            }
            grab = grabber

            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, loadedUrl: String) {
                    // Restart the settle timer on every finish (redirects, late frames).
                    handler.removeCallbacks(grabber)
                    handler.postDelayed(grabber, settleMs)
                }
            }
            // Safety net in case onPageFinished never fires.
            handler.postDelayed(grabber, settleMs * 4)

            cont.invokeOnCancellation {
                handler.post {
                    if (!finished) {
                        finished = true
                        handler.removeCallbacks(grabber)
                        wv.destroy()
                    }
                }
            }
            wv.loadUrl(url)
        }

    private fun parse(url: String, raw: String?): PageResult {
        if (raw == null || raw == "null") return PageResult(url, error = "Page returned nothing")
        return try {
            val json = JSONTokener(raw).nextValue() as? String
                ?: return PageResult(url, error = "Unexpected page result")
            val o = JSONObject(json)
            if (o.has("error")) return PageResult(url, error = o.optString("error"))
            val ld = o.optJSONArray("ld")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
            val metas = mutableMapOf<String, String>()
            o.optJSONObject("metas")?.let { m -> m.keys().forEach { k -> metas[k] = m.optString(k) } }
            val links = mutableListOf<Pair<String, String>>()
            o.optJSONArray("links")?.let { a ->
                for (i in 0 until a.length()) {
                    val pair = a.optJSONArray(i) ?: continue
                    links += pair.optString(0) to pair.optString(1)
                }
            }
            PageResult(
                url = o.optString("url", url),
                title = o.optString("title"),
                text = o.optString("text"),
                ld = ld,
                metas = metas,
                links = links,
                error = blockedReason(o.optString("title"), o.optString("text")),
            )
        } catch (e: Exception) {
            PageResult(url, error = "Couldn't read page: ${e.message}")
        }
    }

    /** Detects robot checks / access-denied pages so we report them instead of a wrong price. */
    private fun blockedReason(title: String, text: String): String? {
        val t = (title + " " + text.take(1500)).lowercase()
        val signs = listOf(
            "access denied", "robot or human", "are you a robot", "verify you are human",
            "press & hold", "press and hold", "unusual traffic", "request blocked", "captcha",
        )
        return signs.firstOrNull { it in t }?.let { "Store blocked the check (\"$it\"). Open the store in Stores tab, then try again." }
    }

    companion object {
        fun userAgent(context: Context): String =
            WebSettings.getDefaultUserAgent(context).replace("; wv", "")

        @SuppressLint("SetJavaScriptEnabled")
        fun configure(wv: WebView) {
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.loadsImagesAutomatically = false
            wv.settings.userAgentString = userAgent(wv.context)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        }

        private const val GRAB_JS = """
(function(){
  try {
    var ld = [].slice.call(document.querySelectorAll('script[type="application/ld+json"]'))
      .map(function(s){ return s.textContent || ''; }).slice(0, 25);
    var metas = {};
    [].slice.call(document.querySelectorAll('meta[property],meta[name],meta[itemprop]')).forEach(function(m){
      var k = m.getAttribute('property') || m.getAttribute('name') || m.getAttribute('itemprop');
      if (k && /price|currency|title|gtin|upc|sku/i.test(k)) metas[k] = m.getAttribute('content') || '';
    });
    [].slice.call(document.querySelectorAll('[itemprop=price]')).slice(0,3).forEach(function(e,i){
      metas['itemprop-price-'+i] = e.getAttribute('content') || e.textContent || '';
    });
    var links = [].slice.call(document.querySelectorAll('a[href]')).slice(0, 800).map(function(a){
      return [a.href, ((a.innerText || a.getAttribute('aria-label') || a.title || '') + '').trim().slice(0, 240)];
    });
    var text = ((document.body && document.body.innerText) || '').slice(0, 120000);
    return JSON.stringify({url: location.href, title: document.title, text: text, ld: ld, metas: metas, links: links});
  } catch (e) { return JSON.stringify({error: String(e)}); }
})()
"""
    }
}
