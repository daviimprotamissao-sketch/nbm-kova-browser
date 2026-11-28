package app.kova.browser

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.*
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import java.net.URLEncoder

class MainActivity : Activity() {
    companion object { const val REQ_FILE = 77; const val REQ_SCRIPT = 78; const val REQ_IMPORT = 79; const val REQ_EXPORT = 80 }

    lateinit var store: Store
    lateinit var pal: Palette
    lateinit var root: FrameLayout
    private lateinit var holder: FrameLayout
    private lateinit var bar: LinearLayout
    private lateinit var pill: LinearLayout
    private lateinit var omni: EditText
    private lateinit var lead: IconView
    private lateinit var reloadBtn: IconView
    private lateinit var starBtn: IconView
    private lateinit var tabCount: TextView
    private lateinit var progress: View
    private lateinit var sugg: LinearLayout
    private lateinit var newTabView: NewTabView

    val tabs = ArrayList<BrowserTab>()
    var cur: BrowserTab? = null
    val screens = ArrayList<View>()
    var dtoolsView: View? = null
    private var switcher: View? = null
    private var menuView: View? = null
    private var fsView: View? = null
    private var fsCb: WebChromeClient.CustomViewCallback? = null
    var fileCb: ValueCallback<Array<Uri>>? = null
    private var settingText = false
    private val ui = Handler(Looper.getMainLooper())

    // ====================== ciclo de vida ======================
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(applicationContext)
        Blocker.init(applicationContext)
        computePalette()
        WebView.setWebContentsDebuggingEnabled(store.bool("remoteDebug", false))
        buildUi()
        if (!handleIntent(intent)) newTab(null, false)
    }

    override fun onNewIntent(intent: Intent?) { super.onNewIntent(intent); handleIntent(intent) }

    private fun handleIntent(i: Intent?): Boolean {
        val u = i?.data?.toString() ?: return false
        if (i.action != Intent.ACTION_VIEW) return false
        newTab(u, false)
        return true
    }

    override fun onPause() { super.onPause(); store.flush() }

    fun computePalette() {
        val sysDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        pal = Themes.build(store.str("theme", "system"), store.int("accent", Themes.accents.values.first()), sysDark)
        window.statusBarColor = pal.frame; window.navigationBarColor = pal.frame
        val ic = WindowCompat.getInsetsController(window, window.decorView)
        ic.isAppearanceLightStatusBars = !pal.dark; ic.isAppearanceLightNavigationBars = !pal.dark
    }

    /** Reconstroi a interface (troca de tema/cor) mantendo as abas abertas. */
    fun applyTheme() {
        holder.removeAllViews()
        screens.clear(); switcher = null; menuView = null; dtoolsView = null
        computePalette(); buildUi()
        cur?.let { selectTab(it) }
    }

    // ====================== construcao da UI ======================
    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(pal.bg) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(pal.frame); setPadding(dp(8), dp(6), dp(2), dp(6))
        }
        lead = IconView(this, Ic.SEARCH, pal.muted, 18)
        reloadBtn = IconView(this, Ic.RELOAD, pal.text, 20).apply { background = rippleOval(pal.border); setOnClickListener { reloadOrStop() } }
        starBtn = IconView(this, Ic.STAR, pal.text, 20).apply { background = rippleOval(pal.border); setOnClickListener { toggleBookmark() } }
        omni = EditText(this).apply {
            background = null; setTextColor(pal.text); setHintTextColor(pal.muted); textSize = 15f
            hint = "Pesquise ou digite o endereço"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(0, 0, 0, 0)
            setOnFocusChangeListener { _, f -> onOmniFocus(f) }
            setOnEditorActionListener { _, _, _ -> go(text.toString()); true }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { if (!settingText && hasFocus()) showSuggestions(s.toString()) }
            })
        }
        pill = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = rounded(pal.omni, dpf(24f))
            setPadding(dp(6), 0, dp(2), 0)
        }
        pill.addView(lead, LinearLayout.LayoutParams(dp(32), dp(44)))
        pill.addView(omni, LinearLayout.LayoutParams(0, -1, 1f))
        pill.addView(reloadBtn, LinearLayout.LayoutParams(dp(38), dp(44)))
        pill.addView(starBtn, LinearLayout.LayoutParams(dp(38), dp(44)))
        bar.addView(pill, LinearLayout.LayoutParams(0, dp(44), 1f))

        tabCount = TextView(this).apply {
            gravity = Gravity.CENTER; textSize = 12f; setTextColor(pal.text); typeface = Typeface.DEFAULT_BOLD
            background = rounded(Color.TRANSPARENT, dpf(6f), pal.text, dp(2))
        }
        val tabBtn = FrameLayout(this).apply {
            background = rippleOval(pal.border); setOnClickListener { showTabSwitcher() }
            addView(tabCount, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        }
        bar.addView(tabBtn, LinearLayout.LayoutParams(dp(42), dp(44)))
        val menuBtn = IconView(this, Ic.MORE, pal.text).apply { background = rippleOval(pal.border); setOnClickListener { showMenu() } }
        bar.addView(menuBtn, LinearLayout.LayoutParams(dp(42), dp(44)))

        progress = View(this).apply { setBackgroundColor(pal.accent); pivotX = 0f; scaleX = 0f; visibility = View.INVISIBLE }
        holder = FrameLayout(this)
        sugg = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE; elevation = dpf(8f)
            background = rounded(pal.surface, 0f)
        }
        val page = FrameLayout(this)
        page.addView(holder, FrameLayout.LayoutParams(-1, -1))
        page.addView(sugg, FrameLayout.LayoutParams(-1, -2))
        newTabView = NewTabView(this)

        col.addView(bar, LinearLayout.LayoutParams(-1, -2))
        col.addView(progress, LinearLayout.LayoutParams(-1, dp(3)))
        col.addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
    }

    // ====================== omnibox ======================
    private val imm get() = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    fun hideKeyboard() { imm.hideSoftInputFromWindow(omni.windowToken, 0) }
    fun focusOmnibox() { omni.requestFocus(); imm.showSoftInput(omni, 0) }

    private fun onOmniFocus(f: Boolean) {
        if (f) {
            settingText = true
            omni.setText(if (cur?.isHome == false) cur?.url ?: "" else "")
            settingText = false
            omni.selectAll()
            pill.background = rounded(pal.surface, dpf(24f), pal.accent, dp(2))
            showSuggestions("")
        } else {
            sugg.visibility = View.GONE
            pill.background = rounded(pal.omni, dpf(24f))
            updateUI()
        }
    }

    private fun showSuggestions(q: String) {
        sugg.removeAllViews()
        fun row(icon: String, text: String, sub: String?, target: String) {
            val r = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10))
                background = rippleRect(pal.border)
                setOnClickListener { go(target) }
            }
            r.addView(IconView(this, icon, pal.muted, 20), LinearLayout.LayoutParams(dp(28), dp(28)))
            val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
            t.addView(TextView(this).apply { this.text = text; setTextColor(pal.text); textSize = 15f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            if (sub != null) t.addView(TextView(this).apply { this.text = sub; setTextColor(pal.accent); textSize = 12f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            sugg.addView(r, LinearLayout.LayoutParams(-1, -2))
        }
        if (q.isNotBlank()) row(Ic.SEARCH, q, null, q)
        for (m in store.suggest(q)) row(if (store.isMarked(m.url)) Ic.STAR_FILL else Ic.HISTORY, m.title.ifEmpty { m.url }, m.url.removePrefix("https://").removePrefix("http://"), m.url)
        sugg.visibility = if (sugg.childCount > 0) View.VISIBLE else View.GONE
        if (sugg.visibility == View.VISIBLE) { sugg.translationY = -dpf(12f); sugg.alpha = 0f; sugg.animate().translationY(0f).alpha(1f).setDuration(160).start() }
    }

    fun engineUrl(): String = when (store.str("engine", "duckduckgo")) {
        "brave" -> "https://search.brave.com/search?q="
        "startpage" -> "https://www.startpage.com/do/search?q="
        "google" -> "https://www.google.com/search?q="
        "bing" -> "https://www.bing.com/search?q="
        else -> "https://duckduckgo.com/?q="
    }

    fun toUrl(s: String): String {
        val t = s.trim()
        return when {
            t.isEmpty() -> ""
            Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*").matches(t) -> t
            Regex("^(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?(/.*)?$").matches(t) -> "http://$t"
            Regex("^[^\\s/]+\\.[a-zA-Z]{2,}(:\\d+)?(/\\S*)?$").matches(t) -> "https://$t"
            else -> engineUrl() + URLEncoder.encode(t, "UTF-8")
        }
    }

    fun go(input: String) {
        hideKeyboard(); omni.clearFocus()
        cur?.load(input)
    }
    fun openInCurrent(url: String) = go(url)

    private fun reloadOrStop() {
        val t = cur ?: return
        if (t.isHome) return
        if (t.loading) t.web?.stopLoading() else t.web?.reload()
    }

    private fun toggleBookmark() {
        val t = cur ?: return
        if (t.isHome || !t.url.startsWith("http")) { toast("Abra uma página para favoritar"); return }
        val on = store.toggleMark(t.url, t.title)
        toast(if (on) "Adicionado aos favoritos" else "Removido dos favoritos")
        starBtn.animate().scaleX(1.4f).scaleY(1.4f).setDuration(120).withEndAction { starBtn.animate().scaleX(1f).scaleY(1f).setDuration(160).start() }.start()
        updateUI()
    }

    fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ====================== estado da barra ======================
    fun onTabChanged(t: BrowserTab) { if (t === cur) updateUI() }

    fun updateUI() {
        val t = cur ?: return
        if (!omni.hasFocus()) {
            settingText = true
            omni.setText(if (t.isHome) "" else (try { Uri.parse(t.url).host?.removePrefix("www.") } catch (_: Exception) { null }) ?: t.url)
            settingText = false
        }
        val https = t.url.startsWith("https")
        lead.setIcon(if (t.isHome) Ic.SEARCH else if (https) Ic.LOCK else Ic.INFO)
        lead.setTint(if (!t.isHome && !https) 0xFFE5484D.toInt() else pal.muted)
        reloadBtn.setIcon(if (t.loading) Ic.CLOSE else Ic.RELOAD)
        val marked = store.isMarked(t.url)
        starBtn.setIcon(if (marked) Ic.STAR_FILL else Ic.STAR); starBtn.setTint(if (marked) pal.accent else pal.text)
        tabCount.text = tabs.size.toString()
        bar.setBackgroundColor(if (t.incognito) ColorUtils.blendARGB(pal.frame, pal.accent, 0.22f) else pal.frame)
        omni.hint = if (t.incognito) "Pesquisa anônima" else "Pesquise ou digite o endereço"
        updateLoadingProgress(if (t.isHome) 0 else if (t.loading) t.progress else 100)
        if (t.incognito) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun updateLoadingProgress(p: Int) {
        if (p in 1..99) {
            progress.animate().cancel(); progress.alpha = 1f; progress.visibility = View.VISIBLE
            progress.animate().scaleX(p / 100f).setDuration(180).start()
        } else if (p >= 100 && progress.visibility == View.VISIBLE) {
            progress.animate().scaleX(1f).setDuration(120).withEndAction {
                progress.animate().alpha(0f).setDuration(220).withEndAction { progress.visibility = View.INVISIBLE; progress.scaleX = 0f }.start()
            }.start()
        } else if (p == 0) { progress.visibility = View.INVISIBLE; progress.scaleX = 0f }
    }

    // ====================== abas ======================
    fun newTab(url: String?, incognito: Boolean, select: Boolean = true): BrowserTab {
        val t = BrowserTab(this, incognito)
        tabs.add(t)
        if (select) selectTab(t)
        if (!url.isNullOrEmpty()) t.load(url)
        updateUI()
        return t
    }

    fun selectTab(t: BrowserTab) {
        if (cur !== t) cur?.captureThumb()
        cur = t
        holder.removeAllViews()
        if (t.isHome) newTabView.bind(t.incognito)
        holder.addView(if (t.isHome) newTabView else t.ensureWeb(), FrameLayout.LayoutParams(-1, -1))
        holder.alpha = 0f; holder.animate().alpha(1f).setDuration(160).start()
        updateUI()
    }

    fun refreshContent() {
        val t = cur ?: return
        val v: View = if (t.isHome) newTabView else t.ensureWeb()
        if (holder.childCount != 1 || holder.getChildAt(0) !== v) {
            holder.removeAllViews()
            (v.parent as? ViewGroup)?.removeView(v)
            holder.addView(v, FrameLayout.LayoutParams(-1, -1))
        }
        updateUI()
    }

    fun closeTab(t: BrowserTab) {
        val i = tabs.indexOf(t)
        if (i < 0) return
        tabs.remove(t); t.destroy()
        if (tabs.isEmpty()) newTab(null, false)
        else if (cur === t) selectTab(tabs[minOf(i, tabs.size - 1)])
        if (t.incognito && tabs.none { it.incognito }) endIncognito()
        updateUI()
    }

    private fun endIncognito() {
        ui.postDelayed({
            try { if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) ProfileStore.getInstance().deleteProfile("kova_incognito") } catch (_: Throwable) {}
        }, 800)
    }

    // ====================== seletor de abas ======================
    private fun showTabSwitcher() {
        if (switcher != null) return
        hideKeyboard(); cur?.captureThumb()
        var incog = cur?.incognito ?: false
        val sw = FrameLayout(this).apply { setBackgroundColor(pal.bg); alpha = 0f; isClickable = true }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val seg = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(dp(12), dp(10), dp(12), dp(10)); setBackgroundColor(pal.frame) }
        val scroll = ScrollView(this)
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(10), dp(10), dp(100)) }
        scroll.addView(grid)
        col.addView(seg, LinearLayout.LayoutParams(-1, -2)); col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        sw.addView(col, FrameLayout.LayoutParams(-1, -1))

        lateinit var rebuild: () -> Unit
        fun card(t: BrowserTab): View {
            val sel = t === cur
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(pal.surface, dpf(14f), if (sel) pal.accent else pal.border, dp(if (sel) 2 else 1))
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND; clipToOutline = true
                setOnClickListener { dismissSwitcher(t) }
            }
            val hd = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(4), dp(2), dp(4)) }
            val fav = ImageView(this).apply { if (t.favicon != null) setImageBitmap(t.favicon) else setImageDrawable(circle(pal.accent)) }
            hd.addView(fav, LinearLayout.LayoutParams(dp(16), dp(16)))
            hd.addView(TextView(this).apply {
                text = if (t.isHome) "Nova guia" else t.title.ifEmpty { t.url }; setTextColor(pal.text); textSize = 13f; maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(8), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            hd.addView(IconView(this, Ic.CLOSE, pal.muted, 18).apply {
                background = rippleOval(pal.border)
                setOnClickListener { c.animate().alpha(0f).scaleX(.8f).scaleY(.8f).setDuration(180).withEndAction { closeTab(t); rebuild() }.start() }
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            c.addView(hd, LinearLayout.LayoutParams(-1, -2))
            val th = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                if (t.isHome) { setBackgroundColor(0xFF0B0518.toInt()); setImageResource(R.drawable.kova_logo) }
                else if (t.thumb != null) setImageBitmap(t.thumb) else setBackgroundColor(pal.omni)
            }
            c.addView(th, LinearLayout.LayoutParams(-1, dp(170)))
            return c
        }
        rebuild = {
            seg.removeAllViews()
            fun chip(label: String, on: Boolean, action: () -> Unit) = TextView(this).apply {
                text = label; textSize = 14f; gravity = Gravity.CENTER; setPadding(dp(22), dp(8), dp(22), dp(8))
                setTextColor(if (on) Color.WHITE else pal.text)
                background = if (on) rounded(pal.accent, dpf(20f)) else null
                setOnClickListener { action() }
            }
            seg.addView(chip("Guias ${tabs.count { !it.incognito }}", !incog) { incog = false; rebuild() })
            seg.addView(chip("Anônimas ${tabs.count { it.incognito }}", incog) { incog = true; rebuild() })
            grid.removeAllViews()
            val list = tabs.filter { it.incognito == incog }
            if (list.isEmpty()) grid.addView(TextView(this).apply { text = "Nenhuma guia aqui"; setTextColor(pal.muted); gravity = Gravity.CENTER; setPadding(0, dp(80), 0, 0) })
            list.chunked(2).forEachIndexed { ri, pair ->
                val row = LinearLayout(this).apply { weightSum = 2f }
                for (t in pair) {
                    val cv = card(t)
                    cv.alpha = 0f; cv.translationY = dpf(20f)
                    row.addView(cv, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
                    cv.animate().alpha(1f).translationY(0f).setStartDelay(ri * 50L).setDuration(220).start()
                }
                if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                grid.addView(row, LinearLayout.LayoutParams(-1, -2))
            }
        }
        rebuild()
        val fab = FrameLayout(this).apply {
            background = circle(pal.accent); elevation = dpf(8f)
            setOnClickListener { val n = newTab(null, incog, false); dismissSwitcher(n) }
            addView(IconView(this@MainActivity, Ic.PLUS, Color.WHITE, 26), FrameLayout.LayoutParams(-1, -1))
        }
        sw.addView(fab, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(28) })
        root.addView(sw, FrameLayout.LayoutParams(-1, -1))
        sw.animate().alpha(1f).setDuration(200).start()
        fab.scaleX = 0f; fab.scaleY = 0f; fab.animate().scaleX(1f).scaleY(1f).setDuration(300).setStartDelay(120).setInterpolator(OvershootInterpolator()).start()
        switcher = sw
    }

    private fun dismissSwitcher(select: BrowserTab?) {
        val sw = switcher ?: return
        switcher = null
        sw.animate().alpha(0f).setDuration(160).withEndAction { root.removeView(sw) }.start()
        if (select != null) selectTab(select)
    }

    // ====================== menu (3 pontinhos) ======================
    private fun showMenu() {
        if (menuView != null) return
        hideKeyboard()
        val t = cur ?: return
        val scrim = FrameLayout(this).apply { isClickable = true; setOnClickListener { closeMenu() } }
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = rounded(pal.surface, dpf(18f), pal.border, dp(1)); elevation = dpf(16f); setPadding(0, dp(6), 0, dp(6)) }
        val sv = ScrollView(this).apply { isClickable = true; addView(card) }

        val top = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(dp(6), dp(2), dp(6), dp(6)) }
        fun icon(i: String, tint: Int, enabled: Boolean, a: () -> Unit) = IconView(this, i, if (enabled) tint else pal.border, 22).apply {
            background = rippleOval(pal.border); if (enabled) setOnClickListener { closeMenu(); a() }
        }
        top.addView(icon(Ic.FORWARD, pal.text, t.web?.canGoForward() == true) { t.web?.goForward() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        top.addView(icon(if (store.isMarked(t.url)) Ic.STAR_FILL else Ic.STAR, if (store.isMarked(t.url)) pal.accent else pal.text, !t.isHome) { toggleBookmark() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        top.addView(icon(Ic.RELOAD, pal.text, !t.isHome) { t.web?.reload() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        top.addView(icon(Ic.SHARE, pal.text, !t.isHome) { shareUrl(t.url) }, LinearLayout.LayoutParams(0, dp(44), 1f))
        card.addView(top, LinearLayout.LayoutParams(-1, -2))

        fun item(i: String, label: String, tint: Int = pal.muted, a: () -> Unit) {
            val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), 0, dp(16), 0); background = rippleRect(pal.border); setOnClickListener { closeMenu(); a() } }
            r.addView(IconView(this, i, tint, 20), LinearLayout.LayoutParams(dp(28), dp(28)))
            r.addView(TextView(this).apply { text = label; setTextColor(pal.text); textSize = 15f; setPadding(dp(14), 0, 0, 0) })
            card.addView(r, LinearLayout.LayoutParams(-1, dp(46)))
        }
        fun divider() = card.addView(View(this).apply { setBackgroundColor(pal.border) }, LinearLayout.LayoutParams(-1, dp(1)).apply { setMargins(dp(12), dp(4), dp(12), dp(4)) })

        item(Ic.PLUS, "Nova guia") { newTab(null, false); focusOmniLater() }
        item(Ic.EYE_OFF, "Nova guia anônima") { newTab(null, true); focusOmniLater() }
        divider()
        item(Ic.STAR_FILL, "Favoritos") { showBookmarks() }
        item(Ic.HISTORY, "Histórico") { showHistory() }
        item(Ic.DOWNLOAD, "Downloads") { try { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) } catch (_: Exception) {} }
        item(Ic.PUZZLE, "Extensões") { showExtensions() }
        divider()
        item(Ic.DESKTOP, if (t.desktop) "Site para celular" else "Site para computador") { if (!t.isHome) t.toggleDesktop() }
        item(Ic.CODE, "DTools") { showDTools() }
        item(Ic.PERSON, "Conta: ${store.currentAccount().name}") { showAccounts() }
        item(Ic.GEAR, "Configurações") { showSettings() }

        scrim.addView(sv, FrameLayout.LayoutParams(dp(272), -2, Gravity.TOP or Gravity.END).apply { topMargin = dp(8); rightMargin = dp(8) })
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        sv.post {
            val max = (resources.displayMetrics.heightPixels * 0.82f).toInt()
            if (sv.height > max) { sv.layoutParams.height = max; sv.requestLayout() }
        }
        sv.pivotX = dpf(272f); sv.pivotY = 0f; sv.scaleX = .8f; sv.scaleY = .8f; sv.alpha = 0f
        sv.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).setInterpolator(OvershootInterpolator(1.1f)).start()
        menuView = scrim
    }

    private fun focusOmniLater() { ui.postDelayed({ focusOmnibox() }, 250) }

    private fun closeMenu() {
        val m = menuView ?: return
        menuView = null
        m.animate().alpha(0f).setDuration(120).withEndAction { root.removeView(m) }.start()
    }

    fun shareUrl(u: String) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, u), "Compartilhar"))
    }

    fun linkMenu(link: String, image: Boolean) {
        val inc = cur?.incognito ?: false
        val opts = ArrayList<Pair<String, () -> Unit>>()
        opts.add((if (image) "Abrir imagem em nova guia" else "Abrir em nova guia") to { newTab(link, inc); Unit })
        if (!inc) opts.add("Abrir em guia anônima" to { newTab(link, true); Unit })
        opts.add("Copiar endereço" to { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("url", link)); toast("Copiado") })
        opts.add("Compartilhar" to { shareUrl(link) })
        if (image) opts.add("Baixar imagem" to {
            try { (getSystemService(DownloadManager::class.java)).enqueue(DownloadManager.Request(Uri.parse(link)).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED).setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, android.webkit.URLUtil.guessFileName(link, null, null))); toast("Baixando…") } catch (_: Exception) { toast("Falha no download") }
        })
        AlertDialog.Builder(this).setTitle(link.take(60)).setItems(opts.map { it.first }.toTypedArray()) { _, i -> opts[i].second() }.show()
    }

    // ====================== video em tela cheia ======================
    fun enterFullscreen(v: View, cb: WebChromeClient.CustomViewCallback) {
        if (fsView != null) { cb.onCustomViewHidden(); return }
        fsView = v; fsCb = cb
        v.setBackgroundColor(Color.BLACK)
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.hide(WindowInsetsCompat.Type.systemBars())
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    fun exitFullscreen() {
        val v = fsView ?: return
        root.removeView(v); fsView = null
        fsCb?.onCustomViewHidden(); fsCb = null
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }

    // ====================== resultados de atividades / back ======================
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        when (req) {
            REQ_FILE -> { fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data)); fileCb = null }
            REQ_SCRIPT -> if (res == RESULT_OK && data?.data != null) readUri(data.data!!)?.let { store.addScript(it); toast("Extensão instalada"); reopenExtensions() }
            REQ_IMPORT -> if (res == RESULT_OK && data?.data != null) toast(if (readUri(data.data!!)?.let { store.importJson(it) } == true) "Perfil importado" else "Arquivo inválido")
            REQ_EXPORT -> if (res == RESULT_OK && data?.data != null) try { contentResolver.openOutputStream(data.data!!)?.use { it.write(store.exportJson().toByteArray()) }; toast("Perfil exportado") } catch (_: Exception) { toast("Falha ao exportar") }
        }
    }

    private fun readUri(u: Uri): String? = try { contentResolver.openInputStream(u)?.bufferedReader()?.readText() } catch (_: Exception) { null }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            fsView != null -> exitFullscreen()
            dtoolsView != null -> closeDTools()
            menuView != null -> closeMenu()
            screens.isNotEmpty() -> popScreen()
            switcher != null -> dismissSwitcher(null)
            omni.hasFocus() -> omni.clearFocus()
            cur?.web?.canGoBack() == true -> cur?.web?.goBack()
            tabs.size > 1 -> cur?.let { closeTab(it) }
            else -> finish()
        }
    }

    override fun onDestroy() { tabs.forEach { it.destroy() }; super.onDestroy() }
}
