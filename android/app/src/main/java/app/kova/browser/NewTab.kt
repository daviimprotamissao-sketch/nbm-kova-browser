package app.kova.browser

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.*

/** Logo desenhado com SCREEN: o fundo preto some e a caligrafia roxa fica como marca d'agua. */
class LogoView(act: MainActivity) : View(act) {
    private val bmp: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.kova_logo)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN) }
    override fun onDraw(c: Canvas) { c.drawBitmap(bmp, null, Rect(0, 0, width, height), paint) }
}

class NewTabView(private val act: MainActivity) : FrameLayout(act) {
    private val logo = LogoView(act)
    private val tiles = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val stat = TextView(act)
    private val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    private val orbs = ArrayList<ObjectAnimator>()

    init {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF000000.toInt(), 0xFF0B0518.toInt(), 0xFF000000.toInt()))
        addOrb(dp(320), 0xFF7C4DFF.toInt(), Gravity.TOP or Gravity.START, -dp(60), dp(40), 14000, dpf(70f))
        addOrb(dp(380), 0xFF4B1FA8.toInt(), Gravity.BOTTOM or Gravity.END, 0, 0, 18000, -dpf(80f))

        val scroll = ScrollView(act).apply { isFillViewport = true; overScrollMode = View.OVER_SCROLL_NEVER }
        col.setPadding(dp(24), dp(12), dp(24), dp(24))
        val size = (act.resources.displayMetrics.widthPixels * 0.72f).toInt().coerceAtMost(dp(360))
        col.addView(logo, LinearLayout.LayoutParams(size, size))

        val search = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(0x22FFFFFF, dpf(28f), 0x33FFFFFF, dp(1))
            setPadding(dp(18), 0, dp(18), 0)
            setOnClickListener { act.focusOmnibox() }
        }
        search.addView(IconView(act, Ic.SEARCH, 0xFFA59CC2.toInt(), 20), LinearLayout.LayoutParams(dp(28), dp(28)))
        search.addView(TextView(act).apply { text = "Pesquise com privacidade"; setTextColor(0xFFA59CC2.toInt()); textSize = 15f; setPadding(dp(10), 0, 0, 0) })
        col.addView(search, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(4) })

        col.addView(tiles, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(30) })
        stat.setTextColor(0xFF8F86AD.toInt()); stat.textSize = 13f; stat.gravity = Gravity.CENTER
        col.addView(stat, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(26) })
        scroll.addView(col, FrameLayout.LayoutParams(-1, -2))
        addView(scroll, FrameLayout.LayoutParams(-1, -1))

        ObjectAnimator.ofFloat(logo, "translationY", 0f, -dpf(8f)).apply {
            duration = 2600; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start()
        }
    }

    private fun addOrb(sizePx: Int, color: Int, g: Int, mx: Int, my: Int, dur: Long, dist: Float) {
        val v = View(act)
        v.background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = sizePx / 2f
            colors = intArrayOf((color and 0x00FFFFFF) or 0x66000000, 0x00000000); shape = GradientDrawable.OVAL
        }
        addView(v, FrameLayout.LayoutParams(sizePx, sizePx, g).apply { leftMargin = mx; topMargin = my })
        orbs.add(ObjectAnimator.ofFloat(v, "translationX", 0f, dist).apply { duration = dur; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator(); start() })
        orbs.add(ObjectAnimator.ofFloat(v, "translationY", 0f, dist / 2).apply { duration = dur + 3000; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator(); start() })
    }

    /** Recarrega atalhos e refaz a animacao de entrada. */
    fun bind(incognito: Boolean) {
        logo.alpha = 0f; logo.scaleX = .85f; logo.scaleY = .85f
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(700).setInterpolator(DecelerateInterpolator()).start()
        tiles.removeAllViews()
        val items = if (act.store.bookmarks.isNotEmpty()) act.store.bookmarks.take(8).map { it.title to it.url }
        else listOf("YouTube" to "https://www.youtube.com", "Wikipedia" to "https://pt.wikipedia.org", "GitHub" to "https://github.com", "Reddit" to "https://www.reddit.com")
        var row: LinearLayout? = null
        items.forEachIndexed { i, (title, url) ->
            if (i % 4 == 0) { row = LinearLayout(act).apply { weightSum = 4f }; tiles.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }) }
            val host = try { android.net.Uri.parse(url).host?.removePrefix("www.") ?: url } catch (_: Exception) { url }
            val t = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; alpha = 0f; translationY = dpf(18f); setOnClickListener { act.openInCurrent(url) } }
            val hue = (host.sumOf { it.code } % 360).toFloat()
            val ic = TextView(act).apply {
                text = host.first().uppercase(); gravity = Gravity.CENTER; textSize = 22f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
                background = rounded(Color.HSVToColor(floatArrayOf(hue, .55f, .5f)), dpf(18f))
            }
            t.addView(ic, LinearLayout.LayoutParams(dp(56), dp(56)))
            t.addView(TextView(act).apply { text = if (title.length > 14) host else title; setTextColor(0xFFD9D3EA.toInt()); textSize = 12f; maxLines = 1; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
            row!!.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            t.animate().alpha(1f).translationY(0f).setStartDelay(250L + i * 70L).setDuration(420).start()
        }
        stat.text = if (incognito) "Guia anônima: o Kova não salva histórico nem cookies." else "🛡 ${Blocker.count} rastreadores bloqueados"
    }
}
