package com.seguirviendo
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.BaseColumns
import androidx.tvprovider.media.tv.*

class Entry(val item: Item, val variant: String, val label: String, val rowTitle: String, val pkg: String? = null, val left: Int = -2, val tm: Int = -1, val tr: Int = -1)

object Sync {
    @Volatile var entries: List<Entry> = emptyList()
    @Volatile var lastItems: List<Item> = emptyList()   // lo que viene de Stremio

    // "(1976)" o "(1959-1964)": sin guiones sueltos al principio ni al final.
    // Texto del sticker: null = sin sticker, "" = pantalla vacía, "-7" = faltan 7.
    // Círculos de las cajas manuales: "t" = falta TMDB (arriba a la izquierda), "k" = falta Trakt (arriba a la derecha).
    fun stk(e: Entry): String = if (!isManualId(e.item.id)) "" else (if (e.tm == 0) "t" else "") + (if (e.tr == 0) "k" else "")
    fun isManualId(id: String) = id.length > 2 && id.startsWith("m") && id[1] in "mtx"
    fun badgeText(e: Entry): String? = when { e.left == -2 || e.left == 0 -> null; e.left < 0 -> ""; else -> "-${e.left}" }

    fun fmtYear(y: String): String {
        val t = y.replace('–', '-').replace('—', '-').trim().trim('-').trim()
        return if (t.isEmpty()) "" else "($t)"
    }

    fun url(t: String, i: String, v: String?, variant: String): String {
        val base = "stremio:///detail/$t/$i"
        val vid = v ?: if (t == "movie") i else ""
        return if (vid.isEmpty()) base else "$base/${vid.replace(":", "%3A")}?autoPlay=true"
    }

    fun cardIntent(c: Context, e: Entry) = Intent(c, OpenActivity::class.java)
        .putExtra("t", e.item.type).putExtra("i", e.item.id).putExtra("v", e.item.videoId).putExtra("x", e.variant).putExtra("p", e.pkg)

    fun open(c: Context, e: Entry) = openLink(c, e.item.type, e.item.id, e.item.videoId, e.variant, e.pkg)

    fun openLink(c: Context, t: String, i: String, v: String?, variant: String, pkg: String? = null, done: (() -> Unit)? = null) {
        if (pkg != null && pkg.isBlank()) { done?.invoke(); return }   // "Otro": no abre nada
        val appCtx = c.applicationContext
        Thread { try { touch(appCtx, i) } catch (e: Exception) { } }.start()
        if (pkg != null && pkg.startsWith("web:")) {   // navegador propio con las páginas permitidas
            try { c.startActivity(Intent(c, WebActivity::class.java).putExtra("i", i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
            done?.invoke(); return
        }
        if (pkg != null) {   // lo agregado a mano: abre la app de la plataforma elegida
            c.packageManager.getLeanbackLaunchIntentForPackage(pkg)?.let { try { c.startActivity(it) } catch (e: Exception) { } }
            done?.invoke(); return
        }
        try { (c.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).killBackgroundProcesses("com.stremio.one") } catch (e: Exception) { }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            try { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url(t, i, v, variant))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }
            catch (e: Exception) { c.packageManager.getLeanbackLaunchIntentForPackage("com.stremio.one")?.let { c.startActivity(it) } }
            done?.invoke()
        }, 250)
    }

    // Abre el buscador de Stremio (cierra Stremio y lo abre de cero, como con los títulos).
    fun openStremioSearch(c: Context) {
        try { (c.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).killBackgroundProcesses("com.stremio.one") } catch (e: Exception) { }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            try { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("stremio:///search?search=")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }
            catch (e: Exception) { c.packageManager.getLeanbackLaunchIntentForPackage("com.stremio.one")?.let { c.startActivity(it) } }
        }, 450)
    }

    fun askRow(a: Activity) {
        val id = Store(a).channelId
        if (id > 0) try { TvContractCompat.requestChannelBrowsable(a, id) } catch (e: Exception) {}
    }
    fun askRowOnce(a: Activity) {
        val s = Store(a)
        if (!s.asked && s.channelId > 0) { s.asked = true; askRow(a) }
    }

    private fun logo(c: Context, id: Long) {
        try {
            val bmp = BitmapFactory.decodeResource(c.resources, R.drawable.icon)
            ChannelLogoUtils.storeChannelLogo(c, id, Bitmap.createScaledBitmap(bmp, 256, 256, true))
        } catch (e: Exception) { }
    }

    private fun channel(c: Context, s: Store): Long {
        if (s.channelId > 0) return s.channelId
        val bmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF45B0E6.toInt()) }
        val ch = PreviewChannel.Builder().setDisplayName("Seguir viendo (Javi Videoclub)")
            .setAppLinkIntent(Intent(c, MainActivity::class.java)).setLogo(bmp).build()
        val id = PreviewChannelHelper(c).publishDefaultChannel(ch)
        s.channelId = id
        return id
    }

    // "Último visto" real de cada título: Stremio, lo abierto acá o lo que dice Trakt.
    private fun realFn(s: Store): (Item) -> Long {
        val opened = s.opened(); val lc = s.leftJson()
        return { x -> maxOf(x.last, opened.optLong(x.id, 0L), lc.optJSONObject(x.id)?.optLong("w", 0L) ?: 0L) }
    }

    fun realTime(s: Store, x: Item): Long = realFn(s)(x)

    // Si moviste una caja a mano, vale la fecha inventada mientras no haya actividad nueva (r = lo real al momento de moverla).
    // Apenas la ves de nuevo, lo real pasa a ser más nuevo y la caja vuelve al principio.
    private fun effFn(s: Store): (Item) -> Long {
        val real = realFn(s); val moved = s.moved()
        return { x ->
            val r = real(x)
            val mo = moved.optJSONObject(x.id)
            if (mo != null && r <= mo.optLong("r", 0L)) mo.optLong("v") else r
        }
    }

    // Fecha inventada para que la caja `id` quede en la posición `target` (0 = primera) entre las demás.
    fun virtualTime(s: Store, id: String, target: Int): Long {
        val f = effFn(s)
        if (lastItems.isEmpty()) lastItems = s.loadItems()
        val others = (lastItems + manualItems(s)).filter { it.id != id }.map { f(it) }.sortedDescending()
        if (others.isEmpty()) return System.currentTimeMillis()
        return when {
            target <= 0 -> others[0] + 1
            target >= others.size -> (others.last() - 1).coerceAtLeast(1L)
            else -> (others[target - 1] + others[target]) / 2
        }
    }


    // Pasada 4: ¿la caja manual está en TMDB y en Trakt? Hasta 12 por vez. Lo completo no se vuelve a mirar; lo incompleto, una vez por día.
    // Una caja sin TMDB se busca por nombre (y año si lo hay): si aparece, se deja guardada la coincidencia y la app le pregunta al usuario.
    // v52: la primera sincronización al abrir la app y "Sincronizar ahora" vuelven a mirar las cajas incompletas sin esperar el día.
    @Volatile var forceBands = true
    val forcedDone: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    fun checkBands(s: Store, items: List<Item>): Boolean {
        if (!s.stickers) return false
        val tk = s.tmdbKey; val trOk = Trakt.hasKeys(s)
        val force = forceBands; var capped = false
        var n = 0; var changed = false
        for (x in items) {
            if (n >= 12) { capped = true; break }
            if (!isManualId(x.id)) continue
            val cur = s.chk(x.id)
            if (cur != null && cur.tm == 1 && cur.tr == 1) continue
            val old = (force && x.id !in forcedDone) || System.currentTimeMillis() - (cur?.t ?: 0L) > 24 * 3600 * 1000L
            val moreKnown = cur != null && cur.tr == -1 && trOk
            if (cur != null && !old && !moreKnown) continue
            n++; forcedDone.add(x.id)
            try {
                val tv = x.type != "movie"
                val id = x.id
                val tm = if (id.startsWith("mx")) 0 else 1
                if (id.startsWith("mx") && !tk.isNullOrBlank() && s.suggest(id) == null) {
                    val q = x.name + (if (Regex("^(19|20)\\d\\d").containsMatchIn(x.year)) " " + x.year.take(4) else "")
                    val hits = Tmdb.search(tk, q)
                    val hit = hits.firstOrNull { it.tv == tv && (it.title.equals(x.name, true) || it.english.equals(x.name, true)) }
                    if (hit != null) s.setSuggest(id, hit.id, hit.tv, hit.title, hit.year, hit.poster)
                }
                val tr = if (!trOk) -1 else if (id.startsWith("mx")) 0 else when (Trakt.exists(s, id, tv)) { true -> 1; false -> 0; null -> -1 }
                if (cur == null || cur.tm != tm || cur.tr != tr) changed = true
                s.setChk(id, tm, tr)
            } catch (e: Exception) { }
        }
        if (!capped) forceBands = false
        return changed
    }

    // v49: títulos ya vinculados a TMDB que todavía no tienen carátula: una vez por día se mira si TMDB ya cargó una. Hasta 6 por vez.
    fun checkPosters(s: Store, items: List<Item>): Boolean {
        val tk = s.tmdbKey; if (tk.isNullOrBlank()) return false
        var n = 0; var changed = false
        val now = System.currentTimeMillis()
        for (x in items) {
            if (n >= 6) break
            if (x.poster != null || x.id.length < 3 || x.id[0] != 'm' || (x.id[1] != 'm' && x.id[1] != 't')) continue
            if (now - s.posterChecked(x.id) < 24 * 3600 * 1000L) continue
            val tid = x.id.substring(2).toIntOrNull() ?: continue
            n++
            try {
                val u = Tmdb.posterPath(tk, tid, x.id[1] == 't')
                s.setPosterChecked(x.id)
                if (u.isNotBlank() && s.setManualPoster(x.id, u)) changed = true
            } catch (e: Exception) { }
        }
        return changed
    }

    private fun manualItems(s: Store): List<Item> {
        val a = s.manual(); val out = ArrayList<Item>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val vs = o.optInt("s", 0); val ve = o.optInt("e", 0)
            val vid = if (o.optString("type") != "movie" && vs > 0 && ve > 0) "tr:$vs:$ve" else null   // capítulo siguiente (Trakt)
            out.add(Item(o.getString("id"), o.optString("name"), o.optString("type"), o.optString("poster").takeIf { it.isNotBlank() },
                vid, 0L, o.optInt("rt", 0).coerceAtLeast(0).toLong(), o.optLong("last"), o.optString("yr")))   // en lo manual, "duration" guarda los minutos
        }
        return out
    }

    private fun buildEntries(s: Store): List<Entry> {
        val meta = HashMap<String, Pair<String, String>>()
        val mleft = HashMap<String, Int>()
        val a = s.manual()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); meta[o.getString("id")] = o.optString("pkg") to o.optString("label"); mleft[o.getString("id")] = o.optInt("left", -1) }
        if (lastItems.isEmpty()) lastItems = s.loadItems()
        val f = effFn(s)
        val lc = s.leftJson()
        val hid = s.hidden()   // v51: lo escondido también se saca al instante de las cajas (antes esperaba a la próxima sincronización)
        val all = (lastItems.filter { it.last > hid.optLong(it.id, -1) } + manualItems(s)).map { it to f(it) }.sortedByDescending { it.second }.map { it.first }
        val pov = s.posterOverrides(); val pes = s.postersEs
        return all.map { x0 ->
            val pp = pov.optString(x0.id).takeIf { it.isNotBlank() } ?: (if (pes) s.posterEsCache(x0.id)?.takeIf { it.isNotBlank() } else null) ?: x0.poster
            val x = if (pp == x0.poster) x0 else Item(x0.id, x0.name, x0.type, pp, x0.videoId, x0.offset, x0.duration, x0.last, x0.year)
            val p = x.videoId?.split(":")
            val ep = if (x.type != "movie" && p != null && p.size >= 3) " · T${p[1]} E${p[2]}" else ""
            val m = meta[x.id]
            val svc = m?.second ?: "Stremio"
            val yr = fmtYear(x.year).let { if (it.isEmpty()) "" else " $it" }
            val left = if (x.type != "series") -2 else if (m != null) (mleft[x.id] ?: -1) else (lc.optJSONObject(x.id)?.optInt("n", -1) ?: -1)   // -2 sin sticker, -1 pantalla vacía, 0 vista entera
            val es = s.esTitle(x.id).let { if (it.isNullOrBlank()) "" else " ($it)" }   // título en español, si ya se buscó
            val on = isManualId(x.id) && s.stickers
            val ck = try { if (on) s.chk(x.id) else null } catch (e: Throwable) { null }
            Entry(x, "C", "${x.name} ($svc)", "${x.name}$es$yr$ep ($svc)", m?.first, left, ck?.tm ?: -1, ck?.tr ?: -1)
        }
    }

    private fun publishRow(c: Context, s: Store, es: List<Entry>): String {
        return try {
            val sigNow = es.take(50).joinToString("|") { it.item.id + it.rowTitle + (it.item.poster ?: "") + it.left + it.item.year + it.tm + it.tr }
            if (s.channelId > 0 && sigNow == s.pubSig && System.currentTimeMillis() - s.pubTime < 6 * 3600 * 1000L) return " Fila sin cambios."
            val chId = channel(c, s)
            logo(c, chId)
            c.contentResolver.query(TvContractCompat.buildPreviewProgramsUriForChannel(chId), arrayOf(BaseColumns._ID), null, null, null)?.use {
                while (it.moveToNext()) c.contentResolver.delete(TvContractCompat.buildPreviewProgramUri(it.getLong(0)), null, null)
            }
            var n = 0
            es.take(50).forEachIndexed { i, e ->
                val x = e.item
                val parts = x.videoId?.split(":")
                val b = PreviewProgram.Builder().setChannelId(chId)
                    .setType(if (x.type == "movie") TvContractCompat.PreviewPrograms.TYPE_MOVIE else TvContractCompat.PreviewPrograms.TYPE_CLIP)
                    .setTitle(e.rowTitle).setInternalProviderId(x.id).setWeight(1000 - i)
                    .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
                    .setIntent(cardIntent(c, e))
                if (parts != null && parts.size >= 3) b.setDescription("Temporada ${parts[1]} · Episodio ${parts[2]}")
                val bt = badgeText(e)
                val nq = (if (bt == null) "" else "&n=" + (if (bt.isEmpty()) "-1" else e.left.toString())) + (if (Regex("\\d{4}").containsMatchIn(x.year)) "&y=" + Uri.encode(x.year) else "")
                val fl = stk(e)
                val bd = if (fl.isNotEmpty()) "&f=$fl" else ""
                val pu = x.poster ?: "none"
                b.setPosterArtUri(Uri.parse("content://com.seguirviendo.posters/p.png?v=17$nq$bd&t=" + Uri.encode(x.name.take(60)) + "&u=" + Uri.encode(pu)))
                if (c.contentResolver.insert(TvContractCompat.PreviewPrograms.CONTENT_URI, b.build().toContentValues()) != null) n++
            }
            s.pubSig = sigNow; s.pubTime = System.currentTimeMillis()
            " Fila propia: $n."
        } catch (e: Exception) { " Fila propia con error: ${e.message}." }
    }

    // Arma la estantería con lo ya guardado, sin red ni publicar la fila (arranque rápido).
    fun load(c: Context) { entries = buildEntries(Store(c)) }

    // Busca (una sola vez por título) el nombre en español de lo que está en la fila. Devuelve true si encontró alguno nuevo.
    fun fillSpanish(c: Context): Boolean {
        val s = Store(c); val key = s.tmdbKey
        if (key.isNullOrBlank()) return false
        var found = false
        for (e in entries.take(50)) {
            val x = e.item
            if (s.esTitle(x.id) != null) continue
            if (!(x.id.startsWith("tt") || Regex("^m[tm]\\d+$").matches(x.id))) continue
            try {
                val t = Tmdb.spanishTitle(key, x.id, x.type == "movie")
                val v = if (t.isNullOrBlank() || t.equals(x.name, true)) "" else t
                s.setEsTitle(x.id, v); if (v.isNotEmpty()) found = true
            } catch (ex: Exception) { }   // sin internet: se reintenta la próxima vez
        }
        return found
    }

    // Reordena y republica la fila sin tocar la red (cambios locales: abrir, agregar, borrar, marcar vista).
    fun rebuild(c: Context) {
        val s = Store(c)
        val es = buildEntries(s)
        entries = es
        publishRow(c, s, es)
    }

    // Al abrir un título pasa al principio al instante (sin esperar a Stremio) y se actualiza la fila.
    fun touch(c: Context, id: String) {
        val s = Store(c)
        s.markOpened(id)
        if (lastItems.isEmpty()) lastItems = s.loadItems()
        if (lastItems.isEmpty() && s.authKey != null) { try { run(c) } catch (e: Exception) { rebuild(c) }; return }
        rebuild(c)
    }

    fun run(c: Context, early: (() -> Unit)? = null): String {
        val s = Store(c)
        val key = s.authKey ?: return "Falta iniciar sesión"
        val appc = c.applicationContext
        Tmdb.linkOf = { id -> Store(appc).link(id)?.let { v -> v.substring(1).toIntOrNull()?.let { n -> n to (v[0] == 't') } } }   // v51
        val lib = Stremio.inProgress(key)
        val hid = s.hidden()
        val tk = s.tmdbKey
        val base = lib.items.filter { it.last > hid.optLong(it.id, -1) }
        // Pasada 1 (rápida): solo con los años que ya se conocen. Se muestra enseguida.
        val first = base.map { x ->
            if (x.year.isNotBlank()) x
            else { val y = s.yearCache(x.id); if (y.isNullOrBlank()) x else Item(x.id, x.name, x.type, x.poster, x.videoId, x.offset, x.duration, x.last, y) }
        }
        lastItems = first
        s.saveItems(first)
        entries = buildEntries(s)
        early?.invoke()
        // Pasada 2 (lenta): completa los años que faltan desde TMDB (hasta 25 por vez) y los recuerda.
        var pedidos = 0
        var cambio = false
        var list = first.map { x ->
            if (x.year.isNotBlank() || !x.id.startsWith("tt") || !s.yearCache(x.id).isNullOrBlank() || s.yearMissRecent(x.id) || tk.isNullOrBlank() || pedidos >= 25) x
            else {
                pedidos++
                val y = try { Tmdb.yearForImdb(tk, x.id, x.type != "movie") } catch (e: Exception) { null }
                if (y != null) { if (y.isBlank()) s.setYearMiss(x.id) else s.setYearCache(x.id, y) }
                if (y.isNullOrBlank()) x else { cambio = true; Item(x.id, x.name, x.type, x.poster, x.videoId, x.offset, x.duration, x.last, y) }
            }
        }
        if (cambio) { lastItems = list; s.saveItems(list) }
        // Pasada 2b (v51): títulos de Stremio que siguen sin año (código que TMDB no relaciona): se buscan por el nombre y se unen solos a TMDB,
        // pero solo si hay UNA única coincidencia exacta del mismo tipo. Hasta 4 por vez; los que no se pudieron se reintentan a los 3 días.
        if (!tk.isNullOrBlank()) {
            var nb = 0; var ch2 = false
            val l2 = list.map { x ->
                if (x.year.isNotBlank() || nb >= 4 || s.nameMissRecent(x.id)) x
                else {
                    nb++
                    var fallo = false
                    val h = try { Tmdb.uniqueByName(tk, x.name, x.type != "movie") } catch (e: Exception) { fallo = true; null }
                    if (h == null) { if (!fallo) s.setNameMiss(x.id); x }
                    else { s.setLink(x.id, h.id, h.tv); if (h.year.isNotBlank()) s.setYearCache(x.id, h.year); ch2 = true; Item(x.id, x.name, x.type, x.poster, x.videoId, x.offset, x.duration, x.last, h.year) }
                }
            }
            if (ch2) { list = l2; lastItems = list; s.saveItems(list) }
        }
        // Pasada 3: carátulas en castellano (hasta 40 por vez, se recuerdan). Solo si está activado y hay clave de TMDB.
        if (s.postersEs && !tk.isNullOrBlank()) {
            var n = 0; var ch = false
            for (x in (list + manualItems(s))) {
                if (n >= 40) break
                if (s.posterEsCache(x.id) != null) continue
                n++
                try { val u = Tmdb.posterEs(tk, x.id, x.type != "movie"); s.setPosterEsCache(x.id, u); if (u.isNotBlank()) ch = true } catch (e: Exception) { }
            }
        }
        try { checkBands(s, list + manualItems(s)) } catch (e: Exception) { }
        try { checkPosters(s, manualItems(s)) } catch (e: Exception) { }   // v49: ¿TMDB ya tiene carátula de los títulos que no la tenían?
        val es = buildEntries(s)
        entries = es
        val msg = "Biblioteca: ${lib.total}. A medias: ${list.size}." + publishRow(c, s, es)
        try {
            c.contentResolver.delete(TvContractCompat.WatchNextPrograms.CONTENT_URI, null, null)
            for (x in list.take(20)) {
                val b = WatchNextProgram.Builder()
                    .setType(if (x.type == "movie") TvContractCompat.WatchNextPrograms.TYPE_MOVIE else TvContractCompat.WatchNextPrograms.TYPE_CLIP)
                    .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                    .setLastEngagementTimeUtcMillis(x.last).setTitle(x.name).setInternalProviderId(x.id)
                    .setLastPlaybackPositionMillis(x.offset.toInt())
                    .setPosterArtAspectRatio(TvContractCompat.WatchNextPrograms.ASPECT_RATIO_2_3)
                    .setIntent(cardIntent(c, Entry(x, "C", x.name, x.name)))
                if (x.duration > 0) b.setDurationMillis(x.duration.toInt())
                x.poster?.let { p -> b.setPosterArtUri(Uri.parse(p)) }
                c.contentResolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, b.build().toContentValues())
            }
        } catch (e: Exception) { }
        return msg
    }
}
