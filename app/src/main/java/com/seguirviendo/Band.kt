package com.seguirviendo
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

// Banda diagonal (de abajo a la izquierda hacia arriba a la derecha) con una sola línea: TMDB ✔/✘  TRAKT ✔/✘.
// tm/tr: 1 sí, 0 no, -1 no se sabe (esa parte no se escribe). La tilde y la cruz se dibujan, no dependen de la tipografía.
object Band {
    fun draw(c: Canvas, x: Float, y: Float, w: Float, h: Float, tm: Int, tr: Int) {
        if (w <= 0f || h <= 0f) return
        val diag = Math.hypot(w.toDouble(), h.toDouble()).toFloat()
        val ang = Math.toDegrees(Math.atan2(h.toDouble(), w.toDouble())).toFloat()
        val bh = w * 0.2f
        c.save()
        c.clipRect(x, y, x + w, y + h)
        c.translate(x + w / 2f, y + h / 2f)
        c.rotate(-ang)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.FILL; p.color = 0xEBA5ECFC.toInt()
        c.drawRect(-diag / 2f - 2f, -bh / 2f, diag / 2f + 2f, bh / 2f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = Math.max(1.5f, w * 0.014f); p.color = 0xFF3C96B4.toInt()
        c.drawRect(-diag / 2f - 2f, -bh / 2f, diag / 2f + 2f, bh / 2f, p)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG)
        tp.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); tp.color = 0xFF0B1B4D.toInt()
        var ts = bh * 0.6f
        val gap = 0.35f; val mk = 0.85f
        fun total(sz: Float): Float {
            tp.textSize = sz
            var t = tp.measureText("TMDB") + sz * (gap + mk)
            if (tr != -1) t += sz * (gap * 2f) + tp.measureText("TRAKT") + sz * (gap + mk)
            return t
        }
        if (total(ts) > diag * 0.78f) ts *= diag * 0.78f / total(ts)
        tp.textSize = ts
        var cx = -total(ts) / 2f
        val base = ts * 0.35f
        fun mark(ok: Boolean) {
            val m = Paint(Paint.ANTI_ALIAS_FLAG); m.style = Paint.Style.STROKE; m.strokeWidth = ts * 0.2f
            m.strokeCap = Paint.Cap.ROUND; m.strokeJoin = Paint.Join.ROUND
            val ph = ts * 0.7f; val mw = ts * mk
            val x0 = cx; val y0 = -ph / 2f
            val path = Path()
            if (ok) { m.color = 0xFF1E963C.toInt(); path.moveTo(x0, y0 + ph * 0.55f); path.lineTo(x0 + mw * 0.38f, y0 + ph); path.lineTo(x0 + mw, y0) }
            else { m.color = 0xFFD22828.toInt(); path.moveTo(x0 + mw * 0.1f, y0); path.lineTo(x0 + mw * 0.9f, y0 + ph); path.moveTo(x0 + mw * 0.9f, y0); path.lineTo(x0 + mw * 0.1f, y0 + ph) }
            c.drawPath(path, m)
            cx += mw
        }
        c.drawText("TMDB", cx, base, tp); cx += tp.measureText("TMDB") + ts * gap
        mark(tm == 1)
        if (tr != -1) {
            cx += ts * gap * 2f
            c.drawText("TRAKT", cx, base, tp); cx += tp.measureText("TRAKT") + ts * gap
            mark(tr == 1)
        }
        c.restore()
    }
}

class BandView(ctx: Context, private val tm: Int, private val tr: Int) : View(ctx) {
    override fun onDraw(canvas: Canvas) { try { Band.draw(canvas, 0f, 0f, width.toFloat(), height.toFloat(), tm, tr) } catch (e: Throwable) { } }
}
