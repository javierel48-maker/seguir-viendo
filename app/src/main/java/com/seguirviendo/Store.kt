package com.seguirviendo
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class Store(private val c: Context) {
    private val p = c.getSharedPreferences("s", 0)
    var authKey: String?
        get() = p.getString("k", null)
        set(v) { p.edit().putString("k", v).apply() }
    var channelId: Long
        get() = p.getLong("c", -1)
        set(v) { p.edit().putLong("c", v).apply() }
    var asked: Boolean
        get() = p.getBoolean("a", false)
        set(v) { p.edit().putBoolean("a", v).apply() }
    fun opened(): JSONObject = JSONObject(p.getString("o", "{}")!!)
    fun markOpened(id: String) { p.edit().putString("o", opened().put(id, System.currentTimeMillis()).toString()).apply() }
    var tmdbKey: String?
        get() = p.getString("tk", null)
        set(v) { p.edit().putString("tk", v).apply() }
    fun saveItems(list: List<Item>) {
        val a = JSONArray()
        for (x in list) a.put(JSONObject().put("id", x.id).put("name", x.name).put("type", x.type).put("poster", x.poster ?: "")
            .put("video", x.videoId ?: "").put("off", x.offset).put("dur", x.duration).put("last", x.last).put("yr", x.year))
        p.edit().putString("li", a.toString()).apply()
    }
    fun loadItems(): List<Item> {
        val out = ArrayList<Item>()
        try {
            val a = JSONArray(p.getString("li", "[]")!!)
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Item(o.getString("id"), o.optString("name"), o.optString("type"), o.optString("poster").takeIf { it.isNotBlank() },
                    o.optString("video").takeIf { it.isNotBlank() }, o.optLong("off"), o.optLong("dur"), o.optLong("last"), o.optString("yr")))
            }
        } catch (e: Exception) { }
        return out
    }
    // Títulos en español (TMDB): "" = no hay uno distinto; null = todavía no se buscó.
    fun esTitle(id: String): String? = c.getSharedPreferences("es_titles", 0).let { if (it.contains(id)) it.getString(id, "") else null }
    fun setEsTitle(id: String, v: String) { c.getSharedPreferences("es_titles", 0).edit().putString(id, v).apply() }
    fun yearCache(id: String): String? = JSONObject(p.getString("ym", "{}")!!).let { if (it.has(id)) it.getString(id) else null }
    fun setYearCache(id: String, y: String) { p.edit().putString("ym", JSONObject(p.getString("ym", "{}")!!).put(id, y).toString()).apply() }
    fun manual(): JSONArray = JSONArray(p.getString("m", "[]")!!)
    private fun saveManual(a: JSONArray, allowEmpty: Boolean = false) {
        p.edit().putString("m", a.toString()).apply()
        Backup.saveAsync(c.applicationContext, allowEmpty)   // backup automático de lo agregado a mano
    }
    var backupSig: String?
        get() = p.getString("bs", null)
        set(v) { p.edit().putString("bs", v).apply() }
    var pubSig: String
        get() = p.getString("ps", "")!!
        set(v) { p.edit().putString("ps", v).apply() }
    var pubTime: Long
        get() = p.getLong("pt", 0L)
        set(v) { p.edit().putLong("pt", v).apply() }
    // Trakt
    var trClient: String?
        get() = p.getString("trc", null)
        set(v) { p.edit().putString("trc", v).apply() }
    var trSecret: String?
        get() = p.getString("trs", null)
        set(v) { p.edit().putString("trs", v).apply() }
    var trAccess: String?
        get() = p.getString("tra", null)
        set(v) { p.edit().putString("tra", v).apply() }
    var trRefresh: String?
        get() = p.getString("trr", null)
        set(v) { p.edit().putString("trr", v).apply() }
    var trExpires: Long
        get() = p.getLong("tre", 0L)
        set(v) { p.edit().putLong("tre", v).apply() }
    fun addManual(o: JSONObject) {
        val a = manual(); val n = JSONArray()
        for (i in 0 until a.length()) if (a.getJSONObject(i).getString("id") != o.getString("id")) n.put(a.getJSONObject(i))
        n.put(o); saveManual(n)
    }
    fun setManualApp(id: String, pkg: String, label: String, site: String) {
        val a = manual()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.getString("id") != id) continue
            o.put("pkg", pkg).put("label", label)
            if (site.isNotBlank()) o.put("wsite", site) else { o.remove("wsite"); o.remove("wurl"); o.remove("wauto") }
        }
        saveManual(a)
    }
    fun removeManual(id: String) {
        val a = manual(); val n = JSONArray()
        for (i in 0 until a.length()) if (a.getJSONObject(i).getString("id") != id) n.put(a.getJSONObject(i))
        saveManual(n, true)
    }
    // Navegador propio: páginas permitidas y enlace guardado de cada serie.
    fun webSites(): JSONArray = JSONArray(p.getString("ws", "[]")!!)
    fun addWebSite(url: String) {
        val a = webSites()
        for (i in 0 until a.length()) if (a.getString(i) == url) return
        a.put(url); p.edit().putString("ws", a.toString()).apply(); bk()
    }
    fun removeWebSite(idx: Int) {
        val a = webSites(); val n = JSONArray()
        for (i in 0 until a.length()) if (i != idx) n.put(a.getString(i))
        p.edit().putString("ws", n.toString()).apply(); bk()
    }
    // Mis apps: lista que maneja el usuario. l = nombre, k = palabra para detectarla, v = se ofrece en "¿Dónde la vas a ver?".
    fun defaultApps(): JSONArray {
        val a = JSONArray()
        fun add(l: String, k: String, v: Boolean) { a.put(JSONObject().put("l", l).put("k", k).put("v", v)) }
        add("Stremio", "stremio", false); add("Netflix", "netflix", true); add("Flow", "flow", true); add("YouTube", "youtube", true)
        add("Mercado Play", "mercado", true); add("Zoowomaníacos", "zoo", true); add("Downloader", "downloader", false)
        return a
    }
    // v45: Zoomaníacos pasa a llamarse Zoowomaníacos (lista de Mis apps y cajas manuales).
    fun migrateZoo() {
        val ma = p.getString("ma", null)
        if (ma != null && ma.contains("Zoomaníacos")) p.edit().putString("ma", ma.replace("Zoomaníacos", "Zoowomaníacos")).apply()
        val m = p.getString("m", null)
        if (m != null && m.contains("Zoomaníacos")) p.edit().putString("m", m.replace("Zoomaníacos", "Zoowomaníacos")).apply()
    }
    // Drive (v45): dirección del script y clave que escribe el usuario dentro de la app.
    // v47: banda TMDB/Trakt en las cajas incompletas, y qué se sabe de cada una (tm/tr: 1 sí, 0 no, -1 no se sabe).
    // v48: círculos "Falta TMDB" / "Falta Trakt" en las cajas manuales (se pueden sacar desde Más…).
    var stickers: Boolean
        get() = p.getBoolean("stk_falta", true)
        set(v) { p.edit().putBoolean("stk_falta", v).apply(); Backup.saveAsync(c.applicationContext) }
    fun setStickersRaw(v: Boolean) { p.edit().putBoolean("stk_falta", v).apply() }
    // Coincidencias que TMDB encontró para una caja que se agregó sin TMDB: se le pregunta al usuario antes de actualizar.
    private fun sugPrefs() = c.getSharedPreferences("sug", 0)
    fun suggest(id: String): JSONObject? = sugPrefs().getString(id, null)?.let { try { JSONObject(it) } catch (e: Exception) { null } }
    fun setSuggest(id: String, tmdb: Int, tv: Boolean, title: String, year: String, poster: String?) {
        sugPrefs().edit().putString(id, JSONObject().put("t", tmdb).put("tv", tv).put("ti", title).put("y", year).put("po", poster ?: "").put("d", false).toString()).apply()
    }
    fun declineSuggest(id: String) { suggest(id)?.let { sugPrefs().edit().putString(id, it.put("d", true).toString()).apply() } }
    fun clearSuggest(id: String) { sugPrefs().edit().remove(id).apply() }
    fun pendingSuggestions(): List<Pair<String, JSONObject>> {
        val out = ArrayList<Pair<String, JSONObject>>()
        val a = manual()
        for (i in 0 until a.length()) {
            val id = a.getJSONObject(i).optString("id")
            if (!id.startsWith("mx")) continue
            val o = suggest(id) ?: continue
            if (!o.optBoolean("d", false)) out.add(id to o)
        }
        return out
    }
    class Chk(val tm: Int, val tr: Int, val t: Long)
    fun chk(id: String): Chk? {
        val v = c.getSharedPreferences("chk", 0).getString(id, null)?.split(",") ?: return null
        return if (v.size == 3) Chk(v[0].toIntOrNull() ?: -1, v[1].toIntOrNull() ?: -1, v[2].toLongOrNull() ?: 0L) else null
    }
    fun setChk(id: String, tm: Int, tr: Int) { c.getSharedPreferences("chk", 0).edit().putString(id, "$tm,$tr,${System.currentTimeMillis()}").apply() }
    // v49: revisión diaria de carátulas faltantes (hora de la última revisión por caja) y carátula nueva de una caja manual.
    fun posterChecked(id: String): Long = c.getSharedPreferences("pck", 0).getLong(id, 0L)
    fun setPosterChecked(id: String) { c.getSharedPreferences("pck", 0).edit().putLong(id, System.currentTimeMillis()).apply() }
    fun setManualPoster(id: String, poster: String): Boolean {
        val a = manual(); var ok = false
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.getString("id") == id) { o.put("poster", poster); ok = true } }
        if (ok) saveManual(a)
        return ok
    }
    // Una caja manual sin TMDB que ya apareció en TMDB: pasa a tener su código de TMDB, carátula, año y duración.
    fun promoteManual(old: String, nid: String, poster: String, yr: String, rt: Int, tv: Boolean, name: String? = null) {
        val a = manual()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.getString("id") != old) continue
            o.put("id", nid).put("poster", poster).put("type", if (tv) "series" else "movie")
            if (!name.isNullOrBlank()) o.put("name", name)
            if (yr.isNotBlank()) o.put("yr", yr)
            if (rt > 0) o.put("rt", rt)
        }
        saveManual(a)
        val op = opened(); if (op.has(old)) { p.edit().putString("o", op.put(nid, op.get(old)).also { it.remove(old) }.toString()).apply() }
        val mv = moved(); if (mv.has(old)) { val x = mv.get(old); mv.remove(old); p.edit().putString("mv", mv.put(nid, x).toString()).apply() }
        c.getSharedPreferences("chk", 0).edit().remove(old).apply()
        clearSuggest(old)
        val w = watched(old); if (w.length() > 0 && old != nid) { putWatched(nid, w); seenPrefs().edit().remove(old).apply() }
        val ov = posterOverrides(); if (ov.has(old)) { ov.remove(old); p.edit().putString("pov", ov.toString()).apply() }
    }
    fun driveUrl(): String = p.getString("drv_url", "") ?: ""
    fun driveKey(): String = p.getString("drv_key", "") ?: ""
    fun setDrive(u: String, k: String) { p.edit().putString("drv_url", u.trim()).putString("drv_key", k.trim()).apply() }
    // Carátulas (v46): interruptor español/inglés, carátulas en español ya buscadas y las elegidas a mano por caja.
    var postersEs: Boolean
        get() = p.getBoolean("pes", true)
        set(v) { p.edit().putBoolean("pes", v).apply(); Backup.saveAsync(c.applicationContext) }
    fun setPostersEsRaw(v: Boolean) { p.edit().putBoolean("pes", v).apply() }
    fun posterEsCache(id: String): String? = c.getSharedPreferences("pes_cache", 0).let { if (it.contains(id)) it.getString(id, "") else null }
    fun setPosterEsCache(id: String, u: String) { c.getSharedPreferences("pes_cache", 0).edit().putString(id, u).apply() }
    fun posterOverrides(): JSONObject = try { JSONObject(p.getString("pov", "{}")!!) } catch (e: Exception) { JSONObject() }
    fun setPosterOverride(id: String, u: String?) {
        val o = posterOverrides()
        if (u.isNullOrBlank()) o.remove(id) else o.put(id, u)
        p.edit().putString("pov", o.toString()).apply(); Backup.saveAsync(c.applicationContext)
    }
    fun setPosterOverrideRaw(id: String, u: String) { p.edit().putString("pov", posterOverrides().put(id, u).toString()).apply() }
    // Años que TMDB no encontró: se vuelve a probar a los 3 días (antes quedaba "sin año" para siempre).
    fun yearMissRecent(id: String): Boolean = c.getSharedPreferences("ymiss", 0).getLong(id, 0L) > System.currentTimeMillis() - 3 * 24 * 3600 * 1000L
    fun setYearMiss(id: String) { c.getSharedPreferences("ymiss", 0).edit().putLong(id, System.currentTimeMillis()).apply() }
    // v51: títulos de Stremio unidos solos a TMDB por el nombre (id de Stremio -> "m123" película / "t123" serie), y los que no se pudieron unir (se reintenta a los 3 días).
    fun link(id: String): String? = c.getSharedPreferences("lnk", 0).getString(id, null)
    fun setLink(id: String, tmdb: Int, tv: Boolean) { c.getSharedPreferences("lnk", 0).edit().putString(id, (if (tv) "t" else "m") + tmdb).apply() }
    fun nameMissRecent(id: String): Boolean = c.getSharedPreferences("nmiss", 0).getLong(id, 0L) > System.currentTimeMillis() - 3 * 24 * 3600 * 1000L
    fun setNameMiss(id: String) { c.getSharedPreferences("nmiss", 0).edit().putLong(id, System.currentTimeMillis()).apply() }
    // v51: de qué caja de Stremio salió una caja manual (para poder volver a Stremio) y quitar el escondido para siempre.
    fun origin(manualId: String): String? = c.getSharedPreferences("org", 0).getString(manualId, null)
    // v52: nombre con el que se busca esta caja en las páginas (editable). Vacío = el nombre de la caja sin puntuación rara.
    fun searchName(id: String): String? = c.getSharedPreferences("snm", 0).getString(id, null)?.takeIf { it.isNotBlank() }
    fun setSearchName(id: String, n: String) { c.getSharedPreferences("snm", 0).edit().putString(id, n.trim()).apply() }
    fun setOrigin(manualId: String, stremioId: String) { c.getSharedPreferences("org", 0).edit().putString(manualId, stremioId).apply() }
    fun clearOrigin(manualId: String) { c.getSharedPreferences("org", 0).edit().remove(manualId).apply() }
    fun unhide(id: String) { p.edit().putString("h", hidden().also { it.remove(id) }.toString()).apply(); bk() }
    fun myApps(): JSONArray {
        val a = try { JSONArray(p.getString("ma", null) ?: return defaultApps()) } catch (e: Exception) { return defaultApps() }
        var hasDl = false
        for (i in 0 until a.length()) if (a.getJSONObject(i).optString("k") == "downloader") hasDl = true
        if (!hasDl) a.put(JSONObject().put("l", "Downloader").put("k", "downloader").put("v", false))   // Downloader siempre va
        return a
    }
    fun setMyApps(a: JSONArray) { p.edit().putString("ma", a.toString()).apply(); bk() }
    fun mergeMyApps(b: JSONArray): Int {
        val a = myApps(); val have = HashSet<String>()
        for (i in 0 until a.length()) have.add(a.getJSONObject(i).optString("k"))
        var n = 0
        for (i in 0 until b.length()) { val o = b.getJSONObject(i); if (o.optString("k") !in have) { a.put(o); n++ } }
        if (n > 0) setMyApps(a)
        return n
    }
    // Páginas temporales: valen 7 días y no entran en el backup hasta que las confirmás.
    fun tempSites(): JSONObject {
        val o = JSONObject(p.getString("wst", "{}")!!)
        val now = System.currentTimeMillis(); var ch = false
        for (k in o.keys().asSequence().toList()) if (o.optLong(k) < now) { o.remove(k); ch = true }
        if (ch) p.edit().putString("wst", o.toString()).apply()
        return o
    }
    fun addTempSite(url: String) {
        if (webSites().let { a -> (0 until a.length()).any { a.getString(it) == url } }) return
        val o = tempSites(); o.put(url, System.currentTimeMillis() + 7L * 86400000L)
        p.edit().putString("wst", o.toString()).apply()
    }
    fun isTempHost(host: String): Boolean { val o = tempSites(); return o.keys().asSequence().any { WebUtil.host(it) == host } }
    fun confirmTempHost(host: String): Boolean {
        val o = tempSites(); var url = ""
        for (k in o.keys().asSequence().toList()) if (WebUtil.host(k) == host) { url = k; o.remove(k) }
        if (url.isEmpty()) return false
        p.edit().putString("wst", o.toString()).apply(); addWebSite(url); return true
    }
    fun setWebLink(id: String, url: String, auto: Boolean = false) {
        val a = manual()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.getString("id") == id) { o.put("wurl", url); o.put("wauto", auto) } }
        saveManual(a)
    }
    fun setInfo(id: String, rt: Int, yr: String) {
        val a = manual()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.getString("id") == id) o.put("rt", rt).put("yr", yr) }
        saveManual(a)
    }
    fun updateEpisode(id: String, season: Int, episode: Int) {
        val a = manual()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.getString("id") == id) { o.put("s", season).put("e", episode).put("last", System.currentTimeMillis()) } }
        saveManual(a)
    }
    // Capítulo siguiente (según Trakt) de una serie manual; s=0 lo borra. Devuelve true si algo cambió.
    fun setNext(id: String, tid: Int, s: Int, e: Int, left: Int = -1): Boolean {
        val a = manual(); var changed = false
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.getString("id") != id) continue
            if (tid > 0 && o.optInt("tid", 0) != tid) { o.put("tid", tid); changed = true }
            if (s > 0 && e > 0) { if (o.optInt("s", 0) != s || o.optInt("e", 0) != e) { o.put("s", s).put("e", e); changed = true } }
            else if (o.has("s") || o.has("e")) { o.remove("s"); o.remove("e"); changed = true }
            if (left >= 0) { if (o.optInt("left", -1) != left) { o.put("left", left); changed = true } }
            else if (o.has("left")) { o.remove("left"); changed = true }
        }
        if (changed) saveManual(a)
        return changed
    }
    // Capítulos que faltan de las series de Stremio (según Trakt), con la hora de la consulta.
    fun leftJson(): JSONObject = try { JSONObject(p.getString("lc", "{}")!!) } catch (e: Exception) { JSONObject() }
    fun leftWatched(id: String): Long = leftJson().optJSONObject(id)?.optLong("w", 0L) ?: 0L
    // Posiciones movidas a mano: id -> "fecha de último visto" inventada, que vale hasta que lo vuelvas a ver.
    fun moved(): JSONObject = try { JSONObject(p.getString("mv", "{}")!!) } catch (e: Exception) { JSONObject() }
    fun setMoved(id: String, v: Long, r: Long) { p.edit().putString("mv", moved().put(id, JSONObject().put("v", v).put("r", r)).toString()).apply(); bk() }
    fun setMovedRaw(id: String, o: JSONObject) { p.edit().putString("mv", moved().put(id, o).toString()).apply(); bk() }
    fun clearMoved(id: String) { val j = moved(); j.remove(id); p.edit().putString("mv", j.toString()).apply(); bk() }
    fun leftFor(id: String): Int = try { JSONObject(p.getString("lc", "{}")!!).optJSONObject(id)?.optInt("n", -1) ?: -1 } catch (e: Exception) { -1 }
    fun leftAge(id: String): Long = try {
        val t = JSONObject(p.getString("lc", "{}")!!).optJSONObject(id)?.optLong("t", 0L) ?: 0L
        if (t == 0L) Long.MAX_VALUE else System.currentTimeMillis() - t
    } catch (e: Exception) { Long.MAX_VALUE }
    fun setLeft(id: String, n: Int, lw: Long = 0L) {
        val j = JSONObject(p.getString("lc", "{}")!!)
        p.edit().putString("lc", j.put(id, JSONObject().put("n", n).put("t", System.currentTimeMillis()).put("w", lw)).toString()).apply()
    }
    fun hidden(): JSONObject = JSONObject(p.getString("h", "{}")!!)
    fun hide(id: String) { p.edit().putString("h", hidden().put(id, System.currentTimeMillis()).toString()).apply(); bk() }
    // Capítulos marcados como vistos con el botón "Visto" del navegador (por caja).
    private fun seenPrefs() = c.getSharedPreferences("seen_ep", 0)
    fun watched(id: String): JSONArray = try { JSONArray(seenPrefs().getString(id, "[]")) } catch (e: Exception) { JSONArray() }
    fun watchedAll(): JSONObject { val o = JSONObject(); for ((k, v) in seenPrefs().all) try { o.put(k, JSONArray(v as String)) } catch (e: Exception) { }; return o }
    private fun putWatched(id: String, a: JSONArray) { seenPrefs().edit().putString(id, a.toString()).apply() }
    fun isWatched(id: String, key: String): Boolean { val a = watched(id); for (i in 0 until a.length()) if (a.getString(i) == key) return true; return false }
    fun addWatched(id: String, key: String) {
        if (isWatched(id, key)) return
        val a = watched(id); a.put(key)
        val n = JSONArray(); for (i in maxOf(0, a.length() - 400) until a.length()) n.put(a.getString(i))
        putWatched(id, n); bk()
    }
    fun removeWatched(id: String, key: String) {
        val a = watched(id); val n = JSONArray()
        for (i in 0 until a.length()) if (a.getString(i) != key) n.put(a.getString(i))
        putWatched(id, n); bk()
    }
    fun mergeWatched(id: String, extra: JSONArray): Int {
        var n = 0; val a = watched(id)
        val have = HashSet<String>(); for (i in 0 until a.length()) have.add(a.getString(i))
        for (i in 0 until extra.length()) if (extra.getString(i) !in have) { a.put(extra.getString(i)); n++ }
        if (n > 0) putWatched(id, a)
        return n
    }
    fun setHiddenRaw(id: String, t: Long) { p.edit().putString("h", hidden().put(id, t).toString()).apply() }
    private fun bk() { Backup.saveAsync(c.applicationContext) }
}
