package com.morpheus.deals.scrape

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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
    /** For each link: the text of the result box around it (name, price…), same order as [links]. */
    val cards: List<String> = emptyList(),
    /** The site's search address with {q}, if the page advertises one (OpenSearch or its search box). */
    val searchForm: String? = null,
    val openSearchUrl: String? = null,
    val error: String? = null,
    /** Size buttons/options found on the page, e.g. ["Size 3", "Size 4", "Size 5"]. */
    val sizes: List<String> = emptyList(),
    /** What happened when we tried to pick a size: "clicked:…", "select", "none", or null if not asked. */
    val selectResult: String? = null,
    /** The product heading(s) as shown right now (updates after a size is picked). */
    val heading: String = "",
    /** How long we waited for results to appear, for the search tester. */
    val waited: String? = null,
    /** All page text including collapsed/hidden sections (specs tabs, accordions). */
    val fullText: String = "",
) {
    val sizeSelected: Boolean get() = selectResult?.startsWith("clicked") == true || selectResult == "select"
}

/**
 * Loads a page in a hidden WebView (a real Chrome engine) so the store's own scripts run,
 * waits for it to settle, then grabs the text, structured product data and links.
 * Shares cookies with the sign-in screen, so store logins and "my store" choices carry over.
 */
class PageLoader(private val context: Context) {

    /**
     * @param select a size to pick on the page first ("Size 5"), exactly like tapping it yourself.
     */
    suspend fun load(
        url: String, settleMs: Long = 6000, timeoutMs: Long = 75_000, select: String? = null,
        /** Scroll down first so search results that load as you scroll are there. */
        scroll: Boolean = false,
        /** JS that counts what we're waiting for (e.g. product links); polled until it shows up and settles. */
        waitFor: String? = null,
    ): PageResult =
        try {
            withContext(Dispatchers.Main) {
                withTimeout(timeoutMs) { loadInner(url, settleMs, select, scroll, waitFor) }
            }
        } catch (e: TimeoutCancellationException) {
            PageResult(url, error = "Page took too long to load")
        } catch (e: Exception) {
            PageResult(url, error = "Couldn't load page: ${e.message}")
        }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun loadInner(url: String, settleMs: Long, select: String?, scroll: Boolean, waitFor: String?): PageResult =
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            val parent = host
            val wv = WebView(parent?.context ?: context.applicationContext)
            configure(wv)
            wv.settings.offscreenPreRaster = true
            wv.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            wv.setOnTouchListener { _, _ -> true }
            if (parent != null) {
                // Full-size, behind the app's own (opaque) screen: the site thinks it's on screen and
                // builds everything it would for you, including results that only load when visible.
                parent.addView(wv, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            } else {
                // No window (background check): still give it a real phone-sized screen.
                val dm = context.resources.displayMetrics
                val w = dm.widthPixels.takeIf { it > 0 } ?: 1080
                val h = dm.heightPixels.takeIf { it > 0 } ?: 2400
                wv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                wv.layout(0, 0, w, h)
            }
            var finished = false
            var grab: Runnable? = null
            var waitLog: String? = null

            fun finish(result: PageResult) {
                if (finished) return
                finished = true
                grab?.let { handler.removeCallbacks(it) }
                wv.stopLoading()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
                if (cont.isActive) cont.resume(result.copy(waited = waitLog))
            }

            var selectResult: String? = null
            fun grabNow() {
                if (finished) return
                wv.evaluateJavascript(GRAB_JS) { raw -> finish(parse(url, raw).copy(selectResult = selectResult)) }
            }
            fun trySelect(allowOpen: Boolean) {
                val key = com.morpheus.deals.scrape.Sizes.key(select) ?: return grabNow()
                wv.evaluateJavascript(selectJs(key, allowOpen)) { raw ->
                    if (finished) return@evaluateJavascript
                    val r = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: "none"
                    selectResult = r
                    when {
                        // Opened a size dropdown: give it a moment, then pick from the list.
                        r == "opened" && allowOpen -> handler.postDelayed({ trySelect(false) }, 1400)
                        // Picked it: wait for the price to update.
                        r.startsWith("clicked") || r == "select" -> handler.postDelayed({ grabNow() }, 3800)
                        else -> grabNow()
                    }
                }
            }
            var started = false
            val grabber = Runnable {
                if (finished || started) return@Runnable
                started = true
                fun afterReady() {
                    when {
                        select != null -> trySelect(true)
                        scroll -> {
                            wv.evaluateJavascript("window.scrollTo(0, document.body.scrollHeight / 2)", null)
                            handler.postDelayed({
                                if (!finished) wv.evaluateJavascript("window.scrollTo(0, document.body.scrollHeight)", null)
                                handler.postDelayed({ grabNow() }, 2200)
                            }, 1600)
                        }
                        else -> grabNow()
                    }
                }
                if (waitFor == null) {
                    afterReady()
                } else {
                    // Check every second until results show up and stop changing (max ~20s).
                    var last = -1
                    var tries = 0
                    val counts = mutableListOf<Int>()
                    fun poll() {
                        if (finished) return
                        wv.evaluateJavascript(waitFor) { raw ->
                            if (finished) return@evaluateJavascript
                            val n = raw?.trim('"')?.toDoubleOrNull()?.toInt() ?: 0
                            counts += n
                            tries++
                            // Nudge the page each second so "load as you scroll" lists keep loading.
                            wv.evaluateJavascript("window.scrollBy(0, Math.max(400, window.innerHeight * 0.8))", null)
                            if ((n > 0 && n == last && tries >= 3) || tries >= 20) {
                                waitLog = "waited ${tries}s, counts=$counts"
                                wv.evaluateJavascript("window.scrollTo(0, 0)", null)
                                afterReady()
                            } else {
                                last = n
                                handler.postDelayed({ poll() }, 1000)
                            }
                        }
                    }
                    poll()
                }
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
            val cards = mutableListOf<String>()
            o.optJSONArray("links")?.let { a ->
                for (i in 0 until a.length()) {
                    val pair = a.optJSONArray(i) ?: continue
                    links += pair.optString(0) to pair.optString(1)
                    cards += pair.optString(2)
                }
            }
            val sizes = o.optJSONArray("sizes")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
            PageResult(
                url = o.optString("url", url),
                title = o.optString("title"),
                text = o.optString("text"),
                ld = ld,
                metas = metas,
                links = links,
                error = blockedReason(o.optString("title"), o.optString("text")),
                sizes = sizes,
                heading = o.optString("heading"),
                fullText = o.optString("full"),
                cards = cards,
                searchForm = o.optString("searchForm").takeIf { it.isNotBlank() },
                openSearchUrl = o.optString("openSearch").takeIf { it.isNotBlank() },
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
        /** The open app's window, when there is one (set by MainActivity). */
        @Volatile
        var host: ViewGroup? = null

        /** Counts links that look like product pages on the page right now. */
        const val COUNT_PRODUCTS_JS = """
(function(){
  var rx = /\/(product|products|p|ip|dp|item|pd)\/|\d{5,}/i;
  var n = 0, as = document.querySelectorAll('a[href],[data-href],[data-url],[data-product-url]');
  for (var i = 0; i < as.length; i++) {
    var h = as[i].href || as[i].getAttribute('data-href') || as[i].getAttribute('data-url') || as[i].getAttribute('data-product-url') || '';
    if (rx.test(h) && h.indexOf(location.host) >= 0) n++;
  }
  return n;
})()
"""

        /**
         * Finds and taps the size on the page: a "Size 5" button/radio/option, an aria-label,
         * a <select>, or a "5" button inside a "Size" group. Can open a size dropdown first.
         */
        fun selectJs(key: String, allowOpen: Boolean): String {
            val want = key.replace("'", "")
            return """
(function(want, allowOpen){
  try {
    var rx = want === 'newborn' ? /^\s*size\s*(newborn|nb)\b/i : new RegExp('^\\s*size\\s*' + want + '(?!\\d)', 'i');
    function txt(el){ return ((el.innerText || el.textContent || el.value || '') + '').trim(); }
    function visible(el){ var r = el.getBoundingClientRect(); return r.width > 0 && r.height > 0; }
    function tap(el){ try { el.scrollIntoView({block:'center'}); } catch(e){} el.click(); return 'clicked:' + (txt(el) || el.getAttribute('aria-label') || '').slice(0, 30); }
    var interactive = [].slice.call(document.querySelectorAll('button,[role=radio],[role=option],[role=tab],label,a,input[type=radio]'));
    for (var i = 0; i < interactive.length; i++) {
      var el = interactive[i];
      var t = txt(el), a = el.getAttribute('aria-label') || '';
      if ((t.length <= 40 && rx.test(t)) || rx.test(a)) { if (visible(el) || el.tagName === 'INPUT') return tap(el); }
    }
    var generic = [].slice.call(document.querySelectorAll('span,div,li,p'));
    for (var j = 0; j < generic.length && j < 8000; j++) {
      var g = generic[j];
      if (g.children.length > 2) continue;
      var gt = txt(g);
      if (gt.length <= 30 && rx.test(gt) && visible(g)) {
        var target = g.closest('button,[role=radio],[role=option],label,a,li') || g;
        return tap(target);
      }
    }
    var sels = document.querySelectorAll('select');
    for (var s = 0; s < sels.length; s++) {
      var opts = sels[s].options;
      for (var o = 0; o < opts.length; o++) {
        if (rx.test(opts[o].text)) {
          sels[s].value = opts[o].value;
          sels[s].dispatchEvent(new Event('input', {bubbles:true}));
          sels[s].dispatchEvent(new Event('change', {bubbles:true}));
          return 'select';
        }
      }
    }
    var labels = [].slice.call(document.querySelectorAll('span,div,label,legend,h2,h3,h4,p'));
    for (var k = 0; k < labels.length && k < 8000; k++) {
      var lt = txt(labels[k]);
      if (!/^size\b/i.test(lt) || lt.length > 30) continue;
      var box = labels[k];
      for (var up = 0; up < 4 && box; up++, box = box.parentElement) {
        var btns = box.querySelectorAll('button,[role=radio],[role=option],label');
        for (var b = 0; b < btns.length; b++) {
          if (txt(btns[b]) === want && visible(btns[b])) return tap(btns[b]);
        }
      }
    }
    if (allowOpen) {
      var openers = [].slice.call(document.querySelectorAll('[role=combobox],button[aria-haspopup],[aria-haspopup=listbox]'));
      for (var q = 0; q < openers.length; q++) {
        var ot = (txt(openers[q]) + ' ' + (openers[q].getAttribute('aria-label') || '')).toLowerCase();
        if (ot.indexOf('size') >= 0 && visible(openers[q])) { openers[q].click(); return 'opened'; }
      }
    }
    return 'none';
  } catch (e) { return 'error:' + e; }
})('$want', $allowOpen)
"""
        }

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
      if (k && /price|currency|title|gtin|upc|sku|site_name/i.test(k)) metas[k] = m.getAttribute('content') || '';
    });
    [].slice.call(document.querySelectorAll('[itemprop=price]')).slice(0,3).forEach(function(e,i){
      metas['itemprop-price-'+i] = e.getAttribute('content') || e.textContent || '';
    });
    function card(a) {
      var el = a, best = '';
      for (var up = 0; up < 6 && el && el.parentElement; up++) {
        el = el.parentElement;
        var hrefs = {}; var as = el.querySelectorAll('a[href]');
        for (var x = 0; x < as.length && x < 12; x++) hrefs[as[x].href.split('#')[0].split('?')[0]] = 1;
        if (Object.keys(hrefs).length > 2) break;
        var t = ((el.innerText || '') + '').trim();
        if (t.length > 600) break;
        best = t;
      }
      return best.slice(0, 600);
    }
    var links = [].slice.call(document.querySelectorAll('a[href]')).slice(0, 900).map(function(a){
      var img = a.querySelector('img');
      var label = ((a.innerText || a.getAttribute('aria-label') || a.title || (img && img.alt) || '') + '').trim().slice(0, 240);
      return [a.href, label, card(a)];
    });
    [].slice.call(document.querySelectorAll('[data-href],[data-url],[data-product-url]')).slice(0, 300).forEach(function(e){
      var h = e.getAttribute('data-href') || e.getAttribute('data-url') || e.getAttribute('data-product-url');
      if (!h) return;
      try { h = new URL(h, location.href).href; } catch (x) { return; }
      links.push([h, ((e.innerText || e.getAttribute('aria-label') || '') + '').trim().slice(0, 240), card(e)]);
    });
    var searchForm = '';
    var inputs = document.querySelectorAll('form input[type=search], form input[name=q], form input[name=query], form input[name=search], form input[name=text], form input[name=keyword], form input[name=k], form input[name=searchTerm], form input[name=Ntt], form input[name=term]');
    for (var si = 0; si < inputs.length && !searchForm; si++) {
      var f = inputs[si].form;
      if (!f || !inputs[si].name || (f.method || 'get').toLowerCase() !== 'get') continue;
      var act = f.action || location.origin + '/search';
      searchForm = act + (act.indexOf('?') >= 0 ? '&' : '?') + encodeURIComponent(inputs[si].name) + '={q}';
    }
    var osl = document.querySelector('link[rel=search][type*=opensearch]');
    var openSearch = osl ? osl.href : '';
    var text = ((document.body && document.body.innerText) || '').slice(0, 120000);
    var sizes = [], seen = {};
    var all = document.querySelectorAll('button,[role=radio],[role=option],option,label,li,a,span,input');
    for (var i = 0; i < all.length && i < 6000; i++) {
      var el = all[i];
      var t = ((el.innerText || el.textContent || el.value || el.getAttribute('aria-label') || '') + '').trim();
      if (t.length > 40) continue;
      var m = t.match(/^size\s*(\d{1,2}|newborn|nb)\b/i);
      if (m && !/^size\s*\d+\s*[-–]\s*\d/i.test(t)) {
        var k = m[1].toLowerCase(); if (k === 'nb') k = 'newborn';
        if (!seen[k]) { seen[k] = 1; sizes.push('Size ' + (k === 'newborn' ? 'Newborn' : k)); }
      }
    }
    var heading = [].slice.call(document.querySelectorAll('h1,[data-testid*=title],[itemprop=name]')).slice(0, 4)
      .map(function(h){ return ((h.innerText || h.textContent || '') + '').trim(); }).filter(function(t){ return t.length > 3 && t.length < 300; }).join(' | ');
    var full = ((document.body && document.body.textContent) || '').replace(/\s+/g, ' ').slice(0, 160000);
    return JSON.stringify({url: location.href, title: document.title, text: text, ld: ld, metas: metas, links: links, sizes: sizes, heading: heading, full: full, searchForm: searchForm, openSearch: openSearch});
  } catch (e) { return JSON.stringify({error: String(e)}); }
})()
"""
    }
}
