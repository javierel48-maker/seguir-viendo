package com.seguirviendo
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View

// v48: círculos "Falta TMDB" (celeste) y "Falta Trakt" (amarillo), levemente inclinados y con sombra, como stickers pegados.
object Circ {
    fun draw(c: Canvas, cx: Float, cy: Float, r: Float, tmdb: Boolean) {
        if (r <= 2f) return
        c.save()
        c.rotate(if (tmdb) -8f else 8f, cx, cy)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.FILL; p.color = if (tmdb) 0xFF78E1F5.toInt() else 0xFFFFD640.toInt()
        p.setShadowLayer(r * 0.12f, r * 0.04f, r * 0.08f, 0x99000000.toInt())
        c.drawCircle(cx, cy, r, p)
        p.clearShadowLayer()
        p.style = Paint.Style.STROKE; p.strokeWidth = Math.max(1.5f, r * 0.07f)
        p.color = if (tmdb) 0xFF14596E.toInt() else 0xFF5A4600.toInt()
        c.drawCircle(cx, cy, r - p.strokeWidth / 2f, p)
        val t = Paint(Paint.ANTI_ALIAS_FLAG)
        t.typeface = try { Typeface.create("casual", Typeface.BOLD) } catch (e: Exception) { Typeface.DEFAULT_BOLD }
        t.color = 0xFF1E1400.toInt(); t.textAlign = Paint.Align.CENTER
        val l2 = if (tmdb) "TMDB" else "Trakt"
        var sz = r * 0.56f
        t.textSize = sz
        val maxW = r * 1.55f
        val w = Math.max(t.measureText("Falta"), t.measureText(l2))
        if (w > maxW) { sz *= maxW / w; t.textSize = sz }
        c.drawText("Falta", cx, cy - r * 0.08f, t)
        c.drawText(l2, cx, cy + r * 0.50f, t)
        c.restore()
    }
}

class CircleView(ctx: Context, private val tmdb: Boolean) : View(ctx) {
    override fun onDraw(canvas: Canvas) {
        try { val r = Math.min(width, height) / 2f * 0.92f; Circ.draw(canvas, width / 2f, height / 2f, r, tmdb) } catch (e: Throwable) { }
    }
}
