package app.kova.browser

import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaCodecList
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.*
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL

// ====================== infraestrutura de telas ======================
fun MainActivity.pushScreen(title: String, build: (LinearLayout) -> Unit): View {
    val s = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(pal.bg); isClickable = true }
    val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(pal.frame); setPadding(dp(4), dp(6), dp(12), dp(6)) }
    top.addView(IconView(this, Ic.BACK, pal.text).apply { background = rippleOval(pal.border); setOnClickListener { popScreen() } }, LinearLayout.LayoutParams(dp(44), dp(44)))
    top.addView(TextView(this).apply { text = title; textSize = 19f; setTextColor(pal.text); typeface = Typeface.DEFAULT_BOLD; setPadding(dp(8), 0, 0, 0) })
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(28)) }
    s.addView(top, LinearLayout.LayoutParams(-1, -2))
    s.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
    build(body)
    root.addView(s, FrameLayout.LayoutParams(-1, -1))
    screens.add(s)
    s.translationX = resources.displayMetrics.widthPixels.toFloat()
    s.animate().translationX(0f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
    return s
}

fun MainActivity.popScreen() {
    val s = screens.removeLastOrNull() ?: return
    hideKeyboard()
    s.animate().translationX(resources.displayMetrics.widthPixels.toFloat()).setDuration(200).withEndAction { root.removeView(s) }.start()
}

fun MainActivity.closeScreens() { while (screens.isNotEmpty()) { root.removeView(screens.removeAt(screens.size - 1)) } }

private fun MainActivity.cardBg() = android.graphics.drawable.RippleDrawable(
    ColorStateList.valueOf(pal.border), rounded(pal.surface, dpf(14f)), rounded(Color.WHITE, dpf(14f)))

fun MainActivity.sec(body: LinearLayout, text: String) {
    body.addView(TextView(this).apply { this.text = text.uppercase(); textSize = 12f; setTextColor(pal.muted); letterSpacing = 0.08f; setPadding(dp(6), dp(20), 0, dp(6)) })
}

fun MainActivity.row(body: LinearLayout, title: String, sub: String? = null, icon: String? = null, onClick: (() -> Unit)? = null, onLong: (() -> Unit)? = null, trailing: View? = null): LinearLayout {
    val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(12), dp(10), dp(12)); background = cardBg() }
    if (icon != null) r.addView(IconView(this, icon, pal.accent, 22), LinearLayout.LayoutParams(dp(32), dp(32)).apply { rightMargin = dp(10) })
    val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    t.addView(TextView(this).apply { text = title; textSize = 15f; setTextColor(pal.text); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
    if (!sub.isNullOrEmpty()) t.addView(TextView(this).apply { text = sub; textSize = 12.5f; setTextColor(pal.muted); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
    r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
    if (trailing != null) r.addView(trailing)
    if (onClick != null) r.setOnClickListener { onClick() }
    if (onLong != null) r.setOnLongClickListener { onLong(); true }
    body.addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
    return r
}

fun MainActivity.switchView(checked: Boolean, onChange: (Boolean) -> Unit): Switch = Switch(this).apply {
    isChecked = checked
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    thumbTintList = ColorStateList(states, intArrayOf(pal.accent, pal.muted))
    trackTintList = ColorStateList(states, intArrayOf((pal.accent and 0x00FFFFFF) or 0x66000000, pal.border))
    setOnCheckedChangeListener { _, v -> onChange(v) }
}

fun MainActivity.toggleRow(body: LinearLayout, title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val sw = switchView(checked, onChange)
    val r = row(body, title, sub, trailing = sw)
    r.setOnClickListener { sw.toggle() }
}

fun MainActivity.button(text: String, accent: Boolean = true, onClick: () -> Unit) = TextView(this).apply {
    this.text = text; textSize = 14f; gravity = Gravity.CENTER; setPadding(dp(18), dp(10), dp(18), dp(10))
    setTextColor(if (accent) Color.WHITE else pal.text)
    background = rounded(if (accent) pal.accent else pal.omni, dpf(20f))
    setOnClickListener { onClick() }
}

fun MainActivity.pick(title: String, options: List<String>, onPick: (Int) -> Unit) {
    AlertDialog.Builder(this).setTitle(title).setItems(options.toTypedArray()) { _, i -> onPick(i) }.show()
}

fun MainActivity.askText(title: String, hint: String, multiline: Boolean = false, ok: (String) -> Unit) {
    val et = EditText(this).apply {
        this.hint = hint
        inputType = if (multiline) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        if (multiline) { minLines = 8; gravity = Gravity.TOP; typeface = Typeface.MONOSPACE; textSize = 12f }
    }
    val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(et) }
    AlertDialog.Builder(this).setTitle(title).setView(box).setPositiveButton("OK") { _, _ -> ok(et.text.toString()) }.setNegativeButton("Cancelar", null).show()
}

// ====================== configuracoes ======================
fun MainActivity.showSettings() {
    pushScreen("Configurações") { body ->
        val acc = store.currentAccount()
        sec(body, "Conta")
        row(body, acc.name, "Contas, perfis e transferência de dados", Ic.PERSON, { showAccounts() })

        sec(body, "Aparência")
        row(body, "Tema", Themes.modes[store.str("theme", "system")], Ic.PALETTE, {
            pick("Tema", Themes.modes.values.toList()) { i -> store.put("theme", Themes.modes.keys.toList()[i]); applyTheme(); showSettings() }
        })
        val curAccent = store.int("accent", Themes.accents.values.first())
        row(body, "Cor de destaque", Themes.accents.entries.firstOrNull { it.value == curAccent }?.key ?: "Personalizada", Ic.PALETTE, {
            pick("Cor de destaque", Themes.accents.keys.toList()) { i -> store.put("accent", Themes.accents.values.toList()[i]); applyTheme(); showSettings() }
        })
        toggleRow(body, "Escurecer sites", "Aplica modo escuro automático nas páginas", store.bool("forceDark", false)) { store.put("forceDark", it); toast("Vale para novas guias") }

        sec(body, "Pesquisa")
        val names = listOf("DuckDuckGo" to "duckduckgo", "Brave Search" to "brave", "Startpage" to "startpage", "Google" to "google", "Bing" to "bing")
        row(body, "Mecanismo de busca", names.first { it.second == store.str("engine", "duckduckgo") }.first, Ic.SEARCH, {
            pick("Mecanismo de busca", names.map { it.first }) { i -> store.put("engine", names[i].second); closeScreens(); showSettings() }
        })

        sec(body, "Privacidade e segurança")
        toggleRow(body, "Bloqueador de anúncios", "Ligado por padrão (lista StevenBlack + filtros visuais)", store.bool("blockAds", true)) { store.put("blockAds", it) }
        toggleRow(body, "Bloquear cookies de terceiros", null, store.bool("blockThirdParty", true)) { store.put("blockThirdParty", it); toast("Vale para novas guias") }
        row(body, "Limpar dados de navegação", "Histórico, cookies e cache", Ic.TRASH, { clearDataDialog() })

        sec(body, "Vídeo")
        row(body, "Codecs", "Formatos que este aparelho reproduz", Ic.VIDEO, { showCodecs() })
        toggleRow(body, "Abrir vídeos MKV/AVI/TS em player externo", "Para formatos que o navegador não toca", store.bool("externalPlayer", true)) { store.put("externalPlayer", it) }

        sec(body, "Extras")
        row(body, "Extensões", "Scripts de usuário e recursos prontos", Ic.PUZZLE, { showExtensions() })
        row(body, "Kova 0.2.0", "Navegador focado em privacidade", Ic.INFO)
    }
}

fun MainActivity.clearDataDialog() {
    val checked = booleanArrayOf(true, true, true)
    AlertDialog.Builder(this).setTitle("Limpar dados")
        .setMultiChoiceItems(arrayOf("Histórico", "Cookies e dados de sites", "Cache"), checked) { _, i, c -> checked[i] = c }
        .setPositiveButton("Limpar") { _, _ ->
            if (checked[0]) store.clearHistory()
            if (checked[1]) { CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData() }
            if (checked[2]) tabs.forEach { it.web?.clearCache(true) }
            toast("Dados limpos")
        }.setNegativeButton("Cancelar", null).show()
}

fun MainActivity.showCodecs() {
    pushScreen("Vídeo e codecs") { body ->
        val dec = try { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter { !it.isEncoder } } catch (_: Throwable) { emptyList() }
        fun has(m: String) = dec.any { c -> c.supportedTypes.any { it.equals(m, true) } }
        val list = listOf(
            "H.264 (AVC)" to "video/avc", "H.265 (HEVC)" to "video/hevc", "VP8" to "video/x-vnd.on2.vp8", "VP9" to "video/x-vnd.on2.vp9",
            "AV1" to "video/av01", "Dolby Vision" to "video/dolby-vision", "AAC" to "audio/mp4a-latm", "MP3" to "audio/mpeg",
            "Opus" to "audio/opus", "Vorbis" to "audio/vorbis", "FLAC" to "audio/flac", "Dolby Digital (AC-3)" to "audio/ac3", "Dolby Digital Plus" to "audio/eac3",
        )
        for ((n, m) in list) {
            val ok = has(m)
            row(body, n, null, trailing = TextView(this).apply { text = if (ok) "✓ suportado" else "✗ indisponível"; setTextColor(if (ok) 0xFF2E9E5B.toInt() else 0xFFE5484D.toInt()); textSize = 13f })
        }
        body.addView(TextView(this).apply {
            text = "O Kova usa os decodificadores do seu aparelho (MediaCodec), então a lista depende do hardware. Links de vídeo em formatos que o navegador não toca (MKV, AVI, TS…) abrem no player externo."
            setTextColor(pal.muted); textSize = 13f; setPadding(dp(6), dp(14), dp(6), 0)
        })
    }
}

// ====================== favoritos e historico ======================
fun MainActivity.showBookmarks() {
    pushScreen("Favoritos") { body ->
        fun draw() {
            body.removeAllViews()
            if (store.bookmarks.isEmpty()) body.addView(TextView(this).apply { text = "Nenhum favorito ainda.\nToque na estrela da barra de endereço."; setTextColor(pal.muted); gravity = Gravity.CENTER; setPadding(0, dp(60), 0, 0) })
            for (b in store.bookmarks.toList()) row(body, b.title, b.url, Ic.STAR_FILL, { closeScreens(); go(b.url) }, {
                AlertDialog.Builder(this).setMessage("Remover \"${b.title}\"?").setPositiveButton("Remover") { _, _ -> store.removeMark(b.url); draw() }.setNegativeButton("Cancelar", null).show()
            })
        }
        draw()
    }
}

fun MainActivity.showHistory() {
    pushScreen("Histórico") { body ->
        var query = ""
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun draw() {
            list.removeAllViews()
            val items = store.history.filter { query.isEmpty() || (it.url + " " + it.title).lowercase().contains(query) }.take(300)
            if (items.isEmpty()) list.addView(TextView(this).apply { text = "Nada por aqui."; setTextColor(pal.muted); gravity = Gravity.CENTER; setPadding(0, dp(50), 0, 0) })
            val fmt = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR"))
            for (h in items) row(list, h.title, fmt.format(java.util.Date(h.ts)) + " · " + h.url.removePrefix("https://").removePrefix("http://"), Ic.HISTORY, { closeScreens(); go(h.url) }, { store.removeHistory(h); draw() })
        }
        val search = EditText(this).apply {
            hint = "Pesquisar no histórico"; setTextColor(pal.text); setHintTextColor(pal.muted); background = rounded(pal.omni, dpf(22f)); setPadding(dp(18), 0, dp(18), 0)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { query = s.toString().lowercase(); draw() }
            })
        }
        body.addView(search, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(4); bottomMargin = dp(10) })
        body.addView(button("Limpar histórico", false) { store.clearHistory(); draw() })
        body.addView(list)
        draw()
    }
}

// ====================== extensoes ======================
fun MainActivity.reopenExtensions() { if (screens.isNotEmpty()) closeScreens(); showExtensions() }

fun MainActivity.showExtensions() {
    pushScreen("Extensões") { body ->
        sec(body, "Prontas para usar")
        toggleRow(body, "Escurecer páginas", "Inverte cores de sites claros", store.bool("ext_dark", false)) { store.put("ext_dark", it) }
        toggleRow(body, "Esconder avisos de cookies", "Remove banners de consentimento", store.bool("ext_cookie", false)) { store.put("ext_cookie", it) }
        toggleRow(body, "YouTube sem anúncios visuais", "Pula e esconde anúncios no player", store.bool("ext_yt", true)) { store.put("ext_yt", it) }

        sec(body, "Scripts de usuário (.user.js)")
        for (s in store.scripts.toList()) {
            row(body, s.name, s.matches.joinToString(", ").take(80), Ic.PUZZLE, null, {
                AlertDialog.Builder(this).setMessage("Remover \"${s.name}\"?").setPositiveButton("Remover") { _, _ -> store.removeScript(s); reopenExtensions() }.setNegativeButton("Cancelar", null).show()
            }, switchView(s.enabled) { store.toggleScript(s, it) })
        }
        if (store.scripts.isEmpty()) body.addView(TextView(this).apply { text = "Nenhum script instalado."; setTextColor(pal.muted); setPadding(dp(6), 0, 0, dp(6)) })

        sec(body, "Instalar")
        val bar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        bar.addView(button("Por link (.user.js)") {
            askText("Link do script", "https://…/script.user.js") { u ->
                Thread {
                    try {
                        val c = URL(u).openConnection() as HttpURLConnection
                        val code = c.inputStream.bufferedReader().readText()
                        runOnUiThread { store.addScript(code); toast("Extensão instalada"); reopenExtensions() }
                    } catch (_: Exception) { runOnUiThread { toast("Não consegui baixar o script") } }
                }.start()
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        bar.addView(button("Colar código", false) { askText("Colar script", "// ==UserScript==\n// @name …", true) { store.addScript(it); reopenExtensions() } }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        bar.addView(button("Escolher arquivo", false) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), MainActivity.REQ_SCRIPT)
        })
        body.addView(bar)
        body.addView(TextView(this).apply {
            text = "No Android as extensões são scripts de usuário (formato Tampermonkey/Greasemonkey, com @name e @match). Extensões Chrome (.crx) funcionam na versão de PC."
            setTextColor(pal.muted); textSize = 13f; setPadding(dp(6), dp(14), dp(6), 0)
        })
    }
}

// ====================== contas ======================
fun MainActivity.showAccounts() {
    pushScreen("Contas") { body ->
        val cur = store.currentAccount()
        fun draw() {
            body.removeAllViews()
            sec(body, "Contas deste aparelho")
            for (a in store.accounts()) {
                val av = TextView(this).apply {
                    text = a.name.first().uppercase(); gravity = Gravity.CENTER; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
                    background = circle(a.color)
                }
                val r = row(body, a.name, if (a.id == cur.id) "Conta ativa" else "Toque para trocar", null, {
                    if (a.id != cur.id) { store.switchTo(a.id); recreate() }
                }, {
                    if (a.id != "default") AlertDialog.Builder(this).setMessage("Remover \"${a.name}\" e todos os dados dela?")
                        .setPositiveButton("Remover") { _, _ -> val was = a.id == cur.id; store.removeAccount(a.id); if (was) recreate() else draw() }
                        .setNegativeButton("Cancelar", null).show()
                })
                r.addView(av, 0, LinearLayout.LayoutParams(dp(36), dp(36)).apply { rightMargin = dp(12) })
            }
            body.addView(button("＋ Adicionar conta") {
                askText("Nome da conta", "Ex.: Trabalho") { n ->
                    if (n.isNotBlank()) pick("Cor da conta", Themes.accents.keys.toList()) { i -> store.addAccount(n.trim(), Themes.accents.values.toList()[i]); draw() }
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            sec(body, "Mover dados entre dispositivos")
            row(body, "Exportar perfil", "Favoritos e preferências em .json (igual ao Kova de PC)", Ic.SHARE, {
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "kova-perfil.json"), MainActivity.REQ_EXPORT)
            })
            row(body, "Importar perfil", "Traga favoritos do Kova de PC", Ic.DOWNLOAD, {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), MainActivity.REQ_IMPORT)
            })
            body.addView(TextView(this).apply {
                text = "Cada conta tem favoritos, histórico, extensões e (em aparelhos compatíveis) cookies separados. Segure uma conta para removê-la."
                setTextColor(pal.muted); textSize = 13f; setPadding(dp(6), dp(12), dp(6), 0)
            })
        }
        draw()
    }
}

// ====================== DTools (so pelo menu dos 3 pontinhos) ======================
fun MainActivity.closeDTools() {
    val v = dtoolsView ?: return
    dtoolsView = null
    v.animate().translationY(v.height.toFloat()).setDuration(220).withEndAction { root.removeView(v) }.start()
}

fun MainActivity.showDTools() {
    val t = cur ?: return
    if (t.isHome || t.web == null) { toast("Abra uma página primeiro"); return }
    if (dtoolsView != null) return
    val r = dpf(18f)
    val sheet = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; elevation = dpf(20f); isClickable = true
        background = rounded(pal.surface, 0f).apply { cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
    }
    val content = FrameLayout(this)
    val tabsRow = LinearLayout(this).apply { setPadding(dp(8), dp(6), dp(8), dp(2)) }
    val names = listOf("Console", "Elementos", "Rede", "Armazenamento", "Ferramentas")
    val labels = ArrayList<TextView>()

    fun decode(raw: String?): String = try { (JSONTokener(raw ?: "null").nextValue() as? String) ?: (raw ?: "") } catch (_: Exception) { raw ?: "" }
    fun mono(text: String, selectable: Boolean = true) = TextView(this).apply {
        this.text = text; typeface = Typeface.MONOSPACE; textSize = 12f; setTextColor(pal.text); setPadding(dp(12), dp(8), dp(12), dp(8)); setTextIsSelectable(selectable)
    }

    fun consoleView(): View {
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val log = mono("")
        val sv = ScrollView(this).apply { addView(log) }
        fun refresh() { log.text = t.consoleLog.joinToString("\n").ifEmpty { "(sem mensagens ainda — digite JavaScript abaixo)" }; sv.post { sv.fullScroll(View.FOCUS_DOWN) } }
        val input = EditText(this).apply { hint = "Executar JavaScript…"; setTextColor(pal.text); setHintTextColor(pal.muted); typeface = Typeface.MONOSPACE; textSize = 13f; background = rounded(pal.omni, dpf(18f)); setPadding(dp(14), 0, dp(14), 0); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS }
        fun run() {
            val code = input.text.toString().trim(); if (code.isEmpty()) return
            t.web?.evaluateJavascript(code) { res -> t.consoleLog.add("> $code"); t.consoleLog.add("← $res"); input.setText(""); refresh() }
        }
        input.setOnEditorActionListener { _, _, _ -> run(); true }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(6)) }
        bar.addView(input, LinearLayout.LayoutParams(0, dp(40), 1f))
        bar.addView(IconView(this, Ic.ARROW_RIGHT, pal.accent).apply { setOnClickListener { run() } }, LinearLayout.LayoutParams(dp(44), dp(40)))
        v.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f)); v.addView(bar, LinearLayout.LayoutParams(-1, -2))
        refresh(); return v
    }

    fun asyncText(js: String, wrapHint: String): View {
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val out = mono(wrapHint)
        v.addView(ScrollView(this).apply { addView(out) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val b = button("Atualizar") { t.web?.evaluateJavascript(js) { out.text = decode(it).take(80000) } }
        v.addView(b, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(10), dp(4), dp(10), dp(8)) })
        t.web?.evaluateJavascript(js) { out.text = decode(it).take(80000) }
        return v
    }

    fun netView(): View {
        val list = if (t.netLog.isEmpty()) "(nenhuma requisição registrada)" else t.netLog.asReversed().joinToString("\n")
        return ScrollView(this).apply { addView(mono("✗ = bloqueada pelo Kova\n\n$list")) }
    }

    fun toolsView(): View {
        val b = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8)) }
        toggleRow(b, "Depuração remota (USB)", "Abra chrome://inspect no PC e inspecione esta página", store.bool("remoteDebug", false)) { store.put("remoteDebug", it); WebView.setWebContentsDebuggingEnabled(it) }
        row(b, "Ativar Eruda", "Console, elementos e rede dentro da própria página", Ic.CODE, {
            t.web?.evaluateJavascript("(function(){var s=document.createElement('script');s.src='https://cdn.jsdelivr.net/npm/eruda';s.onload=function(){eruda.init()};document.head.appendChild(s)})()", null)
            closeDTools()
        })
        row(b, if (t.desktop) "Voltar ao site para celular" else "Site para computador", null, Ic.DESKTOP, { t.toggleDesktop(); closeDTools() })
        row(b, "Limpar cache e recarregar", null, Ic.RELOAD, { t.web?.clearCache(true); t.web?.reload(); closeDTools() })
        row(b, "Copiar endereço da página", t.url.take(70), Ic.SHARE, {
            (getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("url", t.url)); toast("Copiado")
        })
        return ScrollView(this).apply { addView(b) }
    }

    fun open(i: Int) {
        labels.forEachIndexed { k, l -> l.setTextColor(if (k == i) Color.WHITE else pal.text); l.background = if (k == i) rounded(pal.accent, dpf(16f)) else null }
        content.removeAllViews()
        content.addView(when (i) {
            0 -> consoleView()
            1 -> asyncText("(function(){try{return document.documentElement.outerHTML}catch(e){return String(e)}})()", "Carregando HTML…")
            2 -> netView()
            3 -> asyncText("(function(){try{return JSON.stringify({cookies:document.cookie,localStorage:Object.assign({},localStorage),sessionStorage:Object.assign({},sessionStorage)},null,1)}catch(e){return String(e)}})()", "Lendo armazenamento…")
            else -> toolsView()
        }, FrameLayout.LayoutParams(-1, -1))
    }

    val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
    names.forEachIndexed { i, n ->
        val l = TextView(this).apply { text = n; textSize = 13.5f; setPadding(dp(14), dp(7), dp(14), dp(7)); setOnClickListener { open(i) } }
        labels.add(l); tabsRow.addView(l)
    }
    hs.addView(tabsRow)
    val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    head.addView(hs, LinearLayout.LayoutParams(0, -2, 1f))
    head.addView(IconView(this, Ic.CLOSE, pal.text, 22).apply { background = rippleOval(pal.border); setOnClickListener { closeDTools() } }, LinearLayout.LayoutParams(dp(44), dp(44)))
    sheet.addView(head, LinearLayout.LayoutParams(-1, -2))
    sheet.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))

    val h = (resources.displayMetrics.heightPixels * 0.6f).toInt()
    root.addView(sheet, FrameLayout.LayoutParams(-1, h, Gravity.BOTTOM))
    sheet.translationY = h.toFloat()
    sheet.animate().translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
    dtoolsView = sheet
    open(0)
}
