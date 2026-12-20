package com.seguirviendo
import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Google Drive (script propio del usuario, v3): marcar versión segura (APK + zip + backup), listar/borrar versiones guardadas
// y backup automático de los datos (un archivo por día en la carpeta "Javi Videoclub - Backup", se conservan los últimos 5).
object Drive {
    class Saved(val version: String, val files: List<String>)
    class Listing(val versions: List<Saved>, val backups: List<String>)

    // Manda un pedido al script. Devuelve el texto de la respuesta (o un mensaje de error que empieza con "No").
    private fun post(c: Context, body: JSONObject, readMs: Int = 120000): String {
        val s = Store(c)
        val url = s.driveUrl(); val key = s.driveKey()
        if (url.isBlank() || key.isBlank()) return "No: primero conectá Drive (Más… → Cuentas y claves → Conectar Drive)."
        return try {
            body.put("key", key)
            val cn = URL(url).openConnection() as HttpURLConnection
            cn.requestMethod = "POST"; cn.doOutput = true; cn.instanceFollowRedirects = true
            cn.connectTimeout = 20000; cn.readTimeout = readMs
            cn.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            cn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            (if (cn.responseCode < 400) cn.inputStream else cn.errorStream)?.bufferedReader()?.readText() ?: ("No: código " + cn.responseCode)
        } catch (e: Exception) { "No pude conectar con Drive: " + (e.message ?: "error") }
    }

    // v51: la versión segura que se muestra en el encabezado ("v40" hasta que marques otra).
    fun safeLabel(c: Context): String = c.getSharedPreferences("drv", 0).getString("safe", null) ?: "v40"
    private fun setSafe(c: Context, v: String) { if (v.isNotBlank()) c.getSharedPreferences("drv", 0).edit().putString("safe", v).apply() }

    // Marca una versión como segura: el script guarda zip + APK + backup en su carpeta.
    fun markSafe(c: Context, version: String): String {
        val txt = post(c, JSONObject().put("version", version).put("backup", Backup.build(c)))
        if (txt.trim().startsWith("OK")) setSafe(c, version)
        return if (txt.trim().startsWith("OK")) "Listo: $version quedó guardada en tu Drive.\n" + txt.trim().removePrefix("OK").trim()
        else if (txt.startsWith("No")) txt else "No se pudo guardar: " + txt.take(200).ifBlank { "sin respuesta" }
    }

    // Versiones seguras y backups automáticos que hay en Drive. null = no se pudo (el motivo queda en `err`).
    @Volatile var err: String = ""
    fun list(c: Context): Listing? {
        val txt = post(c, JSONObject().put("accion", "listar"), 40000).trim()
        if (!txt.startsWith("OK")) { err = if (txt.startsWith("No")) txt else "El script de Drive no respondió bien. ¿Pegaste el script v3 y lo implementaste como nueva versión?"; return null }
        return try {
            val j = JSONObject(txt.removePrefix("OK").trim())
            val vs = ArrayList<Saved>()
            val a = j.optJSONArray("versiones")
            if (a != null) for (i in 0 until a.length()) {
                val o = a.getJSONObject(i); val f = ArrayList<String>()
                val fa = o.optJSONArray("archivos"); if (fa != null) for (k in 0 until fa.length()) f.add(fa.getString(k))
                vs.add(Saved(o.optString("v"), f))
            }
            val bs = ArrayList<String>()
            val ba = j.optJSONArray("backups"); if (ba != null) for (i in 0 until ba.length()) bs.add(ba.getString(i))
            vs.maxByOrNull { it.version.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }?.let { setSafe(c, it.version) }   // v51: la más nueva guardada es la segura
            Listing(vs, bs)
        } catch (e: Exception) { err = "No entendí la respuesta de Drive."; null }
    }

    // Manda la carpeta de esa versión a la papelera de Drive (no se borra para siempre).
    fun delete(c: Context, version: String): String {
        val txt = post(c, JSONObject().put("accion", "borrar").put("version", version), 40000).trim()
        return if (txt.startsWith("OK")) "Listo: " + txt.removePrefix("OK").trim() else if (txt.startsWith("No")) txt else "No se pudo borrar: " + txt.take(200)
    }

    // ---- Backup automático de los datos (solo datos) ----
    private const val EVERY_MS = 30 * 60 * 1000L
    private var busy = false

    fun lastAuto(c: Context): Long = c.getSharedPreferences("drv", 0).getLong("ts", 0L)

    // Se llama al abrir la app y después de cada cambio. Es barato: solo sube si algo cambió y pasaron 30 min desde la última subida.
    // Hay un solo archivo por día (si cambiás más cosas ese día, se actualiza); el script conserva los últimos 5.
    fun autoBackup(c: Context) {
        val s = Store(c)
        if (s.driveUrl().isBlank() || s.driveKey().isBlank()) return
        synchronized(this) { if (busy) return; busy = true }
        try {
            if (s.manual().length() == 0 && s.webSites().length() == 0) return
            val sp = c.getSharedPreferences("drv", 0)
            val sig = Backup.sig(c)
            if (sp.getString("sig", null) == sig) return
            if (System.currentTimeMillis() - sp.getLong("ts", 0L) < EVERY_MS) return
            val ver = try { c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "v" } catch (e: Exception) { "v" }
            val txt = post(c, JSONObject().put("accion", "backup").put("version", ver).put("backup", Backup.build(c)), 60000)
            if (txt.trim().startsWith("OK")) sp.edit().putString("sig", sig).putLong("ts", System.currentTimeMillis()).apply()
        } catch (e: Throwable) { } finally { synchronized(this) { busy = false } }
    }

    fun fmtTs(ts: Long): String = if (ts <= 0L) "todavía no" else SimpleDateFormat("d/M/yyyy HH:mm", Locale("es", "AR")).format(Date(ts))
}
