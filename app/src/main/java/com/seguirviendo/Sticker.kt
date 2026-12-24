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

    // v48: letras mayúsculas con el mismo trazo de birome que los números. Un renglón que empieza con la marca (-1,-1) es de rectas (esquinas firmes).
    private val STRAIGHT = -1f to -1f
    private fun P(vararg v: Float): List<Pair<Float, Float>> = listOf(STRAIGHT) + (0 until v.size / 2).map { v[2 * it] to v[2 * it + 1] }
    private fun S(vararg v: Float): List<Pair<Float, Float>> = (0 until v.size / 2).map { v[2 * it] to v[2 * it + 1] }
    private val O_RING = S(.5f, 0f, .15f, .2f, .1f, .5f, .15f, .8f, .5f, 1f, .85f, .8f, .9f, .5f, .85f, .2f, .5f, 0f)
    private val P_BOWL = S(.1f, 0f, .6f, 0f, .88f, .14f, .88f, .36f, .6f, .52f, .1f, .52f)
    private val LET: Map<Char, List<List<Pair<Float, Float>>>> = mapOf(
        'A' to listOf(P(.05f, 1f, .5f, 0f, .95f, 1f), P(.25f, .64f, .75f, .64f)),
        'B' to listOf(P(.1f, 1f, .1f, 0f), S(.1f, 0f, .6f, 0f, .86f, .14f, .86f, .34f, .6f, .5f, .1f, .5f), S(.6f, .5f, .92f, .64f, .92f, .84f, .62f, 1f, .1f, 1f)),
        'C' to listOf(S(.92f, .16f, .65f, .02f, .3f, .06f, .1f, .3f, .1f, .7f, .3f, .95f, .65f, .99f, .92f, .84f)),
        'D' to listOf(P(.1f, 0f, .1f, 1f), S(.1f, 0f, .55f, 0f, .9f, .25f, .9f, .75f, .55f, 1f, .1f, 1f)),
        'E' to listOf(P(.9f, 0f, .1f, 0f, .1f, 1f, .9f, 1f), P(.1f, .5f, .7f, .5f)),
        'F' to listOf(P(.9f, 0f, .1f, 0f, .1f, 1f), P(.1f, .5f, .7f, .5f)),
        'G' to listOf(S(.92f, .16f, .65f, .02f, .3f, .06f, .1f, .3f, .1f, .7f, .3f, .95f, .65f, .99f, .9f, .8f, .9f, .55f), P(.9f, .55f, .55f, .55f)),
        'H' to listOf(P(.1f, 0f, .1f, 1f), P(.9f, 0f, .9f, 1f), P(.1f, .5f, .9f, .5f)),
        'I' to listOf(P(.5f, 0f, .5f, 1f), P(.25f, 0f, .75f, 0f), P(.25f, 1f, .75f, 1f)),
        'J' to listOf(S(.75f, 0f, .75f, .75f, .55f, .97f, .3f, .95f, .15f, .75f)),
        'K' to listOf(P(.1f, 0f, .1f, 1f), P(.9f, 0f, .1f, .58f), P(.3f, .45f, .92f, 1f)),
        'L' to listOf(P(.15f, 0f, .15f, 1f, .9f, 1f)),
        'M' to listOf(P(.05f, 1f, .1f, 0f, .5f, .65f, .9f, 0f, .95f, 1f)),
        'N' to listOf(P(.1f, 1f, .1f, 0f, .9f, 1f, .9f, 0f)),
        'O' to listOf(O_RING),
        'P' to listOf(P(.1f, 1f, .1f, 0f), P_BOWL),
        'Q' to listOf(O_RING, P(.55f, .72f, .95f, 1.05f)),
        'R' to listOf(P(.1f, 1f, .1f, 0f), P_BOWL, P(.55f, .52f, .92f, 1f)),
        'S' to listOf(S(.88f, .12f, .6f, 0f, .25f, .05f, .12f, .25f, .35f, .46f, .65f, .56f, .88f, .75f, .78f, .95f, .4f, 1f, .1f, .88f)),
        'T' to listOf(P(.5f, 0f, .5f, 1f), P(.08f, 0f, .92f, 0f)),
        'U' to listOf(S(.1f, 0f, .1f, .7f, .28f, .96f, .5f, 1f, .72f, .96f, .9f, .7f, .9f, 0f)),
        'V' to listOf(P(.05f, 0f, .5f, 1f, .95f, 0f)),
        'W' to listOf(P(.02f, 0f, .25f, 1f, .5f, .35f, .75f, 1f, .98f, 0f)),
        'X' to listOf(P(.08f, 0f, .92f, 1f), P(.92f, 0f, .08f, 1f)),
        'Y' to listOf(P(.08f, 0f, .5f, .5f, .92f, 0f), P(.5f, .5f, .5f, 1f)),
        'Z' to listOf(P(.1f, 0f, .9f, 0f, .1f, 1f, .9f, 1f)),
        '-' to listOf(P(.2f, .5f, .8f, .5f)),
        ':' to listOf(P(.5f, .3f, .5f, .34f), P(.5f, .74f, .5f, .78f)),
        '.' to listOf(P(.5f, .96f, .5f, 1f)),
        ',' to listOf(P(.5f, .92f, .4f, 1.12f)),
        '\'' to listOf(P(.5f, 0f, .45f, .2f)),
        '!' to listOf(P(.5f, 0f, .5f, .72f), P(.5f, .95f, .5f, 1f)),
        '?' to listOf(S(.15f, .2f, .3f, .04f, .65f, .03f, .85f, .22f, .7f, .45f, .5f, .6f, .5f, .72f), P(.5f, .94f, .5f, 1f)),
        '(' to listOf(S(.7f, 0f, .4f, .2f, .3f, .5f, .4f, .8f, .7f, 1f)),
        ')' to listOf(S(.3f, 0f, .6f, .2f, .7f, .5f, .6f, .8f, .3f, 1f)),
        '/' to listOf(P(.8f, 0f, .2f, 1f))
    )
    private val ACCENT = mapOf('Á' to 'A', 'É' to 'E', 'Í' to 'I', 'Ó' to 'O', 'Ú' to 'U', 'Ü' to 'U', 'Ñ' to 'N')

    // Trazos de un caracter (con tilde, diéresis o virgulilla si corresponde). null = no hay dibujo (queda un espacio).
    private fun glyph(ch0: Char): List<List<Pair<Float, Float>>>? {
        G[ch0]?.let { return it }
        val ch = ch0.uppercaseChar()
        LET[ch]?.let { return it }
        val base = ACCENT[ch] ?: return null
        val b = LET[base] ?: return null
        val mark = when (ch) {
            'Ñ' -> S(.2f, -.2f, .4f, -.3f, .6f, -.14f, .8f, -.24f)
            'Ü' -> P(.3f, -.24f, .34f, -.24f)
            else -> P(.4f, -.1f, .62f, -.3f)
        }
        return if (ch == 'Ü') b + listOf(mark, P(.66f, -.24f, .7f, -.24f)) else b + listOf(mark)
    }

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
            val g = glyph(ch)
            if (g == null) { x += adv; continue }
            val gw = 0.55f * h
            val ang = rnd.nextFloat() * 0.2f - 0.1f; val sy = 0.94f + rnd.nextFloat() * 0.12f; val dy = (rnd.nextFloat() * 0.1f - 0.05f) * h
            for (st in g) {
                var first = true
                for ((u0, v0) in (if (st[0] == STRAIGHT) st.drop(1) else smooth(st))) {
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
    fun trim() { cache.clear() }   // v53: soltar etiquetas dibujadas si falta memoria (se vuelven a dibujar al necesitarlas)
    // v52: ¿ya está dibujada? (si sí, se usa al instante; si no, se dibuja en segundo plano)
    fun peekYear(year: String, W: Int, H: Int): Bitmap? = cache["$year|$W|$H"]
    fun peekName(name: String, W: Int, H: Int): Bitmap? = cache["N|$name|$W|$H"]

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

    // v48: etiqueta con el nombre de una caja sin carátula, en mayúsculas y a mano, derecha (sin inclinar). Se dibuja una sola vez y se guarda.
    fun nameBitmap(name: String, W: Int, H: Int): Bitmap {
        val key = "N|" + name + "|$W|$H"
        cache[key]?.let { return it }
        val m = margin(H)
        val bm = Bitmap.createBitmap(W + 2 * m, H + 2 * m, Bitmap.Config.ARGB_8888)
        val c = Canvas(bm)
        c.translate(m.toFloat(), m.toFloat())
        val rr = min(W, H) * 0.06f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.FILL; p.color = 0xFFFAFAF8.toInt()
        p.setShadowLayer(H * 0.04f, H * 0.02f, H * 0.03f, 0x66000000)
        c.drawRoundRect(RectF(0f, 0f, W.toFloat(), H.toFloat()), rr, rr, p)
        p.clearShadowLayer()
        p.style = Paint.Style.STROKE; p.color = 0xFFCDCDC8.toInt(); p.strokeWidth = max(1f, H * 0.02f)
        c.drawRoundRect(RectF(0f, 0f, W.toFloat(), H.toFloat()), rr, rr, p)
        val text = name.trim().uppercase()
        val padX = 0.08f * W; val padY = 0.09f * H
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        fun widthOf(n: Int, hd: Float) = (n * 0.62f - 0.07f) * hd
        var hd = H * 0.42f; var lines: List<String> = listOf(text)
        while (true) {
            val ls = ArrayList<String>(); var cur = ""
            for (w in words) {
                val t = if (cur.isEmpty()) w else "$cur $w"
                if (cur.isEmpty() || widthOf(t.length, hd) <= W - 2 * padX) cur = t else { ls.add(cur); cur = w }
            }
            if (cur.isNotEmpty()) ls.add(cur)
            val okW = ls.all { widthOf(it.length, hd) <= W - 2 * padX }
            val okH = ls.size * hd * 1.5f <= H - 2 * padY
            lines = ls
            if ((okW && okH) || hd <= H * 0.07f) break
            hd *= 0.94f
        }
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = INK; strokeWidth = max(1.5f, 0.11f * hd); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val lh = hd * 1.5f; val y0 = (H - lh * lines.size) / 2f
        val seed = name.hashCode() and 0x7fffffff
        lines.forEachIndexed { i, ln ->
            val path = textPath(ln, hd, seed + i * 7); val b = bounds(path)
            path.offset(W / 2f - b.centerX(), y0 + lh * i + lh / 2f)
            c.drawPath(path, ink)
        }
        cache[key] = bm
        return bm
    }
}
