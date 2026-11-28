package app.kova.browser

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Bloqueador padrao: lista de hosts (StevenBlack) + filtros visuais (CSS) + extras prontos. */
object Blocker {
    @Volatile private var hosts: HashSet<String> = HashSet()
    @Volatile var count = 0

    const val COSMETIC = "ins.adsbygoogle,[id^=\"google_ads\"],[id^=\"div-gpt-ad\"],[class*=\"ad-banner\" i],.ad-container,.advert," +
        "[aria-label=\"Advertisement\"],[aria-label=\"Publicidade\"],iframe[src*=\"doubleclick\"],iframe[src*=\"googlesyndication\"]," +
        ".sponsored-ad,#ad-slot,.adsbox,#masthead-ad,ytd-ad-slot-renderer,ytd-promoted-sparkles-web-renderer,.ytp-ad-module{display:none!important}"

    const val DARK_CSS = "html{filter:invert(1) hue-rotate(180deg)!important;background:#fff}" +
        "img,video,picture,canvas,svg image,iframe{filter:invert(1) hue-rotate(180deg)!important}"

    const val COOKIE_CSS = "#CybotCookiebotDialog,#onetrust-banner-sdk,#onetrust-consent-sdk,.fc-consent-root,.cc-window,.cookie-banner," +
        "[class*=\"cookie-consent\" i],[id*=\"cookie-banner\" i],[class*=\"cookieBanner\"]{display:none!important}" +
        "html,body{overflow:auto!important}"

    const val YT_JS = "if(location.hostname.indexOf('youtube.com')>-1){setInterval(function(){" +
        "var b=document.querySelector('.ytp-ad-skip-button,.ytp-skip-ad-button,.ytp-ad-skip-button-modern');if(b)b.click();" +
        "var v=document.querySelector('video');if(document.querySelector('.ad-showing')&&v&&isFinite(v.duration)){v.currentTime=v.duration;}},400);}"

    fun init(ctx: Context) {
        val set = HashSet<String>()
        try { ctx.assets.open("blocklist.txt").bufferedReader().useLines { parse(it, set) } } catch (_: Exception) {}
        val cache = File(ctx.filesDir, "hosts-cache.txt")
        if (cache.exists()) try { cache.bufferedReader().useLines { parse(it, set) } } catch (_: Exception) {}
        hosts = set
        // atualiza a lista em segundo plano (a cada 3 dias)
        if (!cache.exists() || System.currentTimeMillis() - cache.lastModified() > 3L * 24 * 3600 * 1000) {
            Thread {
                try {
                    val c = URL("https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts").openConnection() as HttpURLConnection
                    c.connectTimeout = 15000; c.readTimeout = 30000
                    if (c.responseCode == 200) {
                        val text = c.inputStream.bufferedReader().readText()
                        cache.writeText(text)
                        val n = HashSet(hosts)
                        parse(text.lineSequence(), n)
                        hosts = n
                    }
                } catch (_: Exception) {}
            }.start()
        }
    }

    private fun parse(lines: Sequence<String>, out: HashSet<String>) {
        for (raw in lines) {
            val l = raw.trim()
            if (l.isEmpty() || l[0] == '#') continue
            val p = l.split(Regex("\\s+"))
            val h = (if (p.size > 1) p[1] else p[0]).lowercase()
            if (h.isNotEmpty() && h != "localhost" && h != "0.0.0.0" && !h.contains('/')) out.add(h)
        }
    }

    fun isBlocked(host: String?): Boolean {
        if (host.isNullOrEmpty()) return false
        val set = hosts
        val p = host.lowercase().split(".")
        for (i in 0 until p.size - 1) if (set.contains(p.drop(i).joinToString("."))) return true
        return false
    }
}
