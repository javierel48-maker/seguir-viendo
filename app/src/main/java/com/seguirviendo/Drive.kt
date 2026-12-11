package com.seguirviendo
import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// Marca una versión como segura: manda el backup al script de Google Drive, que guarda zip + APK + backup.
object Drive {
    fun markSafe(c: Context, version: String): String {
        val s = Store(c)
        val url = s.driveUrl(); val key = s.driveKey()
        if (url.isBlank() || key.isBlank()) return "Primero conectá Drive (Más… → Conectar Drive)."
        return try {
            val body = JSONObject().put("key", key).put("version", version).put("backup", Backup.build(c)).toString()
            val cn = URL(url).openConnection() as HttpURLConnection
            cn.requestMethod = "POST"; cn.doOutput = true; cn.instanceFollowRedirects = true
            cn.connectTimeout = 20000; cn.readTimeout = 120000
            cn.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            cn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val txt = (if (cn.responseCode < 400) cn.inputStream else cn.errorStream)?.bufferedReader()?.readText() ?: ""
            if (txt.trim().startsWith("OK")) "Listo: $version quedó guardada en tu Drive.\n" + txt.trim().removePrefix("OK").trim()
            else "No se pudo guardar: " + txt.take(200).ifBlank { "código " + cn.responseCode }
        } catch (e: Exception) { "No pude conectar con Drive: " + (e.message ?: "error") }
    }
}
