package com.seguirviendo

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// v51: listas largas en 3 columnas (se ven enteras en una sola foto). Si hay un click, cada renglón se puede elegir con las flechas.
object Cols {
    fun view(c: Context, lines: List<String>, onClick: ((Int) -> Unit)? = null): View {
        val d = c.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val per = maxOf(1, (lines.size + 2) / 3)
        val sp = if (per > 24) 10f else if (per > 18) 12f else 14f
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(4), dp(8), dp(4)) }
        for (col in 0 until 3) {
            val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            for (i in col * per until minOf(lines.size, (col + 1) * per)) {
                val tv = TextView(c).apply {
                    text = lines[i]; textSize = sp; setTextColor(Color.WHITE); setPadding(dp(6), dp(3), dp(6), dp(3)); maxLines = 4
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
            row.addView(box, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = if (col < 2) dp(8) else 0 })
        }
        return ScrollView(c).apply { addView(row) }   // si aun así no entra, se puede bajar
    }
}
