package app.kova.browser

import android.app.DownloadManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.Toast
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

class BrowserTab(val act: MainActivity, val incognito: Boolean) {
    companion object { var seq = 1 }

    val id = seq++
    var title = ""
    var url = ""
    var favicon: Bitmap? = null
    var progress = 0
    var loading = false
    var isHome = true
    var desktop = false
    var thumb: Bitmap? = null
    var web: WebView? = null
    val netLog = ArrayList<String>()
    val consoleLog = ArrayList<String>()

    private val store get() = act.store

    fun ensureWeb(): WebView {
        web?.let { return it }
        val w = WebView(act)
        web = w
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                val prof = if (incognito) "kova_incognito" else if (store.accountId != "default") "kova_" + store.accountId else null
                if (prof != null) WebViewCompat.setProfile(w, prof)
            }
        } catch (_: Throwable) {}
        configure(w)
        w.webViewClient = client()
        w.webChromeClient = chrome()
        w.setDownloadListener { u, ua, cd, mime, _ -> onDownload(u, ua, cd, mime) }
        w.setOnLongClickListener { longPress(w) }
        return w
    }

    fun baseUserAgent(): String =
        WebSettings.getDefaultUserAgent(act).replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+ "), "")

    private fun desktopUA() = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        (Regex("Chrome/[\\d.]+").find(baseUserAgent())?.value ?: "Chrome/124.0.0.0") + " Safari/537.36"

    fun configure(w: WebView) {
        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.mediaPlaybackRequiresUserGesture = true
        s.setSupportZoom(true); s.builtInZoomControls = true; s.displayZoomControls = false
        s.useWideViewPort = true; s.loadWithOverviewMode = true
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.userAgentString = if (desktop) desktopUA() else baseUserAgent()
        if (Build.VERSION.SDK_INT >= 26) s.safeBrowsingEnabled = true
        if (incognito) s.cacheMode = WebSettings.LOAD_NO_CACHE
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING))
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, store.bool("forceDark", false))
        } catch (_: Throwable) {}
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, !store.bool("blockThirdParty", true))
    }

    fun load(input: String) {
        val u = act.toUrl(input)
        if (u.isEmpty()) return
        isHome = false; url = u
        ensureWeb().loadUrl(u)
        act.refreshContent()
    }

    fun toggleDesktop() {
        desktop = !desktop
        web?.let { configure(it); it.reload() }
    }

    fun captureThumb() {
        val w = web ?: return
        if (isHome || w.width == 0 || w.height == 0) return
        try {
            val sc = 0.4f
            val b = Bitmap.createBitmap((w.width * sc).toInt(), (w.height * sc).toInt(), Bitmap.Config.RGB_565)
            val c = Canvas(b); c.scale(sc, sc); w.draw(c)
            thumb = b
        } catch (_: Throwable) {}
    }

    fun destroy() {
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.stopLoading(); it.destroy() }
        web = null
    }

    // ---------- injecao de extensoes / filtros ----------
    private fun styleJs(css: String) =
        "var s=document.createElement('style');s.textContent=${JSONObject.quote(css)};(document.head||document.documentElement).appendChild(s);"

    private fun inject(v: WebView, u: String) {
        val sb = StringBuilder()
        if (store.bool("blockAds", true)) sb.append(styleJs(Blocker.COSMETIC))
        if (store.bool("ext_dark", false)) sb.append(styleJs(Blocker.DARK_CSS))
        if (store.bool("ext_cookie", false)) sb.append(styleJs(Blocker.COOKIE_CSS))
        if (store.bool("ext_yt", true)) sb.append(Blocker.YT_JS)
        for (s in store.scriptsFor(u)) sb.append("try{\n").append(s.code).append("\n}catch(e){console.error('[Kova ext]',e)}\n")
        if (sb.isNotEmpty()) v.evaluateJavascript("(function(){$sb})()", null)
    }

    // ---------- clientes do WebView ----------
    private fun client() = object : WebViewClient() {
        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
            val host = r.url.host
            val block = store.bool("blockAds", true) && Blocker.isBlocked(host)
            if (netLog.size > 300) netLog.removeAt(0)
            netLog.add((if (block) "✗ " else "") + r.method + " " + r.url)
            if (block) { Blocker.count++; return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0))) }
            return null
        }

        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
            val s = r.url.scheme ?: return false
            if (s == "http" || s == "https" || s == "about" || s == "data" || s == "blob") return false
            try {
                val i = if (s == "intent") Intent.parseUri(r.url.toString(), Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, r.url)
                i.addCategory(Intent.CATEGORY_BROWSABLE)
                act.startActivity(i)
            } catch (_: Exception) {}
            return true
        }

        override fun onPageStarted(v: WebView, u: String, icon: Bitmap?) {
            url = u; loading = true; favicon = null; isHome = false
            act.onTabChanged(this@BrowserTab)
        }

        override fun onPageFinished(v: WebView, u: String) {
            url = u; loading = false
            if (!incognito) store.addHistory(u, v.title ?: "")
            inject(v, u)
            act.onTabChanged(this@BrowserTab)
        }

        override fun doUpdateVisitedHistory(v: WebView, u: String, isReload: Boolean) { url = u; act.onTabChanged(this@BrowserTab) }

        override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
            if (!r.isForMainFrame) return
            val msg = if (Build.VERSION.SDK_INT >= 23) e.description.toString() else "Erro de rede"
            val html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'><style>" +
                "body{margin:0;min-height:100vh;display:flex;flex-direction:column;align-items:center;justify-content:center;font-family:sans-serif;background:#14121c;color:#ece9f5;text-align:center;padding:24px;box-sizing:border-box}" +
                "h1{font-size:22px}p{color:#9a96ad}a{margin-top:20px;background:#7c4dff;color:#fff;padding:12px 24px;border-radius:24px;text-decoration:none}</style></head>" +
                "<body><h1>Não foi possível abrir a página</h1><p>$msg</p><p style='font-size:12px'>${r.url}</p><a href='${r.url}'>Tentar de novo</a></body></html>"
            v.loadDataWithBaseURL(r.url.toString(), html, "text/html", "utf-8", r.url.toString())
        }
    }

    private fun chrome() = object : WebChromeClient() {
        override fun onProgressChanged(v: WebView, p: Int) { progress = p; act.onTabChanged(this@BrowserTab) }
        override fun onReceivedTitle(v: WebView, t: String?) {
            title = t ?: ""
            if (!incognito) store.updateHistoryTitle(v.url ?: url, title)
            act.onTabChanged(this@BrowserTab)
        }
        override fun onReceivedIcon(v: WebView, icon: Bitmap?) { favicon = icon; act.onTabChanged(this@BrowserTab) }
        override fun onShowCustomView(view: View, cb: WebChromeClient.CustomViewCallback) { act.enterFullscreen(view, cb) }
        override fun onHideCustomView() { act.exitFullscreen() }
        override fun onCreateWindow(v: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            val t = act.newTab(null, incognito)
            t.isHome = false
            (resultMsg.obj as WebView.WebViewTransport).webView = t.ensureWeb()
            resultMsg.sendToTarget()
            act.refreshContent()
            return true
        }
        override fun onCloseWindow(window: WebView) { act.closeTab(this@BrowserTab) }
        override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
        override fun onGeolocationPermissionsShowPrompt(origin: String, cb: GeolocationPermissions.Callback) { cb.invoke(origin, false, false) }
        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
            if (consoleLog.size > 300) consoleLog.removeAt(0)
            consoleLog.add("[${m.messageLevel()}] ${m.message()}  (${m.sourceId()?.substringAfterLast('/')}:${m.lineNumber()})")
            return true
        }
        override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: WebChromeClient.FileChooserParams): Boolean {
            act.fileCb?.onReceiveValue(null)
            act.fileCb = cb
            return try { act.startActivityForResult(p.createIntent(), MainActivity.REQ_FILE); true }
            catch (_: Exception) { act.fileCb = null; false }
        }
    }

    // ---------- downloads / midia ----------
    private fun onDownload(u: String, ua: String?, cd: String?, mime: String?) {
        val lower = u.substringBefore('?').lowercase()
        val media = (mime ?: "").startsWith("video/") || (mime ?: "").startsWith("audio/") ||
            listOf(".mkv", ".avi", ".ts", ".flv", ".wmv", ".mov", ".m3u8", ".flac", ".ac3").any { lower.endsWith(it) }
        if (media && store.bool("externalPlayer", true)) {
            try {
                act.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(u), if (mime.isNullOrEmpty()) "video/*" else mime), "Abrir com…"))
                return
            } catch (_: Exception) {}
        }
        try {
            val name = URLUtil.guessFileName(u, cd, mime)
            val r = DownloadManager.Request(Uri.parse(u))
                .setMimeType(mime)
                .addRequestHeader("User-Agent", ua ?: "")
                .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(u) ?: "")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            (act.getSystemService(DownloadManager::class.java)).enqueue(r)
            Toast.makeText(act, "Baixando $name", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) { Toast.makeText(act, "Falha no download", Toast.LENGTH_SHORT).show() }
    }

    private fun longPress(w: WebView): Boolean {
        val r = w.hitTestResult
        val link = r.extra ?: return false
        return when (r.type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> { act.linkMenu(link, false); true }
            WebView.HitTestResult.IMAGE_TYPE -> { act.linkMenu(link, true); true }
            else -> false
        }
    }
}
