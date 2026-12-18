package com.seguirviendo
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

// Backup de lo agregado a mano (lo de Stremio se vuelve a leer de la cuenta).
// Se guarda en la carpeta Descargas del aparato, fuera de la memoria privada de la app.
object Backup {
    const val NAME = "javi-videoclub-backup.json"
    class Info(val ts: Long, val count: Int, val manual: JSONArray, val webs: JSONArray = JSONArray(), val moved: JSONObject = JSONObject(), val hidden: JSONObject = JSONObject(), val watched: JSONObject = JSONObject(), val apps: JSONArray = JSONArray(), val doms: JSONObject = JSONObject(), val pov: JSONObject = JSONObject(), val pesOn: Boolean? = null, val stk: Boolean? = null, val appV: Int = 0) {
        val extrasN: Int get() = webs.length() + moved.length() + hidden.length() + watched.length()
    }

    // Dominios que desbloqueaste o bloqueaste a mano en cada página (claves ub_/bk_ de las opciones del navegador).
    fun doms(c: Context): JSONObject {
        val o = JSONObject()
        val sp = c.getSharedPreferences("webopt", 0)
        for ((k, v) in sp.all) if ((k.startsWith("ub_") || k.startsWith("bk_")) && v is Set<*> && v.isNotEmpty()) { val a = JSONArray(); for (x in v) a.put(x.toString()); o.put(k, a) }
        return o
    }

    fun fmt(ts: Long): String = SimpleDateFormat("d/M/yyyy HH:mm", Locale("es", "AR")).format(Date(ts))

    private fun ids(a: JSONArray): Set<String> {
        val out = HashSet<String>()
        for (i in 0 until a.length()) out.add(a.getJSONObject(i).optString("id"))
        return out
    }

    fun parse(text: String?): Info? {
        if (text.isNullOrBlank()) return null
        return try {
            val j = JSONObject(text)
            if (j.optString("app") != "javi-videoclub") return null
            val a = j.getJSONArray("manual")
            Info(j.optLong("ts"), a.length(), a, j.optJSONArray("webSites") ?: JSONArray(), j.optJSONObject("moved") ?: JSONObject(), j.optJSONObject("hidden") ?: JSONObject(), j.optJSONObject("watched") ?: JSONObject(), j.optJSONArray("myApps") ?: JSONArray(), j.optJSONObject("domains") ?: JSONObject(), j.optJSONObject("posterOv") ?: JSONObject(), if (j.has("postersEs")) j.optBoolean("postersEs", true) else null, if (j.has("stickers")) j.optBoolean("stickers", true) else null, j.optInt("appV", 0))
        } catch (e: Exception) { null }
    }

    private fun legacyFile(c: Context) = File(c.getExternalFilesDir(null) ?: c.filesDir, NAME)

    private fun write(c: Context, data: String): Boolean {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val res = c.contentResolver
                val uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                var target: Uri? = null
                res.query(uri, arrayOf(MediaStore.MediaColumns._ID),
                    MediaStore.MediaColumns.DISPLAY_NAME + "=?", arrayOf(NAME), null)?.use { cu ->
                    if (cu.moveToFirst()) target = ContentUris.withAppendedId(uri, cu.getLong(0))
                }
                val t = target
                if (t != null) {
                    try {
                        res.openOutputStream(t, "wt")?.use { it.write(data.toByteArray()) }
                        return true
                    } catch (e: Exception) { }   // el archivo viejo no es nuestro: se crea uno nuevo
                }
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, NAME)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val nu = res.insert(uri, cv) ?: return false
                val os = res.openOutputStream(nu) ?: return false
                os.use { it.write(data.toByteArray()) }
                return true
            }
            legacyFile(c).writeText(data)
            return true
        } catch (e: Exception) { return false }
    }

    // El backup más nuevo que se pueda leer.
    fun find(c: Context): Info? {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val res = c.contentResolver
                val uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val found = ArrayList<Uri>()
                res.query(uri, arrayOf(MediaStore.MediaColumns._ID),
                    MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?", arrayOf("javi-videoclub-backup%"),
                    MediaStore.MediaColumns.DATE_MODIFIED + " DESC")?.use { cu ->
                    while (cu.moveToNext()) found.add(ContentUris.withAppendedId(uri, cu.getLong(0)))
                }
                for (u in found) {
                    val b = try { parse(res.openInputStream(u)?.bufferedReader()?.use { it.readText() }) } catch (e: Exception) { null }
                    if (b != null) return b
                }
                return null
            }
            val f = legacyFile(c)
            return if (f.exists()) parse(f.readText()) else null
        } catch (e: Exception) { return null }
    }

    @Synchronized
    fun save(c: Context, allowEmpty: Boolean = false, force: Boolean = false): String {
        val s = Store(c)
        val items = s.manual()
        val webs = s.webSites(); val mv = s.moved(); val hd = s.hidden(); val wt = s.watchedAll()
        if (items.length() == 0 && webs.length() == 0 && mv.length() == 0 && hd.length() == 0 && wt.length() == 0 && !allowEmpty) return "Sin títulos manuales: no se toca el backup."
        if (s.backupSig == null) {   // instalación nueva: no pisar un backup anterior que todavía no se restauró
            val old = find(c)
            if (old != null && (old.count > 0 || old.extrasN > 0) && ((ids(old.manual) - ids(items)).isNotEmpty() || old.extrasN > webs.length() + mv.length() + hd.length() + wt.length())) return "Hay un backup anterior sin restaurar."
        }
        val sig = items.toString() + webs.toString() + mv.toString() + hd.toString() + wt.toString() + s.myApps().toString() + doms(c).toString() + s.postersEs + s.posterOverrides().toString()
        if (!force && s.backupSig == sig && find(c) != null) return "Backup al día."
        val data = build(c)
        return if (write(c, data)) { s.backupSig = sig; "Backup guardado." } else "No pude guardar el backup."
    }

    // El backup actual como texto (para guardarlo o para compartirlo por Wi-Fi).
    fun build(c: Context): String {
        val s = Store(c)
        val items = s.manual()
        return JSONObject().put("app", "javi-videoclub").put("version", 1).put("ts", System.currentTimeMillis())
            .put("count", items.length()).put("manual", items).put("webSites", s.webSites()).put("moved", s.moved()).put("hidden", s.hidden()).put("watched", s.watchedAll()).put("myApps", s.myApps()).put("domains", doms(c)).put("postersEs", s.postersEs).put("stickers", s.stickers).put("posterOv", s.posterOverrides()).put("appV", curV(c)).toString()
    }

    // Número de versión de la app que está instalada (v50 -> 50) y firma de lo que entra en el backup (para saber si cambió algo).
    fun curV(c: Context): Int = try { Regex("\\d+").find(c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "")?.value?.toIntOrNull() ?: 0 } catch (e: Exception) { 0 }
    fun sig(c: Context): String { val s = Store(c); return s.manual().toString() + s.webSites().toString() + s.moved().toString() + s.hidden().toString() + s.watchedAll().toString() + s.myApps().toString() + doms(c).toString() + s.postersEs + s.posterOverrides().toString() }

    fun saveAsync(c: Context, allowEmpty: Boolean = false) {
        thread { try { save(c, allowEmpty) } catch (e: Exception) { }; try { Drive.autoBackup(c.applicationContext) } catch (e: Throwable) { } }   // v50: y el backup automático a Drive si cambió algo
    }

    // Agrega lo que falte (no borra ni duplica). Devuelve cuántos títulos agregó.
    fun restore(c: Context, b: Info): Int {
        val s = Store(c)
        val have = ids(s.manual())
        var n = 0
        for (i in 0 until b.manual.length()) {
            val o = b.manual.getJSONObject(i)
            if (o.optString("id") in have) continue
            s.addManual(o); n++
        }
        val ws = s.webSites(); val haveW = HashSet<String>()
        for (i in 0 until ws.length()) haveW.add(ws.getString(i))
        for (i in 0 until b.webs.length()) { val u = b.webs.getString(i); if (u !in haveW) { s.addWebSite(u); n++ } }
        val mv = s.moved()
        for (k in b.moved.keys()) if (!mv.has(k)) { s.setMovedRaw(k, b.moved.getJSONObject(k)); n++ }
        val hd = s.hidden()
        for (k in b.hidden.keys()) if (!hd.has(k)) { s.setHiddenRaw(k, b.hidden.getLong(k)); n++ }
        for (k in b.watched.keys()) n += s.mergeWatched(k, b.watched.getJSONArray(k))
        if (b.apps.length() > 0) n += s.mergeMyApps(b.apps)
        val sp = c.getSharedPreferences("webopt", 0)
        for (k in b.doms.keys()) {
            val cur = HashSet<String>(sp.getStringSet(k, emptySet()) ?: emptySet()); val a = b.doms.getJSONArray(k); val before = cur.size
            for (i in 0 until a.length()) cur.add(a.getString(i))
            if (cur.size > before) { sp.edit().putStringSet(k, cur).apply(); n += cur.size - before }
        }
        val ov = s.posterOverrides()
        for (k in b.pov.keys()) if (!ov.has(k)) { s.setPosterOverrideRaw(k, b.pov.getString(k)); n++ }
        if (b.pesOn != null && b.pesOn != s.postersEs) { s.setPostersEsRaw(b.pesOn); n++ }
        if (b.stk != null && b.stk != s.stickers) { s.setStickersRaw(b.stk); n++ }
        return n
    }
}
