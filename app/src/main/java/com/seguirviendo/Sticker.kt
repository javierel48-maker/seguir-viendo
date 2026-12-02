package com.seguirviendo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*
import kotlin.random.Random

// Etiqueta blanca pegada, escrita a mano con birome azul, con el año de la película o "desde / hasta" de la serie.
// Siempre del mismo tamaño: lo único que cambia es el texto. Sin fuentes: los números son trazos dibujados.
object Sticker {
    private val INK = 0xFF183EAA.toInt()
    private val cache = ConcurrentHashMap<String, Bitmap>()

    private val G: Map<Char, List<List<Pair<Float, Float>>>> = mapOf(
        '0' to listOf(listOf(0.55f to 0.02f) + (0..18).map { val a = it * 0.35f - 1.45f; (0.5f + 0.38f * cos(a)) to (0.5f + 0.5f * sin(a)) }),
        '1' to listOf(listOf(0.22f to 0.3f, 0.55f to 0.04f, 0.55f to 0.98f)),
        '2' to listOf(listOf(0.12f to 0.28f, 0.3f to 0.06f, 0.7f to 0.06f, 0.85f to 0.3f, 0.7f to 0.55f, 0.12f to 0.96f, 0.92f to 0.96f)),
        '3' to listOf(listOf(0.12f to 0.1f, 0.5f to 0.02f, 0.82f to 0.2f, 0.5f to 0.48f, 0.86f to 0.72f, 0.65f to 0.97f, 0.1f to 0.9f)),
        '4' to listOf(listOf(0.7f to 0.02f, 0.1f to 0.66f, 0.94f to 0.66f), listOf(0.66f to 0.28f, 0.66f to 0.99f)),
        '5' to listOf(listOf(0.86f to 0.04f, 0.2f to 0.04f, 0.14f to 0.48f, 0.55f to 0.4f, 0.86f to 0.62f, 0.7f to 0.94f, 0.1f to 0.9f)),
        '6' to listOf(listOf(0.76f to 0.05f, 0.35f to 0.3f, 0.14f to 0.66f, 0.3f to 0.96f, 0.7f to 0.93f, 0.84f to 0.66f, 0.5f to 0.5f, 0.2f to 0.62f)),
        '7' to listOf(listOf(0.08f to 0.06f, 0.9f to 0.05f, 0.4f to 0.99f), listOf(0.2f to 0.57f, 0.86f to 0.55f)),   // 7 con rayita cruzada
        '8' to listOf(listOf(0.5f to 0.48f, 0.15f to 0.28f, 0.35f to 0.04f, 0.7f to 0.1f, 0.78f to 0.3f, 0.5f to 0.48f, 0.15f to 0.72f, 0.3f to 0.97f, 0.7f to 0.95f, 0.85f to 0.72f, 0.5f to 0.48f)),
        '9' to listOf(listOf(0.82f to 0.36f, 0.5f to 0.52f, 0.18f to 0.32f, 0.4f to 0.04f, 0.78f to 0.14f, 0.84f to 0.5f, 0.64f to 0.99f))
    )

    private fun smooth(pts: List<Pair<Float, Float>>, n: Int = 8): List<Pair<Float, Float>> {
        val p = listOf(pts.first()) + pts + listOf(pts.last())
        val out = ArrayList<Pair<Float, Float>>()
        for (i in 1 until p.size - 2) {
            val p0 = p[i - 1]; val p1 = p[i]; val p2 = p[i + 1]; val p3 = p[i + 2]
            for (k in 0 until n) {
                val t = k.toFloat() / n
                fun f(a: Float, b: Float, c: Float, d: Float) =
                    0.5f * ((2 * b) + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (-a + 3 * b - 3 * c + d) * t * t * t)
                out.add(f(p0.first, p1.first, p2.first, p3.first) to f(p0.second, p1.second, p2.second, p3.second))
            }
        }
        out.add(pts.last()); return out
    }

    private fun textPath(text: String, h: Float, seed: Int): Path {
        val rnd = Random(seed); val path = Path(); val adv = 0.62f * h; var x = 0f
        for (ch in text) {
            val g = G[ch]
            if (g == null) { x += adv; continue }
            val gw = 0.55f * h
            val ang = rnd.nextFloat() * 0.2f - 0.1f; val sy = 0.94f + rnd.nextFloat() * 0.12f; val dy = (rnd.nextFloat() * 0.1f - 0.05f) * h
            for (st in g) {
                var first = true
                for ((u0, v0) in smooth(st)) {
                    val u = u0 + rnd.nextFloat() * 0.03f - 0.015f; val v = v0 + rnd.nextFloat() * 0.03f - 0.015f
                    val px = (u - 0.5f) * gw; val py = (v - 0.5f) * h * sy
                    val rx = px * cos(ang) - py * sin(ang); val ry = px * sin(ang) + py * cos(ang)
                    val X = x + gw / 2 + rx; val Y = ry + dy
                    if (first) { path.moveTo(X, Y); first = false } else path.lineTo(X, Y)
                }
            }
            x += adv
        }
        return path
    }

    private fun bounds(p: Path) = RectF().also { p.computeBounds(it, true) }

    // kind 0 = un solo año, 1 = desde/hasta, 2 = en emisión (puntos suspensivos)
    class Spec(val kind: Int, val a: String, val b: String)

    fun parse(y: String): Spec? {
        val nums = Regex("\\d{4}").findAll(y).map { it.value }.toList()
        if (nums.isEmpty()) return null
        val dash = y.contains('-') || y.contains('–') || y.contains('—')
        return when {
            nums.size >= 2 && nums.first() != nums.last() -> Spec(1, nums.first(), nums.last())
            dash && nums.size == 1 -> Spec(2, nums[0], "")
            else -> Spec(0, nums[0], "")
        }
    }

    // Devuelve un bitmap de (W+2m) x (H+2m) con la etiqueta (levemente inclinada y con sombra) centrada; m = margen.
    fun margin(H: Int) = ceil(0.14f * H).toInt()

    fun bitmap(year: String, W: Int, H: Int): Bitmap? {
        val sp = parse(year) ?: return null
        val key = "$year|$W|$H"
        cache[key]?.let { return it }
        val m = margin(H)
        val bm = Bitmap.createBitmap(W + 2 * m, H + 2 * m, Bitmap.Config.ARGB_8888)
        val c = Canvas(bm)
        val seed = year.hashCode() and 0x7fffffff
        c.save()
        c.rotate(Random(seed).nextFloat() * 2f + 1.2f, (W + 2 * m) / 2f, (H + 2 * m) / 2f)
        c.translate(m.toFloat(), m.toFloat())
        val rr = min(W, H) * 0.09f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.FILL; p.color = 0xFFFAFAF8.toInt()
        p.setShadowLayer(H * 0.04f, H * 0.01f, H * 0.03f, 0x66000000)
        c.drawRoundRect(RectF(0f, 0f, W.toFloat(), H.toFloat()), rr, rr, p)
        p.clearShadowLayer()
        p.style = Paint.Style.STROKE; p.color = 0xFFCDCDC8.toInt(); p.strokeWidth = max(1f, H * 0.025f)
        c.drawRoundRect(RectF(0f, 0f, W.toFloat(), H.toFloat()), rr, rr, p)

        val pad = 0.12f * H; val gap = 0.03f * H; val bw = W - 2 * pad
        val rb = bounds(textPath("2017", 100f, 1)); val asp = rb.width() / rb.height()
        var hd = min(bw / (asp + 0.28f), (H - 2 * pad - gap) / 2f)
        while (hd > 4f && bounds(textPath("2017", hd, 1)).width() + 0.59f * hd > bw) hd *= 0.97f
        val pen = 0.041f * H
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = INK; strokeWidth = pen; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        fun put(text: String, sd: Int, left: Float?, cy: Float) {
            val path = textPath(text, hd, sd); val b = bounds(path)
            val tx = if (left != null) left - b.left else W / 2f - b.centerX()
            path.offset(tx, cy - b.centerY()); c.drawPath(path, ink)
        }
        if (sp.kind == 0) put(sp.a, seed, null, H / 2f)
        else {
            val tot = hd * 2 + gap; val y0 = (H - tot) / 2f
            val dgW = bounds(textPath(sp.a, hd, seed)).width()
            val x0 = (W - (dgW + 0.59f * hd)) / 2f
            put(sp.a, seed, x0, y0 + hd / 2f)
            val y2 = y0 + hd + gap
            if (sp.kind == 1) put(sp.b, seed + 9, null, y2 + hd / 2f)
            else {
                val r = max(pen * 0.85f, 1.2f); val sp2 = hd * 0.42f
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK }
                val cy = y2 + hd * 0.9f
                for (i in -1..1) c.drawCircle(W / 2f + i * sp2, cy, r, fill)
            }
        }
        c.restore()
        cache[key] = bm
        return bm
    }
}
