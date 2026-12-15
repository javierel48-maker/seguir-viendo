package com.seguirviendo
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable

// Repisa de la estantería (v48): la madera de siempre, sin línea, con una sombra suave que cae debajo
// y una sombrita de contacto en el lugar donde apoya cada caja. Se dibuja sola, sin imágenes.
class LedgeDrawable(private val w: Int, private val gap: Int, private val present: List<Boolean>, private val dp: Float) : Drawable() {
    private val p = Paint()
    override fun draw(cv: Canvas) {
        val b = bounds
        val l = b.left.toFloat(); val r = b.right.toFloat(); val t = b.top.toFloat()
        val h9 = 9f * dp
        p.shader = LinearGradient(0f, t, 0f, t + h9, intArrayOf(0xFFE6CF9A.toInt(), 0xFFC9A96E.toInt(), 0xFF8A6D3B.toInt()), null, Shader.TileMode.CLAMP)
        cv.drawRect(l, t, r, t + h9, p)
        p.shader = LinearGradient(0f, t + h9, 0f, t + h9 + 8f * dp, 0x80000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        cv.drawRect(l, t + h9, r, t + h9 + 8f * dp, p)
        p.shader = LinearGradient(0f, t, 0f, t + 5f * dp, 0xB0000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        for (i in present.indices) {
            if (!present[i]) continue
            val x0 = l + i * (w + gap)
            cv.drawRect(x0 - 2f * dp, t, x0 + w + 2f * dp, t + 5f * dp, p)
        }
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
