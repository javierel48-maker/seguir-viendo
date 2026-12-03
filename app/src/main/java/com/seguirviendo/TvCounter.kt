package com.seguirviendo
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View

// Televisor retro con barras de colores: adentro, el total de cajas de la estantería y cuántas son series y cuántas películas.
class TvCounter(ctx: Context) : View(ctx) {
    private var total = 0
    private var series = 0
    private var movies = 0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun set(entries: List<Entry>) {
        val m = entries.count { it.item.type == "movie" }
        val t = entries.size
        if (t == total && m == movies) return
        total = t; movies = m; series = t - m
        invalidate()
    }

    private fun rgb(r: Int, g: Int, b: Int) = Color.rgb(r, g, b)

    override fun onDraw(c: Canvas) {
        val W = 226f; val H = 124f
        val s = minOf(width / W, height / H)
        c.save()
        c.translate((width - W * s) / 2f, (height - H * s) / 2f)
        c.scale(s, s)
        val top = H * 0.14f; val bh = H - top - H * 0.05f; val cx = W / 2f
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 3f; p.color = rgb(150, 150, 155)
        c.drawLine(cx - 4f, top + 2f, cx - 20f, 8f, p); c.drawLine(cx + 4f, top + 2f, cx + 20f, 8f, p)
        p.style = Paint.Style.FILL; p.color = rgb(95, 95, 100)
        c.drawArc(RectF(cx - 14f, top - 6f, cx + 14f, top + 10f), 180f, 180f, true, p)
        p.color = rgb(30, 30, 34)
        for (fx in floatArrayOf(0.12f, 0.84f)) c.drawRoundRect(RectF(W * fx, top + bh - 2f, W * fx + 16f, top + bh + 6f), 2f, 2f, p)
        // gabinete de madera
        p.shader = LinearGradient(0f, top, 0f, top + bh, rgb(210, 92, 38), rgb(150, 52, 18), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(0f, top, W, top + bh), 16f, 16f, p); p.shader = null
        // bisel
        val b = 5f
        p.color = rgb(62, 62, 68); c.drawRoundRect(RectF(b, top + b, W - b, top + bh - b), 12f, 12f, p)
        // marco crema y pantalla (el marco angosto, la pantalla no se achica)
        val px = W - 46f
        val sx0 = b + 7f; val sy0 = top + b + 7f; val sx1 = px - 4f; val sy1 = top + bh - b - 7f
        p.color = rgb(236, 226, 196); c.drawRoundRect(RectF(sx0, sy0, sx1, sy1), 14f, 14f, p)
        val q = 5f
        val scr = RectF(sx0 + q, sy0 + q, sx1 - q, sy1 - q)
        c.save()
        val clip = Path(); clip.addRoundRect(scr, 22f, 22f, Path.Direction.CW); c.clipPath(clip)
        val cols = intArrayOf(rgb(236, 236, 236), rgb(240, 190, 10), rgb(30, 215, 235), rgb(20, 190, 70), rgb(235, 90, 175), rgb(225, 25, 35), rgb(25, 70, 225), rgb(95, 90, 100))
        val bw = scr.width() / 8f
        for (i in 0 until 8) { p.color = cols[i]; c.drawRect(scr.left + i * bw, scr.top, scr.left + (i + 1) * bw + 0.5f, scr.bottom, p) }
        p.color = Color.argb(40, 255, 255, 255)   // brillo del vidrio
        c.drawOval(RectF(scr.left - scr.width() * 0.2f, scr.top - scr.height() * 0.55f, scr.left + scr.width() * 0.8f, scr.top + scr.height() * 0.45f), p)
        val sh = scr.height(); val sw = bw * 7f; val mid = scr.left + sw / 2f   // centrado en las 7 barras de colores (la 8ª se confunde con el borde)
        // texto de abajo (una sola línea) sobre franja oscura
        val sub = (if (series == 1) "1 SERIE" else "$series SERIES") + " · " + (if (movies == 1) "1 PELI" else "$movies PELIS")
        val tp = Paint(Paint.ANTI_ALIAS_FLAG); tp.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD); tp.color = rgb(242, 238, 255)
        tp.textSize = sh * 0.21f
        val maxW = sw - 10f
        if (tp.measureText(sub) > maxW) tp.textSize = tp.textSize * maxW / tp.measureText(sub)
        val bandH = sh * 0.34f; val bandTop = sh - bandH - sh * 0.06f + scr.top
        val tw = tp.measureText(sub)
        p.color = Color.argb(235, 8, 6, 22)
        c.drawRoundRect(RectF(mid - tw / 2f - 5f, bandTop, mid + tw / 2f + 5f, bandTop + bandH), 6f, 6f, p)
        c.drawText(sub, mid - tw / 2f, bandTop + bandH / 2f - (tp.ascent() + tp.descent()) / 2f, tp)
        // número grande
        val np = Paint(Paint.ANTI_ALIAS_FLAG); np.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        val txt = total.toString()
        np.textSize = sh * (if (txt.length <= 2) 0.52f else if (txt.length == 3) 0.42f else 0.34f)
        val nb = android.graphics.Rect(); np.getTextBounds(txt, 0, txt.length, nb)
        val ny = scr.top + (bandTop - scr.top) / 2f + nb.height() / 2f   // centrado en el espacio sobre la franja
        val nx = mid - np.measureText(txt) / 2f
        np.style = Paint.Style.STROKE; np.strokeWidth = 3.4f; np.strokeJoin = Paint.Join.ROUND; np.color = rgb(20, 8, 40)
        c.drawText(txt, nx, ny, np)
        np.style = Paint.Style.FILL; np.color = rgb(255, 228, 92)
        c.drawText(txt, nx, ny, np)
        c.restore()
        // perillas y parlante
        val pxc = (px + W - b) / 2f
        for (ky in floatArrayOf(top + bh * 0.24f, top + bh * 0.50f)) {
            p.style = Paint.Style.FILL; p.color = rgb(150, 150, 156); c.drawCircle(pxc, ky, 9f, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.color = rgb(40, 40, 44); c.drawCircle(pxc, ky, 9f, p)
            p.strokeWidth = 2f; p.color = rgb(245, 245, 245); c.drawLine(pxc - 5.4f, ky + 4.5f, pxc + 5.4f, ky - 4.5f, p)
        }
        val gy0 = top + bh * 0.64f; val gy1 = top + bh - b - 8f
        p.style = Paint.Style.FILL; p.color = rgb(30, 30, 34); c.drawRoundRect(RectF(pxc - 14f, gy0, pxc + 14f, gy1), 12f, 12f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = rgb(80, 80, 86)
        for (i in -4..4) c.drawLine(pxc + i * 2.6f, gy0 + 5f, pxc + i * 2.6f, gy1 - 5f, p)
        c.restore()
    }
}
