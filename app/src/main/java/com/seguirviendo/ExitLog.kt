package com.seguirviendo

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale

// v53: registro de cierres. Guarda por qué Android cerró la app (si lo informa: Android 11 o más) y dónde estaba justo antes.
object ExitLog {
    private fun p(c: Context) = c.getSharedPreferences("xlg", 0)
    private val fmt get() = SimpleDateFormat("dd/MM HH:mm", Locale("es", "AR"))

    // Anota dónde está el usuario y cuánta memoria usa la app (se mira al volver a abrir si hubo un cierre).
    fun screen(c: Context, what: String) {
        try {
            val rt = Runtime.getRuntime()
            val used = (rt.totalMemory() - rt.freeMemory()) / 1048576; val max = rt.maxMemory() / 1048576
            p(c).edit().putString("scr", "$what · app $used/$max MB").putLong("scrT", System.currentTimeMillis()).apply()
        } catch (e: Throwable) { }
    }

    fun note(c: Context, text: String) { try { add(c, System.currentTimeMillis(), text) } catch (e: Throwable) { } }

    private fun add(c: Context, t: Long, text: String) {
        val a = try { JSONArray(p(c).getString("log", "[]")) } catch (e: Exception) { JSONArray() }
        val out = JSONArray(); out.put(JSONObject().put("t", t).put("x", text))
        for (i in 0 until minOf(a.length(), 11)) out.put(a.get(i))
        p(c).edit().putString("log", out.toString()).apply()
    }

    private fun name(r: Int): String = when (r) {
        1 -> "la app se cerró sola"
        2 -> "señal del sistema"
        3 -> "FALTA DE MEMORIA"
        4 -> "error de la app"
        5 -> "error nativo (navegador o sistema)"
        6 -> "app colgada (no respondía)"
        7 -> "falló al iniciar"
        8 -> "cambio de permisos"
        9 -> "uso excesivo de recursos"
        10 -> "cerrada por el usuario"
        11 -> "detenida por el usuario"
        12 -> "murió algo de lo que depende"
        14 -> "congelada por el sistema"
        15 -> "cambió el estado de la app"
        16 -> "se actualizó la app"
        else -> "otro motivo ($r)"
    }

    // Al arrancar la app (antes de que nada pise "scr"): pide a Android los últimos cierres y guarda los nuevos.
    fun readOld(c: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val list = am.getHistoricalProcessExitReasons(c.packageName, 0, 8).sortedBy { it.timestamp }
            val seen = p(c).getLong("seen", 0L)
            var newest = seen
            val scr = p(c).getString("scr", "") ?: ""; val scrT = p(c).getLong("scrT", 0L)
            for ((k, e) in list.withIndex()) {
                if (e.timestamp <= seen) continue
                var tx = name(e.reason)
                tx += if (e.importance <= 125) " · estaba en pantalla" else " · estaba en segundo plano"
                val d = e.description
                if (!d.isNullOrBlank()) tx += " · " + d.take(60)
                if (k == list.size - 1 && scr.isNotBlank() && scrT in 1..e.timestamp) tx += " · última pantalla: $scr"
                add(c, e.timestamp, tx)
                if (e.timestamp > newest) newest = e.timestamp
            }
            if (newest > seen) p(c).edit().putLong("seen", newest).apply()
        } catch (e: Throwable) { }
    }

    fun report(c: Context): List<String> {
        val out = ArrayList<String>()
        try {
            val a = JSONArray(p(c).getString("log", "[]"))
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); out.add(fmt.format(java.util.Date(o.getLong("t"))) + " · " + o.getString("x")) }
        } catch (e: Throwable) { }
        return out
    }
}
