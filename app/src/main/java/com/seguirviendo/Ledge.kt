package com.seguirviendo
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable

// Repisa de la estantería (v49): la madera de siempre, sin línea, con una sombra suave (más tenue que en la v48) que cae debajo
// y una sombrita de contacto en el lugar donde apoya cada caja. La caja elegida (levantada) no lleva sombra de apoyo.
// Se dibuja sola, sin imágenes.
class LedgeDrawable(private val w: Int, private val gap: Int, private val present: List<Boolean>, private val dp: Float) : Drawable() {
    private val p = Paint()
    var focused = -1   // columna de la caja elegida en esta repisa (-1 = ninguna): no se le dibuja la sombra de apoyo
    override fun draw(cv: Canvas) {
        val t0 = System.nanoTime()
        try { draw2(cv) } finally { Diag.ledgeNs.addAndGet(System.nanoTime() - t0) }   // v51: tiempo total que llevan las repisas y sombras (para el diagnóstico)
    }
    private fun draw2(cv: Canvas) {
        val b = bounds
        val l = b.left.toFloat(); val r = b.right.toFloat(); val t = b.top.toFloat()
        val h9 = 9f * dp
        p.shader = LinearGradient(0f, t, 0f, t + h9, intArrayOf(0xFFE6CF9A.toInt(), 0xFFC9A96E.toInt(), 0xFF8A6D3B.toInt()), null, Shader.TileMode.CLAMP)
        cv.drawRect(l, t, r, t + h9, p)
        p.shader = LinearGradient(0f, t + h9, 0f, t + h9 + 8f * dp, 0x50000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        cv.drawRect(l, t + h9, r, t + h9 + 8f * dp, p)
        p.shader = LinearGradient(0f, t, 0f, t + 5f * dp, 0x78000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        for (i in present.indices) {
            if (!present[i] || i == focused) continue
            val x0 = l + i * (w + gap)
            cv.drawRect(x0 - 2f * dp, t, x0 + w + 2f * dp, t + 5f * dp, p)
        }
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
