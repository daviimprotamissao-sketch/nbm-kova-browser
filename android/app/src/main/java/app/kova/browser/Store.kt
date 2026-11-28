package app.kova.browser

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Account(val id: String, val name: String, val color: Int)
class Mark(val url: String, var title: String)
class Hist(val url: String, var title: String, val ts: Long)
class UserScript(val id: String, var name: String, var code: String, var enabled: Boolean, val matches: List<String>)

/** Dados do usuario: uma pasta/preferencias por conta. */
class Store(private val app: Context) {
    private val g: SharedPreferences = app.getSharedPreferences("kova_global", Context.MODE_PRIVATE)
    var accountId: String = g.getString("account", "default") ?: "default"
        private set
    lateinit var sp: SharedPreferences
        private set
    val bookmarks = ArrayList<Mark>()
    val history = ArrayList<Hist>()
    val scripts = ArrayList<UserScript>()
    private var lastSave = 0L

    init { open(accountId) }

    // ---------- contas ----------
    fun accounts(): List<Account> {
        val arr = try { JSONArray(g.getString("accounts", "[]")) } catch (_: Exception) { JSONArray() }
        val out = ArrayList<Account>()
        if (arr.length() == 0) out.add(Account("default", "Local", 0xFF7C4DFF.toInt()))
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(Account(o.getString("id"), o.getString("name"), o.getInt("color")))
        }
        if (out.none { it.id == "default" }) out.add(0, Account("default", "Local", 0xFF7C4DFF.toInt()))
        return out
    }
    fun currentAccount(): Account = accounts().firstOrNull { it.id == accountId } ?: accounts().first()

    private fun saveAccounts(list: List<Account>) {
        val arr = JSONArray()
        for (a in list) arr.put(JSONObject().put("id", a.id).put("name", a.name).put("color", a.color))
        g.edit().putString("accounts", arr.toString()).apply()
    }
    fun addAccount(name: String, color: Int): String {
        val id = "a" + System.currentTimeMillis()
        saveAccounts(accounts() + Account(id, name.take(24), color))
        return id
    }
    fun removeAccount(id: String) {
        if (id == "default") return
        saveAccounts(accounts().filter { it.id != id })
        File(app.filesDir, "acc/$id").deleteRecursively()
        app.getSharedPreferences("kova_$id", Context.MODE_PRIVATE).edit().clear().apply()
        if (accountId == id) switchTo("default")
    }
    fun switchTo(id: String) {
        flush()
        g.edit().putString("account", id).apply()
        open(id)
    }
    private fun open(id: String) {
        accountId = id
        sp = app.getSharedPreferences("kova_$id", Context.MODE_PRIVATE)
        bookmarks.clear(); history.clear(); scripts.clear()
        try {
            val b = JSONArray(read("bookmarks.json", "[]"))
            for (i in 0 until b.length()) bookmarks.add(Mark(b.getJSONObject(i).getString("u"), b.getJSONObject(i).optString("t")))
            val h = JSONArray(read("history.json", "[]"))
            for (i in 0 until h.length()) { val o = h.getJSONObject(i); history.add(Hist(o.getString("u"), o.optString("t"), o.optLong("ts"))) }
            val s = JSONArray(read("scripts.json", "[]"))
            for (i in 0 until s.length()) {
                val o = s.getJSONObject(i); val m = o.optJSONArray("m") ?: JSONArray()
                scripts.add(UserScript(o.getString("id"), o.optString("n"), o.optString("c"), o.optBoolean("e", true), (0 until m.length()).map { m.getString(it) }))
            }
        } catch (_: Exception) {}
    }
    private fun dir() = File(app.filesDir, "acc/$accountId").also { it.mkdirs() }
    private fun read(f: String, d: String): String = try { File(dir(), f).readText() } catch (_: Exception) { d }

    // ---------- preferencias ----------
    fun str(k: String, d: String): String = sp.getString(k, d) ?: d
    fun bool(k: String, d: Boolean): Boolean = sp.getBoolean(k, d)
    fun int(k: String, d: Int): Int = sp.getInt(k, d)
    fun put(k: String, v: String) = sp.edit().putString(k, v).apply()
    fun put(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
    fun put(k: String, v: Int) = sp.edit().putInt(k, v).apply()

    // ---------- favoritos ----------
    fun isMarked(url: String) = bookmarks.any { it.url == url }
    fun toggleMark(url: String, title: String): Boolean {
        val had = bookmarks.removeAll { it.url == url }
        if (!had) bookmarks.add(Mark(url, title.ifEmpty { url }))
        saveBookmarks()
        return !had
    }
    fun removeMark(url: String) { bookmarks.removeAll { it.url == url }; saveBookmarks() }
    private fun saveBookmarks() {
        val a = JSONArray(); for (b in bookmarks) a.put(JSONObject().put("u", b.url).put("t", b.title))
        File(dir(), "bookmarks.json").writeText(a.toString())
    }

    // ---------- historico ----------
    fun addHistory(url: String, title: String) {
        if (!url.startsWith("http")) return
        val top = history.firstOrNull()
        if (top != null && top.url == url && System.currentTimeMillis() - top.ts < 3000) return
        history.add(0, Hist(url, title.ifEmpty { url }, System.currentTimeMillis()))
        while (history.size > 2000) history.removeAt(history.size - 1)
        saveHistoryLater()
    }
    fun updateHistoryTitle(url: String, title: String) {
        history.firstOrNull { it.url == url }?.let { if (title.isNotEmpty()) { it.title = title; saveHistoryLater() } }
    }
    fun clearHistory() { history.clear(); saveHistory() }
    fun removeHistory(h: Hist) { history.remove(h); saveHistoryLater() }
    private fun saveHistoryLater() { if (System.currentTimeMillis() - lastSave > 5000) saveHistory() }
    private fun saveHistory() {
        lastSave = System.currentTimeMillis()
        val a = JSONArray(); for (h in history) a.put(JSONObject().put("u", h.url).put("t", h.title).put("ts", h.ts))
        File(dir(), "history.json").writeText(a.toString())
    }
    fun flush() { try { saveHistory() } catch (_: Exception) {} }

    fun suggest(q: String): List<Mark> {
        val s = q.trim().lowercase()
        val out = ArrayList<Mark>()
        if (s.isEmpty()) { history.take(6).forEach { out.add(Mark(it.url, it.title)) }; return out }
        for (b in bookmarks) if ((b.url + " " + b.title).lowercase().contains(s)) out.add(b)
        for (h in history) { if (out.size >= 6) break; if ((h.url + " " + h.title).lowercase().contains(s) && out.none { it.url == h.url }) out.add(Mark(h.url, h.title)) }
        return out.take(6)
    }

    // ---------- extensoes (scripts de usuario) ----------
    private fun saveScripts() {
        val a = JSONArray()
        for (s in scripts) a.put(JSONObject().put("id", s.id).put("n", s.name).put("c", s.code).put("e", s.enabled).put("m", JSONArray(s.matches)))
        File(dir(), "scripts.json").writeText(a.toString())
    }
    fun addScript(code: String): UserScript {
        val name = Regex("//\\s*@name\\s+(.+)").find(code)?.groupValues?.get(1)?.trim() ?: "Script ${scripts.size + 1}"
        val m = Regex("//\\s*@(?:match|include)\\s+(\\S+)").findAll(code).map { it.groupValues[1] }.toList().ifEmpty { listOf("*://*/*") }
        val s = UserScript("s" + System.currentTimeMillis(), name, code, true, m)
        scripts.add(s); saveScripts(); return s
    }
    fun toggleScript(s: UserScript, on: Boolean) { s.enabled = on; saveScripts() }
    fun removeScript(s: UserScript) { scripts.remove(s); saveScripts() }
    fun scriptsFor(url: String): List<UserScript> = scripts.filter { s -> s.enabled && s.matches.any { matches(it, url) } }
    private fun matches(pattern: String, url: String): Boolean {
        if (pattern == "<all_urls>" || pattern == "*") return true
        val rx = pattern.split("*").joinToString(".*") { Regex.escape(it) }
        return try { Regex("^$rx$").matches(url) } catch (_: Exception) { false }
    }

    // ---------- perfil (mesmo formato do desktop) ----------
    fun exportJson(): String {
        val a = JSONArray(); for (b in bookmarks) a.put(JSONObject().put("url", b.url).put("title", b.title))
        val s = JSONObject().put("theme", str("theme", "system")).put("searchEngine", str("engine", "duckduckgo")).put("blockAds", bool("blockAds", true))
        return JSONObject().put("kova", 1).put("bookmarks", a).put("settings", s).toString(2)
    }
    fun importJson(text: String): Boolean = try {
        val j = JSONObject(text)
        if (j.optInt("kova") != 1) false else {
            val a = j.optJSONArray("bookmarks") ?: JSONArray()
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); val u = o.optString("url"); if (u.isNotEmpty() && !isMarked(u)) bookmarks.add(Mark(u, o.optString("title", u))) }
            saveBookmarks()
            val s = j.optJSONObject("settings")
            if (s != null) {
                if (s.has("theme") && s.getString("theme") in Themes.modes) put("theme", s.getString("theme"))
                if (s.has("searchEngine")) put("engine", s.getString("searchEngine"))
                if (s.has("blockAds")) put("blockAds", s.getBoolean("blockAds"))
            }
            true
        }
    } catch (_: Exception) { false }
}
