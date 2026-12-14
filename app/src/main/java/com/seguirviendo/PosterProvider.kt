package com.seguirviendo
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException
import java.net.URL

// Arma la ficha de la fila: casete de VHS de fondo y el póster de alto completo encima, como una etiqueta.
class PosterProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val src = uri.getQueryParameter("u") ?: throw FileNotFoundException()
        if (src != "none" && !src.startsWith("https://") && !src.startsWith("http://")) throw FileNotFoundException()
        val ctx = context!!
        val nq = uri.getQueryParameter("n")?.toIntOrNull()   // null = sin sticker, -1 = pantalla vacía, N = faltan N capítulos
        val yr = uri.getQueryParameter("y") ?: ""
        val bd = uri.getQueryParameter("b") ?: ""   // banda TMDB/Trakt: "0n", "00", "10"… (tm + tr; n = no se sabe)
        val tt = if (src == "none") (uri.getQueryParameter("t") ?: "") else ""
        val f = File(ctx.cacheDir, "pv16_" + src.hashCode() + "_" + (nq ?: "x") + "_" + yr.hashCode() + "_" + bd + "_" + tt.hashCode() + ".png")
        if (!f.exists()) {
            try {
                val poster = if (src == "none") blank(tt) else {
                    val conn = URL(src.replaceFirst("http://", "https://")).openConnection()
                    conn.connectTimeout = 10000
                    conn.readTimeout = 15000
                    conn.getInputStream().use { BitmapFactory.decodeStream(it) } ?: throw FileNotFoundException()
                }
                val bg = BitmapFactory.decodeResource(ctx.resources, R.drawable.cassette_card)
                val out = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
                val c = Canvas(out)
                c.drawBitmap(bg, null, RectF(0f, 0f, 640f, 360f), Paint(Paint.FILTER_BITMAP_FLAG))
                // tapita gris (la que se abre) y sombrita arriba a la izquierda
                val flap = Paint(Paint.ANTI_ALIAS_FLAG)
                flap.color = 0xFF696B73.toInt()
                c.drawRoundRect(RectF(7f, 8f, 633f, 46f), 9f, 9f, flap)
                flap.style = Paint.Style.STROKE; flap.strokeWidth = 2f; flap.color = 0xFF9698A0.toInt()
                c.drawRoundRect(RectF(8f, 9f, 632f, 45f), 8f, 8f, flap)
                flap.strokeWidth = 3f; flap.color = 0xFF42444C.toInt()
                c.drawLine(14f, 43f, 626f, 43f, flap)
                val cs = Paint()
                c.save(); c.scale(190f, 140f)
                cs.shader = android.graphics.RadialGradient(0f, 0f, 1f,
                    intArrayOf(0xB9000000.toInt(), 0x78000000, 0x41000000, 0x17000000, 0x00000000),
                    floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f), android.graphics.Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, 1f, 1f, cs)
                c.restore()
                // brillo suave en el vidrio de la derecha (más fuerte abajo a la derecha)
                run {
                    val gx0 = 443; val gy0 = 120; val gw = 154; val gh = 135
                    val gl = Bitmap.createBitmap(gw, gh, Bitmap.Config.ARGB_8888)
                    val px = IntArray(gw * gh)
                    for (y in 0 until gh) for (x in 0 until gw) {
                        val k = (x / gw.toFloat() + y / gh.toFloat()) / 2f
                        val t = Math.max(0f, (k - 0.45f) / 0.55f)
                        val al = (70f * Math.pow(t.toDouble(), 1.5)).toInt()
                        px[y * gw + x] = (al shl 24) or 0x00FFFFFF
                    }
                    gl.setPixels(px, 0, gw, 0, 0, gw, gh)
                    c.save()
                    val cp = android.graphics.Path(); cp.addRoundRect(RectF(gx0.toFloat(), gy0.toFloat(), (gx0 + gw).toFloat(), (gy0 + gh).toFloat()), 11f, 11f, android.graphics.Path.Direction.CW)
                    c.clipPath(cp); c.drawBitmap(gl, gx0.toFloat(), gy0.toFloat(), null); c.restore()
                }
                // póster pegado debajo de la tapita: margen arriba 52; abajo termina donde empieza el borde gris del casete
                val topM = 52f; val botM = 13f
                var h = 360f - topM - botM
                var w = poster.width * h / poster.height
                if (w > 400f) { w = 400f; h = w * poster.height / poster.width }
                val left = (640f - w) / 2f
                val top = topM + (360f - topM - botM - h) / 2f
                val sh = Paint()
                sh.color = 0xFF000000.toInt()
                for ((grow, alpha) in listOf(4f to 25, 2.5f to 40, 1f to 60)) {
                    sh.alpha = alpha
                    c.drawRect(left - grow + 1f, top + 3f - grow / 2f, left + w + grow + 1f, top + h + 3f + grow, sh)
                }
                val border = Paint()
                border.color = 0xFFF4F1E8.toInt()
                c.drawRect(left - 3f, top - 3f, left + w + 3f, top + h + 3f, border)
                val pp = Paint(Paint.FILTER_BITMAP_FLAG)
                val tmB = bd.getOrNull(0); val trB = bd.getOrNull(1)
                if (tmB == '1' && trB == '0') pp.colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })   // está en TMDB pero no en Trakt: blanco y negro
                c.drawBitmap(poster, null, RectF(left, top, left + w, top + h), pp)
                if (bd.length >= 2) Band.draw(c, left, top, w, h, if (tmB == '1') 1 else 0, when (trB) { '1' -> 1; '0' -> 0; else -> -1 })
                if (nq != null) {   // sticker sobre el casete, a la derecha del póster, abajo (no tapa la carátula)
                    val txt = if (nq < 0) "" else "-$nq"
                    var u = 360f * 0.26f / 34f
                    val maxW = (640f - w) / 2f - 24f
                    if (Lcd.size(txt, u).first > maxW) u = u * maxW / Lcd.size(txt, u).first
                    Lcd.draw(c, 640f - 22f, 360f - 22f, txt, u)
                }
                if (yr.isNotEmpty()) {   // etiqueta de año a la izquierda del póster (no lo tapa)
                    val sw = minOf(116f, left - 3f - 22f - 8f).toInt()
                    if (sw >= 40) {
                        val sh = 94
                        Sticker.bitmap(yr, sw, sh)?.let { b ->
                            val m = Sticker.margin(sh)
                            c.drawBitmap(b, (22 - m).toFloat(), (360 - 22 - sh - m + 2).toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
                        }
                    }
                }
                val tmp = File(f.path + ".tmp")
                tmp.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                tmp.renameTo(f)
            } catch (e: Exception) { throw FileNotFoundException() }
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    // Póster vacío con el título arriba a la izquierda (cajas sin carátula).
    private fun blank(title: String): Bitmap {
        val b = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFF2A2F36.toInt())
        val p = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG); p.color = 0xFFFAF3DE.toInt(); p.textSize = 22f
        p.typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        val l = android.text.StaticLayout(title, p, 120, android.text.Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false)
        c.save(); c.translate(10f, 12f); l.draw(c); c.restore()
        return b
    }

    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
