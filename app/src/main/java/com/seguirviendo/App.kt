package com.seguirviendo
import android.app.Application
import java.io.PrintWriter
import java.io.StringWriter

// v47b: si la app se rompe en cualquier hilo, guarda el texto del error; la próxima vez que se abre lo muestra en pantalla.
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
                getSharedPreferences("crash", 0).edit().putString("t", "Hilo: ${t.name}\n" + sw.toString().take(5000)).commit()
            } catch (x: Throwable) { }
            old?.uncaughtException(t, e)
        }
    }
}
