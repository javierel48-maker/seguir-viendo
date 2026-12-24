package com.seguirviendo

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// v53: toda lista larga se ve en una ventana casi del ancho de la pantalla, con 1, 2 o 3 columnas según la cantidad, y la letra
// ajustada para que entre sin bajar. Si hay un click, cada renglón se puede elegir con las flechas.
object Cols {
    @JvmField var cur: AlertDialog? = null     // el diálogo de columnas abierto (para cerrarlo al elegir)
    @JvmField var lastN: Int = 0               // cantidad de renglones del último armado

    fun colsFor(lines: List<String>): Int {
        val n = lines.size
        val maxLen = lines.maxOfOrNull { it.length } ?: 0
        var c = if (n <= 7) 1 else if (n <= 14) 2 else 3
        if (c == 3 && maxLen > 46) c = 2
        if (c == 2 && maxLen > 80) c = 1
        return c
    }

    fun view(c: Context, lines: List<String>, onClick: ((Int) -> Unit)? = null): View {
        val dm = c.resources.displayMetrics
        val d = dm.density
        fun dp(v: Int) = (v * d).toInt()
        val n = lines.size; lastN = n
        val cols = colsFor(lines)
        val per = maxOf(1, (n + cols - 1) / cols)
        // altura disponible para los renglones: casi toda la pantalla menos título y botones
        val availDp = (dm.heightPixels * 0.90f) / d - 170f
        val sp = ((availDp / per - 6f) / 1.45f).coerceIn(10f, if (n <= 7) 20f else 18f)
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(4), dp(8), dp(4)) }
        for (col in 0 until cols) {
            val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            for (i in col * per until minOf(n, (col + 1) * per)) {
                val tv = TextView(c).apply {
                    text = lines[i]; textSize = sp; setTextColor(Color.WHITE); setPadding(dp(6), dp(3), dp(6), dp(3)); maxLines = 3
                    if (onClick != null) {
                        isFocusable = true; isClickable = true
                        fun bg(f: Boolean) = GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(if (f) 0x5519E3FF else 0x00000000) }
                        background = bg(false)
                        setOnFocusChangeListener { v, f -> v.background = bg(f) }
                        setOnClickListener { onClick(i) }
                    }
                }
                box.addView(tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            row.addView(box, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = if (col < cols - 1) dp(8) else 0 })
        }
        return ScrollView(c).apply { addView(row) }   // si aun así no entra, se puede bajar
    }

    // Ventana ancha para listas largas (las cortas quedan con el tamaño normal).
    fun widen(a: Activity, d: AlertDialog) {
        try {
            if (lastN > 7) d.window?.setLayout((a.resources.displayMetrics.widthPixels * 0.96f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        } catch (e: Throwable) { }
    }

    // Lista simple para elegir: título, renglones y qué hacer al elegir uno.
    fun pick(a: Activity, title: String, items: Array<String>, neg: String? = "Salir", onNeg: (() -> Unit)? = null, onPick: (Int) -> Unit) {
        val b = AlertDialog.Builder(a).setTitle(title).setColItems(a, items.toList(), onPick)
        if (neg != null) b.setNegativeButton(neg) { _, _ -> onNeg?.invoke() }
        b.showWide(a)
    }
}

fun AlertDialog.Builder.setColItems(a: Activity, items: List<String>, onPick: (Int) -> Unit): AlertDialog.Builder =
    setView(Cols.view(a, items) { i -> Cols.cur?.dismiss(); onPick(i) })

fun AlertDialog.Builder.showWide(a: Activity): AlertDialog {
    val d = create()
    d.show()
    Cols.cur = d
    Cols.widen(a, d)
    return d
}
