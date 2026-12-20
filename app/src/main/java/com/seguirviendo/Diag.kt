package com.seguirviendo
import android.content.Context
import android.os.Process
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicInteger

// Diagnóstico de arranque: anota en qué segundo (desde que arrancó la app) pasó cada paso. Se ve en Más… → Diagnóstico de arranque.
object Diag {
    private var started = false
    private val marks = ArrayList<String>()
    private val covers = AtomicInteger(0)
    val ledgeNs = java.util.concurrent.atomic.AtomicLong(0)   // v51: suma de lo que tardó en dibujarse cada repisa con sus sombras
    @Volatile private var cold = true   // v51: los pasos finos solo se anotan en el primer arranque del proceso, hasta la primera sincronización terminada

    @Synchronized
    fun mark(c: Context, name: String) {
        val sinceStart = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
        if (!started) {   // proceso nuevo: arranca una lista nueva
            started = true; marks.clear(); covers.set(0)
            val up = (SystemClock.elapsedRealtime() - sinceStart) / 1000
            marks.add("El aparato llevaba ${up}s encendido cuando se abrió la app")
        }
        if (marks.size < 80) marks.add(String.format("%5.1fs  %s", sinceStart / 1000.0, name))
        c.applicationContext.getSharedPreferences("s", 0).edit().putString("dg", marks.joinToString("\n")).apply()
        if (name == "sincronización terminada") cold = false
    }

    // v51: paso fino del arranque (solo en el primer arranque; después no llena la lista).
    fun detail(c: Context, name: String) { if (cold) mark(c, "· $name") }

    fun cover(c: Context) {
        val n = covers.incrementAndGet()
        if (n == 1) mark(c, "primera portada en pantalla")
        else if (n == 9) mark(c, "9 portadas en pantalla")
    }

    fun report(c: Context): String = c.getSharedPreferences("s", 0).getString("dg", null) ?: "Todavía no hay datos. Cerrá la app, volvela a abrir y mirá de nuevo."
}
