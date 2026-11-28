package app.kova.browser

import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable

fun dp(v: Int): Int = (v * Resources.getSystem().displayMetrics.density + 0.5f).toInt()
fun dpf(v: Float): Float = v * Resources.getSystem().displayMetrics.density

class Palette(
    val dark: Boolean, val accent: Int, val bg: Int, val surface: Int, val frame: Int,
    val omni: Int, val text: Int, val muted: Int, val border: Int,
)

object Themes {
    val accents = linkedMapOf(
        "Kova" to 0xFF7C4DFF.toInt(), "Oceano" to 0xFF2196F3.toInt(), "Floresta" to 0xFF2E9E5B.toInt(),
        "Pôr do sol" to 0xFFFF7043.toInt(), "Rosa" to 0xFFE91E8C.toInt(),
    )
    val modes = linkedMapOf("system" to "Sistema", "light" to "Claro", "dark" to "Escuro", "amoled" to "AMOLED (preto)")

    private fun c(v: Long) = v.toInt()

    fun build(mode: String, accent: Int, systemDark: Boolean): Palette {
        val dark = mode == "dark" || mode == "amoled" || (mode == "system" && systemDark)
        return when {
            !dark -> Palette(false, accent, c(0xFFF4F1FB), c(0xFFFFFFFF), c(0xFFE6E1F2), c(0xFFEDE8F7), c(0xFF1D1A27), c(0xFF6F6A82), c(0xFFD9D3E8))
            mode == "amoled" -> Palette(true, accent, c(0xFF000000), c(0xFF000000), c(0xFF0A0A0F), c(0xFF16151D), c(0xFFECE9F5), c(0xFF9A96AD), c(0xFF26242F))
            else -> Palette(true, accent, c(0xFF14121C), c(0xFF1F1C2B), c(0xFF0F0D16), c(0xFF2A2638), c(0xFFECE9F5), c(0xFF9A96AD), c(0xFF34304A))
        }
    }
}

fun rounded(color: Int, radius: Float, strokeColor: Int = 0, strokeW: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color); cornerRadius = radius
        if (strokeW > 0) setStroke(strokeW, strokeColor)
    }

fun circle(color: Int): GradientDrawable = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

fun rippleOval(color: Int): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(color), null, circle(Color.WHITE))

fun rippleRect(color: Int, content: Drawable? = null): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(color), content, ColorDrawable(Color.WHITE))
