package com.seguirviendo
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View

// Volumen de la caja de la estantería: lomo oscuro a la izquierda, sombra a la derecha y un brillo muy suave arriba a la derecha.
class BoxFx(c: Context) : View(c) {
    private val p = Paint()
    init { isFocusable = false; isClickable = false }
    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val e = w * 0.094f
        p.shader = LinearGradient(0f, 0f, e, 0f, intArrayOf(0x96000000.toInt(), 0x5A000000, 0x20000000, 0x00000000), floatArrayOf(0f, 0.3f, 0.65f, 1f), Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, e, h, p)
        p.shader = LinearGradient(w, 0f, w - e, 0f, intArrayOf(0xAA000000.toInt(), 0x60000000, 0x22000000, 0x00000000), floatArrayOf(0f, 0.3f, 0.65f, 1f), Shader.TileMode.CLAMP)
        cv.drawRect(w - e, 0f, w, h, p)
        cv.save(); cv.translate(w, 0f); cv.scale(w * 0.9f, h * 0.5f)
        p.shader = RadialGradient(0f, 0f, 1f, intArrayOf(0x22FFFFFF, 0x13FFFFFF, 0x09FFFFFF, 0x02FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f), Shader.TileMode.CLAMP)
        cv.drawRect(-1f, 0f, 0f, 1f, p)
        cv.restore()
    }
}
