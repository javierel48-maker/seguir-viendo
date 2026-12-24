package com.seguirviendo
import android.app.Activity
import android.app.AlertDialog
import android.content.DialogInterface
import android.content.Intent
import android.view.inputmethod.EditorInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import org.json.JSONArray
import android.widget.*
import androidx.work.*
import org.json.JSONObject
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class BmpCache(maxBytes: Int) {
    private val lru = object : android.util.LruCache<String, Bitmap>(maxBytes) { override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount }
    operator fun get(k: String): Bitmap? = lru.get(k)
    operator fun set(k: String, v: Bitmap) { lru.put(k, v) }
    fun clear() { lru.evictAll() }
    fun count(): Int = lru.snapshot().size
    fun maxMb(): Int = lru.maxSize() / 1048576
}

class MainActivity : Activity() {
    private val COLS = 9
    private val MAX = 9 * 50   // 50 estantes de 9 cajas
    private val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
    private val stickerPool = java.util.concurrent.Executors.newFixedThreadPool(2)   // v52: etiquetas dibujadas fuera del hilo principal
    private val sky = 0xFF19E3FF.toInt()
    private val night = 0xFF0B1B4D.toInt()
    private val cream = 0xFFEAF6FF.toInt()
    private val yellow = 0xFFFFD23F.toInt()
    private val orange = 0xFFFF7A1A.toInt()
    private val magenta = 0xFFFF2E93.toInt()
    private val soft = 0xFF8FA3B3.toInt()
    private val MP = ViewGroup.LayoutParams.MATCH_PARENT
    private val WC = ViewGroup.LayoutParams.WRAP_CONTENT

    private lateinit var shelfFrame: LinearLayout
    private lateinit var scroll: ScrollView
    private val ledges = ArrayList<View>()
    private var selIdx = -1
    private lateinit var shelf: LinearLayout
    private lateinit var login: LinearLayout
    private lateinit var go: Button
    private lateinit var btnSearch: Button
    private lateinit var btnAdd: Button
    private lateinit var btnMore: Button
    private lateinit var btnApps: Button
    private lateinit var info1: TextView
    private lateinit var info2: TextView
    private lateinit var info3: TextView
    private lateinit var bar: ProgressBar
    private var statusMsg = ""
    private var moving: String? = null
    private var movePrev: String? = null
    private var syncing = false
    private var localPending = false
    private var sig = ""
    private val covers = ArrayList<View>()
    private lateinit var counter: TvCounter
    // v53: carátulas en memoria con tope (1/8 de la memoria que el sistema le deja a la app); si falta memoria se sueltan solas.
    private val cache = BmpCache(maxOf(8 * 1048576L, Runtime.getRuntime().maxMemory() / 8L).toInt())

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun tv(t: CharSequence, sp: Float, color: Int, bold: Boolean = false, italic: Boolean = false) = TextView(this).apply {
        text = t; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color)
        setTypeface(Typeface.defaultFromStyle(if (bold && italic) Typeface.BOLD_ITALIC else if (bold) Typeface.BOLD else if (italic) Typeface.ITALIC else Typeface.NORMAL))
    }
    private fun neon(b: TextView, color: Int) {
        fun bg(f: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(30).toFloat(); setColor(if (f) 0xFFFFD23F.toInt() else night); setStroke(dp(if (f) 3 else 2), if (f) 0xFFFFFFFF.toInt() else color)
        }
        b.background = bg(false); b.isFocusable = true; b.isClickable = true; b.isAllCaps = false
        b.setTextColor(cream); b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); b.setPadding(dp(14), dp(6), dp(14), dp(6))
        b.setTypeface(Typeface.defaultFromStyle(Typeface.ITALIC))
        b.setOnFocusChangeListener { v, f -> v.background = bg(f); (v as? TextView)?.setTextColor(if (f) 0xFF140A28.toInt() else cream) }
    }

    // v47b: si algo se rompe al arrancar, en vez de cerrarse la app muestra el texto del error (para sacarle una foto).
    private fun traceOf(t: Throwable): String { val sw = java.io.StringWriter(); t.printStackTrace(java.io.PrintWriter(sw)); return sw.toString().take(5000) }
    private fun crashScreen(txt: String) {
        val tvv = TextView(this).apply { text = "ERROR (sacale una foto):\n\n" + txt; textSize = 13f; setTextColor(0xFFFFFFFF.toInt()); setPadding(dp(24), dp(16), dp(24), dp(16)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(0xFF300000.toInt()); addView(tvv) })
    }
    private var crashShown = false
    override fun onCreate(b: Bundle?) {
        val cp = getSharedPreferences("crash", 0)
        val prev = cp.getString("t", null)
        if (prev != null) { super.onCreate(b); cp.edit().remove("t").commit(); crashShown = true; crashScreen("Error de la vez anterior:\n" + prev); return }
        try { onCreate2(b) } catch (t: Throwable) { crashShown = true; try { crashScreen(traceOf(t)) } catch (x: Throwable) { } }
    }
    private fun onCreate2(b: Bundle?) {
        super.onCreate(b)
        Diag.mark(this, "onCreate")
        val s = Store(this)
        s.migrateZoo()
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
        // Encabezado: logo con marco gris + versión chiquita abajo + televisor con el total + botones
        val logoBox = FrameLayout(this).apply {
            setPadding(dp(2), dp(2), dp(2), dp(2))
            background = GradientDrawable().apply { setColor(0xFF9AA0A8.toInt()); cornerRadius = dp(4).toFloat() }
            addView(ImageView(this@MainActivity).apply { setImageResource(R.drawable.banner); scaleType = ImageView.ScaleType.FIT_XY },
                FrameLayout.LayoutParams(dp(110), dp(62)))
        }
        counter = TvCounter(this)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false
            addView(logoBox, LinearLayout.LayoutParams(WC, WC))
            addView(LinearLayout(this@MainActivity).apply {   // v51: versión y, abajo entre paréntesis, la versión segura
                orientation = LinearLayout.VERTICAL
                addView(tv(ver, 11f, sky, true, true))
                addView(tv("(" + Drive.safeLabel(this@MainActivity) + " versión segura)", 8f, soft, false, true))
            }, LinearLayout.LayoutParams(WC, WC).apply { gravity = Gravity.BOTTOM; leftMargin = dp(7); bottomMargin = dp(1) })
            addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(counter, LinearLayout.LayoutParams(dp(113), dp(62)))
            addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f))
        }
        btnSearch = Button(this).apply { text = "Buscar en Stremio" }; neon(btnSearch, magenta)
        btnAdd = Button(this).apply { text = "Agregar manual" }; neon(btnAdd, sky)
        val btnWeb = Button(this).apply { text = "Navegador" }; neon(btnWeb, sky)
        btnWeb.setOnClickListener { openBrowserPicker() }
        btnApps = Button(this).apply { text = "Apps" }; neon(btnApps, yellow)
        btnMore = Button(this).apply { text = "Más…" }; neon(btnMore, orange)
        btnSearch.setOnClickListener { Sync.openStremioSearch(this) }
        btnAdd.setOnClickListener { startAdd() }
        btnMore.setOnClickListener { showMoreMenu() }
        btnApps.setOnClickListener { openAppsDialog() }
        header.addView(btnSearch, LinearLayout.LayoutParams(WC, WC).apply { rightMargin = dp(8) })
        header.addView(btnAdd, LinearLayout.LayoutParams(WC, WC).apply { rightMargin = dp(8) })
        header.addView(btnWeb, LinearLayout.LayoutParams(WC, WC).apply { rightMargin = dp(8) })
        header.addView(btnApps, LinearLayout.LayoutParams(WC, WC).apply { rightMargin = dp(8) })
        header.addView(btnMore)

        shelf = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(18), 0, dp(18), dp(10)) }
        scroll = ScrollView(this).apply { setBackgroundColor(0xFFE3D2AC.toInt()); clipChildren = false; clipToPadding = false; addView(shelf) }
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> updateClip() }
        shelfFrame = LinearLayout(this).apply {
            clipChildren = false; clipToPadding = false
            setBackgroundColor(0xFFCDB88C.toInt()); setPadding(dp(6), dp(6), dp(6), dp(6)); addView(scroll, LinearLayout.LayoutParams(MP, MP))
        }

        val email = EditText(this).apply { hint = "Email de Stremio"; setTextColor(cream); setHintTextColor(soft); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        val pass = EditText(this).apply { hint = "Contraseña"; setTextColor(cream); setHintTextColor(soft); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        go = Button(this).apply { text = "Entrar y sincronizar" }
        go.setOnClickListener { sync(email.text.toString().trim(), pass.text.toString()) }
        login = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(30), dp(20), dp(30), dp(20))
            addView(tv("Iniciá sesión en Stremio para ver tus series y películas a medias.", 16f, cream))
            addView(email); addView(pass); addView(go)
            addView(Button(this@MainActivity).apply { text = "Recuperar desde backup"; setOnClickListener { recoverHelp() } })
        }

        info1 = tv("", 20f, cream, false, true); info2 = tv("", 15f, sky, false, true); info3 = tv("", 15f, yellow, true, true)
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progressTintList = ColorStateList.valueOf(orange); progressBackgroundTintList = ColorStateList.valueOf(0xFF112A70.toInt())
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(info1); addView(info2) }
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.END
            addView(info3); addView(bar, LinearLayout.LayoutParams(dp(170), dp(8)).apply { topMargin = dp(4) })
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply { setColor(night); cornerRadius = dp(8).toFloat(); setStroke(dp(2), sky) }
            addView(left, LinearLayout.LayoutParams(0, WC, 1f)); addView(right)
        }
        val wood = LinearLayout(this).apply { setBackgroundColor(0xFF8B5A2B.toInt()); setPadding(dp(6), dp(6), dp(6), dp(6)); addView(panel, LinearLayout.LayoutParams(MP, WC)) }

        val content = FrameLayout(this).apply {
            clipChildren = false; clipToPadding = false
            addView(shelfFrame, FrameLayout.LayoutParams(MP, MP)); addView(login, FrameLayout.LayoutParams(MP, MP))
        }
        val hasKey = s.authKey != null
        val showShelf = hasKey || s.manual().length() > 0
        login.visibility = if (showShelf) View.GONE else View.VISIBLE
        shelfFrame.visibility = if (showShelf) View.VISIBLE else View.GONE
        info1.text = if (hasKey) "Cargando tu estantería…" else ""

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(night); setPadding(dp(24), dp(8), dp(24), dp(14))
            clipChildren = false; clipToPadding = false
            addView(header, LinearLayout.LayoutParams(MP, dp(66)).apply { bottomMargin = dp(1) })
            addView(content, LinearLayout.LayoutParams(MP, 0, 1f))
            addView(wood, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(8) })
        })
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(net).build())
        Diag.detail(this, "pantalla armada (fin de onCreate)")
        window.decorView.viewTreeObserver.addOnDrawListener(object : android.view.ViewTreeObserver.OnDrawListener {
            var done = false
            override fun onDraw() {
                if (!done) {
                    done = true; Diag.detail(this@MainActivity, "primera imagen dibujada")
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ Diag.mark(this@MainActivity, "· repisas y sombras: ${Diag.ledgeNs.get() / 1000000}ms de dibujo en total") }, 3000)
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        if (crashShown) return
        try { onResume2() } catch (t: Throwable) { crashShown = true; try { crashScreen(traceOf(t)) } catch (x: Throwable) { } }
    }
    private var firstResume = true
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE) {
            try { cache.clear(); Sticker.trim(); ExitLog.note(this, "memoria justa (aviso $level): se soltaron carátulas de la memoria") } catch (e: Throwable) { }
        }
    }

    // v53: líneas de memoria y de cierres anteriores para el Diagnóstico.
    private fun memLines(): List<String> {
        val l = ArrayList<String>()
        try {
            val rt = Runtime.getRuntime()
            l.add("Memoria de la app: usa " + (rt.totalMemory() - rt.freeMemory()) / 1048576 + " de " + rt.maxMemory() / 1048576 + " MB permitidos")
            val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
            val mi = android.app.ActivityManager.MemoryInfo(); am.getMemoryInfo(mi)
            l.add("Memoria del aparato: libres " + mi.availMem / 1048576 + " de " + mi.totalMem / 1048576 + " MB" + (if (mi.lowMemory) " (¡justa!)" else ""))
            l.add("Carátulas en memoria: " + cache.count() + " (tope " + cache.maxMb() + " MB)")
        } catch (e: Throwable) { }
        val cl = ExitLog.report(this)
        l.add("— Cierres anteriores —")
        if (cl.isEmpty()) l.add("ninguno registrado (Android 11 o más lo informa)") else l.addAll(cl)
        return l
    }

    private fun onResume2() {
        ExitLog.screen(this, "estantería")
        Diag.mark(this, "onResume")
        val s = Store(this)
        Diag.detail(this, "onResume: empieza backfillInfo")
        backfillInfo()
        Diag.detail(this, "onResume: backfillInfo listo")
        offerRestoreOnStart(s)
        Diag.detail(this, "onResume: offerRestoreOnStart listo")
        // La lista guardada se muestra sin esperar a la red. v50: la primera vez se arma recién después de dibujar la primera imagen,
        // así la app aparece enseguida (encabezado y estantería) en lugar de quedar en pantalla negra mientras arma las cajas.
        val showSaved: () -> Unit = {
            Diag.detail(this, "showSaved: empieza")
            if (Sync.entries.isEmpty() && (s.authKey != null || s.manual().length() > 0)) Sync.load(this)
            Diag.detail(this, "showSaved: Sync.load listo")
            if (Sync.entries.isNotEmpty()) {
                login.visibility = View.GONE; shelfFrame.visibility = View.VISIBLE; render()
                Diag.mark(this, "lista guardada en pantalla (${Sync.entries.size} cajas)")
            }
        }
        if (firstResume) {
            firstResume = false
            android.os.Handler(android.os.Looper.getMainLooper()).post { try { showSaved() } catch (t: Throwable) { crashShown = true; try { crashScreen(traceOf(t)) } catch (x: Throwable) { } } }
        } else showSaved()
        if (s.authKey != null) sync("", "") else if (s.manual().length() > 0) refreshLocal()
        refreshLastOpened()
        refreshTrakt()
        thread { try { Backup.save(applicationContext) } catch (e: Exception) { }; try { Drive.autoBackup(applicationContext) } catch (e: Throwable) { } }   // backup al abrir (y a Drive si cambió algo)
    }

    // Al volver a la app, actualiza ya el contador de la última serie que abriste (solo esa) y la vuelve a mirar
    // a los 20 s, 1 min y 3 min por si Stremio tarda en avisarle a Trakt. Una consulta liviana cada vez.
    @Volatile private var lastGen = 0
    private fun refreshLastOpened() {
        val o = Store(this).opened()
        var id = ""; var t = 0L
        for (k in o.keys()) { val v = o.optLong(k); if (v > t) { t = v; id = k } }
        if (id.isEmpty() || System.currentTimeMillis() - t > 6 * 3600 * 1000L || !(id.startsWith("tt") || id.startsWith("mt"))) return
        val gen = ++lastGen
        val sid = id
        thread {
            for (d in longArrayOf(0L, 20000L, 60000L, 180000L)) {
                if (d > 0) try { Thread.sleep(d) } catch (e: Exception) { return@thread }
                if (gen != lastGen || isFinishing || isDestroyed) return@thread
                try { if (TraktSync.refreshOne(applicationContext, sid)) { Sync.rebuild(applicationContext); refreshLocal() } } catch (e: Exception) { }
            }
        }
    }

    // Capítulo siguiente, cuántos faltan y cuándo viste algo por última vez (Trakt), en segundo plano.
    @Volatile private var traktBusy = false
    private fun refreshTrakt() {
        if (traktBusy) return
        traktBusy = true
        thread {
            try {
                val ch = TraktSync.refresh(applicationContext)
                var tries = 0
                // Trakt ya sabe lo último que viste y Stremio todavía no: espera y vuelve a leer Stremio para que cambien juntos.
                while (TraktSync.stale(applicationContext) && tries < 2) { Thread.sleep(45000); Sync.run(applicationContext); tries++ }
                if (ch || tries > 0) { Diag.mark(this, "Trakt actualizado"); refreshLocal() }
            } catch (e: Exception) { }
            traktBusy = false
        }
    }

    // Navegación con el control: por posición exacta en la grilla, sin depender de la geometría de Android.
    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        if (crashShown) return super.dispatchKeyEvent(ev)
        if (moving != null) {   // modo "Mover": flechas mueven la caja, OK la suelta, Atrás cancela
            if (ev.action == KeyEvent.ACTION_DOWN) when (ev.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> moveBy(-1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> moveBy(1)
                KeyEvent.KEYCODE_DPAD_UP -> moveBy(-COLS)
                KeyEvent.KEYCODE_DPAD_DOWN -> moveBy(COLS)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> endMove(false)
                KeyEvent.KEYCODE_BACK -> endMove(true)
            }
            return true
        }
        if (ev.action == KeyEvent.ACTION_DOWN && covers.isNotEmpty()) {
            if (ev.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && (btnSearch.isFocused || btnAdd.isFocused || btnApps.isFocused || btnMore.isFocused)) { covers[0].requestFocus(); return true }
            val cur = covers.indexOfFirst { it.isFocused }
            if (cur >= 0) {
                val n = covers.size
                when (ev.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> { covers[maxOf(cur - 1, 0)].requestFocus(); return true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { covers[minOf(cur + 1, n - 1)].requestFocus(); return true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        val t = cur + COLS
                        if (t < n) covers[t].requestFocus() else if (cur / COLS < (n - 1) / COLS) covers[n - 1].requestFocus()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (cur >= COLS) covers[cur - COLS].requestFocus() else btnSearch.requestFocus()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(ev)
    }

    private fun sync(e: String, p: String, attempt: Int = 0) {
        if (e.isBlank() && syncing) return
        syncing = true
        thread {
            val s = Store(this)
            try {
                if (e.isNotBlank()) s.authKey = Stremio.login(e, p)
                if (s.authKey == null) throw Exception("Falta iniciar sesión")
                statusMsg = Sync.run(this) {
                    Diag.mark(this, "Stremio respondió")
                    runOnUiThread { login.visibility = View.GONE; shelfFrame.visibility = View.VISIBLE; render() }   // muestra en cuanto llega lo de Stremio
                }
                Diag.mark(this, "sincronización terminada")
                syncing = false
                runOnUiThread { login.visibility = View.GONE; shelfFrame.visibility = View.VISIBLE; render(); Sync.askRowOnce(this) }
                refreshTrakt()
                if (Sync.fillSpanish(this)) Sync.rebuild(this)   // títulos en español para la fila (en segundo plano, una sola vez por título)
            } catch (x: Exception) {
                syncing = false
                runOnUiThread {
                    statusMsg = "Error: ${x.message}"
                    if (e.isBlank() && s.authKey != null && attempt < 6) {   // seguramente todavía no hay internet: reintenta solo
                        if (Sync.entries.isEmpty()) info1.text = "Esperando internet…"
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ sync("", "", attempt + 1) }, 6000L)
                    } else if (Sync.entries.isEmpty()) showEmpty()
                }
            }
        }
    }

    // Cambios locales (agregar, borrar, marcar vista): reordena y actualiza sin red. Junta varios pedidos seguidos en uno.
    private fun refreshLocal() {
        if (localPending) return
        localPending = true
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            localPending = false
            thread { Sync.rebuild(this); runOnUiThread { login.visibility = View.GONE; shelfFrame.visibility = View.VISIBLE; render() } }
        }, 350L)
    }

    private fun showEmpty() {
        info1.text = if (statusMsg.startsWith("Error")) statusMsg else "No hay nada a medias por ahora. Usá \"Buscar películas\" para agregar."
        info2.text = ""; info3.text = ""; bar.visibility = View.INVISIBLE
    }

    // v48: repisa sin línea; con sombra suave debajo y una sombrita de contacto bajo cada caja.
    private fun ledge(present: List<Boolean>, w: Int, gap: Int) = View(this).apply {
        background = LedgeDrawable(w, gap, present, resources.displayMetrics.density)
        layoutParams = LinearLayout.LayoutParams(MP, dp(17))
    }

    private fun stripU(w: Int) = w * 1.45f * 0.138f / 34f            // tamaño del reloj
    private fun stripH(w: Int) = (38f * stripU(w)).toInt() + dp(3)   // franja negra de abajo: el reloj entra adentro

    // v49: mientras una ventana (menú, "¿Cuál es?", etc.) tiene el foco, la estantería de atrás no se rearma: se deja pendiente
    // y se arma apenas la ventana se cierra. Así no se ve a medio dibujar ni pierde filas con un menú abierto.
    private var pendingRender = false
    private var pendingFocusId: String? = null
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        try {
            if (hasFocus && pendingRender) { pendingRender = false; val f = pendingFocusId; pendingFocusId = null; render(f) }
            else if (hasFocus && ::scroll.isInitialized) { scroll.requestLayout(); scroll.invalidate(); shelf.invalidate() }   // v50: también se vuelve a medir (teclado que achicó la ventana)
        } catch (e: Throwable) { }
    }

    private fun render(focusId: String? = null) {
        if (!hasWindowFocus() && covers.isNotEmpty()) { pendingRender = true; if (focusId != null) pendingFocusId = focusId; return }
        val es = Sync.entries
        val tR0 = SystemClock.elapsedRealtime(); var msBoxes = 0L; var msLedges = 0L
        Diag.detail(this, "render: empieza (${es.size} cajas)")
        counter.set(es)
        val nsig = es.joinToString("|") { it.item.id + it.label + (it.item.videoId ?: "") + it.left + it.item.year + (it.item.poster ?: "") + it.tm + it.tr }
        if (nsig == sig && covers.isNotEmpty()) return   // nada cambió: no se rearma (evita el pestañeo)
        sig = nsig
        shelf.removeAllViews(); covers.clear(); ledges.clear(); selIdx = -1; ledgeSel = -1
        val rows = maxOf(3, (es.size + COLS - 1) / COLS)
        val avail = resources.displayMetrics.widthPixels - dp(48 + 12 + 36 + 8)
        val gap = dp(8)
        val w = minOf(dp(100), (avail - gap * (COLS - 1)) / COLS)
        val h = (w * 1.45f).toInt() + stripH(w) - dp(9)
        for (r in 0 until rows) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false
                gravity = Gravity.BOTTOM or Gravity.START; setPadding(0, if (r == 0) dp(22) else dp(8), 0, 0)
            }
            for (c in 0 until COLS) {
                val i = r * COLS + c
                val lp = LinearLayout.LayoutParams(w, h).apply { rightMargin = if (c < COLS - 1) gap else 0 }
                if (i < es.size) { val tB = SystemClock.elapsedRealtime(); val v = cover(es[i], i, w, h); msBoxes += SystemClock.elapsedRealtime() - tB; covers.add(v); row.addView(v, lp) }
                else row.addView(View(this), lp)   // lugar vacío: no se dibuja ninguna caja
            }
            shelf.addView(row, LinearLayout.LayoutParams(MP, WC)); val tL = SystemClock.elapsedRealtime(); val lg = ledge((0 until COLS).map { r * COLS + it < es.size }, w, gap); ledges.add(lg); shelf.addView(lg); msLedges += SystemClock.elapsedRealtime() - tL
        }
        Diag.detail(this, "render: cajas ${msBoxes}ms, repisas/sombras ${msLedges}ms, total ${SystemClock.elapsedRealtime() - tR0}ms")
        if (es.isEmpty()) showEmpty() else {
            val fi = if (focusId != null) es.indexOfFirst { it.item.id == focusId } else -1
            val k = if (fi >= 0) fi else 0
            covers[k].requestFocus(); showInfo(es[k])
        }
        shelf.post { Diag.detail(this, "render: estantería medida y puesta"); updateClip(); offerSuggestion() }
    }

    private fun coverBg(f: Boolean, mv: Boolean = false) = GradientDrawable().apply {
        cornerRadius = dp(3).toFloat(); setColor(0xFF111111.toInt())
        setStroke(dp(if (f || mv) 4 else 1), if (mv) magenta else if (f) sky else 0xFF1A1A1A.toInt())
    }

    private var topOpen = false   // la caja elegida está en la primera fila: se deja sobresalir por arriba sin esperar al scroll

    private fun select(i: Int) { selIdx = i; updateClip() }

    // v49: la caja elegida está levantada, así que su sombra de apoyo en la repisa desaparece.
    private var ledgeSel = -1
    private fun updateLedgeFocus() {
        ledges.forEachIndexed { r, v ->
            val d = v.background as? LedgeDrawable ?: return@forEachIndexed
            val f = if (ledgeSel >= 0 && ledgeSel / COLS == r) ledgeSel % COLS else -1
            if (d.focused != f) { d.focused = f; v.invalidate() }
        }
    }

    // Las filas de arriba y de abajo se cortan a la mitad en el borde de la madera. Solo con el scroll al principio
    // (primera fila) se deja sobresalir por arriba la caja elegida.
    private fun updateClip() {
        val w = scroll.width; val h = scroll.height
        if (w == 0 || h == 0) return
        scroll.clipBounds = if (scroll.scrollY <= 0 || topOpen) android.graphics.Rect(0, -dp(80), w, h) else android.graphics.Rect(0, 0, w, h)
        covers.forEachIndexed { j, v -> v.alpha = if (j == selIdx || selIdx < 0) 1f else 0.8f }
    }

    // Mantiene a la vista media fila de arriba y de abajo de la caja elegida (da sensación de scroll).
    private fun ensureVisible(v: View) {
        val vh = scroll.height
        if (vh == 0) return
        val y = (v.parent as View).top + v.top
        val up = dp(25) + v.height / 2
        val down = v.height + dp(25) + v.height / 2
        val cur = scroll.scrollY
        var target = cur
        if (y - cur < up) target = maxOf(0, y - up)
        else if (y + down - cur > vh) target = y + down - vh
        topOpen = target <= 0
        updateClip()
        if (target != cur) scroll.smoothScrollTo(0, target)
    }

    private fun cover(e: Entry, idx: Int, w: Int, h: Int): View {
        val x = e.item
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; isFocusable = true; isClickable = true
            setPadding(dp(2), dp(2), dp(2), dp(2)); background = coverBg(false, e.item.id == moving)
            pivotX = w / 2f; pivotY = h.toFloat()   // crece hacia arriba, apoyada en la repisa
        }
        // Caja de tamaño fijo: el afiche va entero (a todo el ancho, sin recortar); lo que sobra abajo es la barra negra.
        // La etiqueta del año y el reloj van encima del borde de abajo, con un margen chico.
        val content = FrameLayout(this).apply { setBackgroundColor(0xFF06101F.toInt()) }
        val posterH = minOf(h - dp(4), ((w - dp(4)) * 1.5f).toInt())
        val area = FrameLayout(this).apply { setBackgroundColor(0xFF2A2F36.toInt()) }
        val img = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        area.addView(img, FrameLayout.LayoutParams(MP, MP))
        val black = x.poster == null   // v49: toda caja sin imagen lleva fondo negro y etiqueta a mano
        if (x.poster != null) poster(x.poster, img)
        else if (black) {
            // caja que no está en TMDB: fondo negro y el nombre en una etiqueta escrita a mano, un poco arriba de la mitad
            area.setBackgroundColor(0xFF000000.toInt())
            val lw = ((w - dp(4)) * 0.86f).toInt(); val lh = (posterH * 0.32f).toInt()
            val lm = Sticker.margin(lh * 2) / 2f
            val nIv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_XY }
            val nGot = Sticker.peekName(x.name, lw * 2, lh * 2)
            if (nGot != null) nIv.setImageBitmap(nGot) else stickerPool.execute { try { val b = Sticker.nameBitmap(x.name, lw * 2, lh * 2); runOnUiThread { nIv.setImageBitmap(b) } } catch (t: Throwable) { } }
            area.addView(nIv,
                FrameLayout.LayoutParams(lw + (2 * lm).toInt(), lh + (2 * lm).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = (posterH * 0.47f - lh / 2f - lm).toInt() })
        }
        else area.addView(tv(x.name, 11f, cream).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(MP, MP))
        val stk = Sync.stk(e)
        if (stk.isNotEmpty()) {   // círculos "Falta TMDB" (arriba a la izquierda) y "Falta Trakt" (arriba a la derecha)
            val d = ((w - dp(4)) * 0.36f).toInt(); val mg = dp(3)
            if (stk.contains('t')) area.addView(CircleView(this, true), FrameLayout.LayoutParams(d, d, Gravity.TOP or Gravity.START).apply { leftMargin = mg; topMargin = mg })
            if (stk.contains('k')) area.addView(CircleView(this, false), FrameLayout.LayoutParams(d, d, Gravity.TOP or Gravity.END).apply { rightMargin = mg; topMargin = mg })
        }
        content.addView(area, FrameLayout.LayoutParams(MP, posterH, Gravity.TOP))
        val bm0 = dp(2)   // margen negro de abajo
        Sync.badgeText(e)?.let { bt ->
            content.addView(LcdView(this, bt, stripU(w)), FrameLayout.LayoutParams(WC, WC, Gravity.END or Gravity.BOTTOM).apply { rightMargin = dp(3); bottomMargin = bm0 })
        }
        run {   // etiqueta de año escrita a mano (siempre del mismo tamaño)
            val sw = (0.318f * w).toInt(); val sh = stripH(w) - (0.04f * w).toInt()
            if (Sticker.parse(x.year) != null) {
                val m = Sticker.margin(sh * 2) / 2f
                val yIv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_XY }
                val yGot = Sticker.peekYear(x.year, sw * 2, sh * 2)
                if (yGot != null) yIv.setImageBitmap(yGot) else stickerPool.execute { try { val b = Sticker.bitmap(x.year, sw * 2, sh * 2); if (b != null) runOnUiThread { yIv.setImageBitmap(b) } } catch (t: Throwable) { } }
                content.addView(yIv,
                    FrameLayout.LayoutParams(sw + (2 * m).toInt(), sh + (2 * m).toInt(), Gravity.START or Gravity.BOTTOM).apply { leftMargin = (0.034f * w - m).toInt(); bottomMargin = bm0 - m.toInt() })
            }
        }
        content.addView(BoxFx(this), FrameLayout.LayoutParams(MP, MP))
        box.addView(content, LinearLayout.LayoutParams(MP, MP))
        box.setOnFocusChangeListener { v, f ->
            v.background = coverBg(f, e.item.id == moving)
            if (f) {
                v.animate().scaleX(1.35f).scaleY(1.35f).translationY(-dp(8).toFloat()).translationZ(dp(12).toFloat()).setDuration(120).start()
                select(idx); ledgeSel = idx; updateLedgeFocus(); showInfo(e); ensureVisible(v)
            } else {
                v.animate().scaleX(1f).scaleY(1f).translationY(0f).translationZ(0f).setDuration(120).start()
                if (ledgeSel == idx) { ledgeSel = -1; updateLedgeFocus() }
            }
        }
        box.setOnClickListener { Sync.open(this, e) }
        box.setOnLongClickListener { showMenu(e); true }
        return box
    }

    private fun showMenu(e: Entry) {
        val manual = e.pkg != null
        val opts = ArrayList<String>(); val acts = ArrayList<() -> Unit>()
        if (manual) {
            if (e.item.type == "movie") { opts.add("Marcar como visto en Trakt"); acts.add { traktMovie(e) } }
            else { opts.add("Capítulos pendientes en Trakt"); acts.add { traktSeries(e) } }
        }
        opts.add("Cambiar dónde la veo"); acts.add { changeWhere(e) }
        if (manual && Store(this).origin(e.item.id) != null) { opts.add("Volver a Stremio"); acts.add { backToStremio(e) } }
        opts.add("Cambiar carátula"); acts.add { changeCover(e) }
        if (manual && Sync.isManualId(e.item.id)) { opts.add("Vincular a TMDB…"); acts.add { linkTmdb(e) } }
        opts.add("Mover"); acts.add { startMove(e) }
        opts.add("Borrar de la estantería"); acts.add { removeEntry(e) }
        opts.add("Salir"); acts.add { }
        AlertDialog.Builder(this).setTitle(e.item.name).setItems(opts.toTypedArray()) { _, w -> acts[w]() }.show()
    }

    // Cambia la app con la que se ve una caja. Manual: cambia el servicio. De Stremio: crea una caja manual y esconde la de Stremio.
    private fun changeWhere(e: Entry) {
        if (e.pkg != null) {
            pickAppFor { pkg, label, site ->
                Store(this).setManualApp(e.item.id, pkg, label, site)
                toast("Ahora se ve en $label"); refreshLocal()
            }
            return
        }
        val key = Store(this).tmdbKey
        if (key.isNullOrBlank()) { askKey { changeWhere(e) }; return }
        val yr = e.item.year.take(4).takeIf { it.length == 4 && it.all { c -> c.isDigit() } }
        thread {
            try {
                var hits = Tmdb.search(key, e.item.name + (if (yr != null) " $yr" else ""))
                if (hits.isEmpty()) hits = Tmdb.search(key, e.item.name)
                runOnUiThread {
                    if (hits.isEmpty()) { toast("No encontré esa película o serie en TMDB"); return@runOnUiThread }
                    val low = e.item.name.lowercase().trim()
                    val same = hits.filter { it.title.lowercase().trim() == low || it.english.lowercase().trim() == low }
                    val tvWanted = e.item.type == "series"
                    val sameType = (if (same.isNotEmpty()) same else hits).filter { it.tv == tvWanted }
                    val byYear = if (yr != null) sameType.filter { it.year == yr } else emptyList()
                    // La caja ya tiene el título: se elige sola la coincidencia; la lista solo sale si no hay forma de saber cuál es.
                    val auto = when {
                        byYear.isNotEmpty() -> byYear[0]
                        sameType.size == 1 -> sameType[0]
                        yr == null && same.isNotEmpty() && same.filter { it.tv == tvWanted }.isNotEmpty() -> same.first { it.tv == tvWanted }
                        else -> null
                    }
                    val apply = { hit: Tmdb.Hit ->
                        pickAppFor { pkg, label, site ->
                            val st = Store(this)
                            st.hide(e.item.id); st.setHiddenRaw(e.item.id, Long.MAX_VALUE)   // v51: escondida para siempre (antes volvía a aparecer sola)
                            if (hit.id >= 0) st.setOrigin((if (hit.tv) "mt" else "mm") + hit.id, e.item.id)   // para poder volver a Stremio
                            addManual(hit, pkg, label, site)
                            toast("Ahora se ve en $label (la de Stremio quedó escondida)")
                        }
                    }
                    if (auto != null) apply(auto) else showHits(hits) { hit -> apply(hit) }
                }
            } catch (x: Exception) { runOnUiThread { toast("Error: ${x.message}") } }
        }
    }

    // ---- Mover una caja (no altera el orden automático: al volver a verla, sube al principio) ----
    private fun startMove(e: Entry) {
        moving = e.item.id
        movePrev = Store(this).moved().optJSONObject(e.item.id)?.toString()
        val i = Sync.entries.indexOfFirst { it.item.id == e.item.id }
        if (i in covers.indices) covers[i].background = coverBg(true, true)
        showInfo(e)
    }

    private fun moveBy(delta: Int) {
        val id = moving ?: return
        val es = Sync.entries
        val cur = es.indexOfFirst { it.item.id == id }
        if (cur < 0) return
        val tgt = (cur + delta).coerceIn(0, es.size - 1)
        if (tgt == cur) return
        val s = Store(this)
        s.setMoved(id, Sync.virtualTime(s, id, tgt), Sync.realTime(s, es[cur].item))
        Sync.load(this)
        render(id)
    }

    private fun endMove(cancel: Boolean) {
        val id = moving ?: return
        val s = Store(this)
        if (cancel) { val pv = movePrev; if (pv != null) s.setMovedRaw(id, JSONObject(pv)) else s.clearMoved(id) }
        moving = null
        Sync.load(this)
        sig = ""
        render(id)
        thread { Sync.rebuild(this) }   // publica el orden nuevo en la fila del inicio
    }

    // v51: una caja manual que salió de una caja de Stremio vuelve a ser la de Stremio (se saca la manual y reaparece la original).
    private fun backToStremio(e: Entry) {
        val st = Store(this); val o = st.origin(e.item.id) ?: return
        AlertDialog.Builder(this).setTitle("Volver a Stremio").setMessage("Se saca esta caja y vuelve la de Stremio (si Stremio todavía la tiene a medias). ¿Seguro?")
            .setPositiveButton("Volver") { _, _ -> st.unhide(o); st.removeManual(e.item.id); st.clearOrigin(e.item.id); sync("", ""); toast("Listo: vuelve la de Stremio") }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun removeEntry(e: Entry) {
        if (e.pkg != null) { Store(this).removeManual(e.item.id); refreshLocal() }
        else { Store(this).hide(e.item.id); sync("", "") }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    // ---- Trakt ----
    private fun needTrakt(): Boolean {
        if (Trakt.connected(Store(this))) return false
        AlertDialog.Builder(this).setTitle("Trakt no está conectado").setMessage("Conectalo una sola vez y queda listo.")
            .setPositiveButton("Conectar ahora") { _, _ -> connectTrakt() }.setNegativeButton("Salir", null).show()
        return true
    }

    private fun connectTrakt() {
        val s = Store(this)
        val id = EditText(this).apply { hint = if (s.trClient.isNullOrBlank()) "Client ID de Trakt" else "Client ID (vacío = el mismo)"; setSingleLine() }.also { okKb(it) }
        val sec = EditText(this).apply { hint = if (s.trSecret.isNullOrBlank()) "Client Secret (si tu app no tiene, dejalo vacío)" else "Client Secret (vacío = el mismo)"; setSingleLine() }.also { okKb(it) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0); addView(id); addView(sec) }
        AlertDialog.Builder(this).setTitle("Conectar Trakt").setView(box)
            .setPositiveButton("Conectar") { _, _ ->
                val a = id.text.toString().trim(); val b = sec.text.toString().trim()
                if (a.isNotEmpty() && a != s.trClient) { s.trClient = a; s.trAccess = null; s.trRefresh = null }
                if (b.isNotEmpty() && b != s.trSecret) { s.trSecret = b; s.trAccess = null; s.trRefresh = null }
                if (Trakt.hasKeys(s)) startDevice() else toast("Falta el Client ID de Trakt")
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun startDevice() {
        val s = Store(this)
        val cancel = java.util.concurrent.atomic.AtomicBoolean(false)
        val holder = arrayOfNulls<AlertDialog>(1)
        thread {
            try {
                val d = Trakt.deviceCode(s)
                runOnUiThread {
                    holder[0] = AlertDialog.Builder(this).setTitle("Conectar Trakt")
                        .setMessage("Desde el celular o la compu entrá a\n${d.url}\ny escribí este código:\n\n${d.userCode}\n\nCuando lo aprobés, esto se cierra solo.")
                        .setNegativeButton("Cancelar") { _, _ -> cancel.set(true) }
                        .setOnCancelListener { cancel.set(true) }.show()
                }
                val err = Trakt.waitForApproval(s, d) { cancel.get() }
                runOnUiThread {
                    holder[0]?.dismiss()
                    if (err == null) toast("Trakt conectado") else if (err != "Cancelado") toast("No se conectó: $err")
                }
            } catch (x: Exception) { runOnUiThread { holder[0]?.dismiss(); toast("Error: ${x.message}") } }
        }
    }

    private fun notFound(e: Entry) {
        AlertDialog.Builder(this).setTitle("No se encontró en Trakt")
            .setMessage("\"${e.item.name}\" todavía no figura en Trakt.\n\n" +
                "Trakt toma sus datos de TMDB y solo importa títulos con información en inglés. Para que aparezca:\n" +
                "1) En themoviedb.org (con tu cuenta gratuita) agregá o completá el título y la descripción en inglés.\n" +
                "2) Esperá hasta 24 horas.\n" +
                "3) Si a las 48 horas no está, pedí que lo vinculen en support.trakt.tv.\n\n" +
                "Cuando aparezca, volvé a elegir la opción desde la caja.")
            .setPositiveButton("Dejarla", null).setNegativeButton("Quitar igual de la estantería") { _, _ -> removeEntry(e) }.show()
    }

    private fun traktMovie(e: Entry) {
        if (needTrakt()) return
        val id = e.item.id.drop(2).toIntOrNull() ?: return
        toast("Registrando en Trakt…")
        thread {
            try {
                val ok = Trakt.markMovie(Store(this), id)
                runOnUiThread { if (ok) { toast("Registrada como vista en Trakt"); try { Store(this).setChk(e.item.id, if (e.tm == 0) 0 else 1, 1) } catch (t: Exception) { }; removeEntry(e) } else notFound(e) }
            } catch (x: Exception) { runOnUiThread { toast("Error: ${x.message}") } }
        }
    }

    private fun traktSeries(e: Entry) {
        if (needTrakt()) return
        val id = e.item.id.drop(2).toIntOrNull() ?: return
        toast("Consultando Trakt…")
        thread {
            try {
                val s = Store(this)
                val tid = Trakt.showId(s, id)
                if (tid == null) { runOnUiThread { notFound(e) } }
                else { val pend = Trakt.pending(s, tid); runOnUiThread { showPending(e, tid, pend) } }
            } catch (x: Exception) { runOnUiThread { toast("Error: ${x.message}") } }
        }
    }

    private fun showPending(e: Entry, tid: Int, pend: List<Trakt.Pending>) {
        if (pend.isEmpty()) {
            AlertDialog.Builder(this).setTitle(e.item.name).setMessage("No te falta ningún capítulo emitido: en Trakt ya figura todo como visto.")
                .setPositiveButton("Quitar de la estantería") { _, _ -> removeEntry(e) }.setNegativeButton("Dejarla", null).show()
            return
        }
        val shown = pend.take(150)
        val names = shown.map { "T${it.season} E${it.number}" + (if (it.title.isNotBlank()) " · ${it.title}" else "") }.toTypedArray()
        val checked = BooleanArray(shown.size)
        val dlg = AlertDialog.Builder(this).setTitle("Sin ver en Trakt: ${pend.size}" + (if (e.left >= 0) " (la estantería dice ${e.left})" else ""))
            .setMultiChoiceItems(names, checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Marcar elegidos") { _, _ ->
                val sel = shown.filterIndexed { i, _ -> checked[i] }
                if (sel.isNotEmpty()) markEps(e, tid, sel, pend.size)
            }
            .setNeutralButton("Marcar todos (${pend.size})") { _, _ -> markEps(e, tid, pend, pend.size) }
            .setNegativeButton("Salir", null).create()
        // izquierda / derecha en la lista: salta directo a los botones de abajo
        dlg.setOnShowListener {
            dlg.listView.setOnKeyListener { _, code, ev ->
                if (ev.action == KeyEvent.ACTION_DOWN && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                    dlg.getButton(DialogInterface.BUTTON_POSITIVE).requestFocus(); true
                } else false
            }
        }
        dlg.show()
    }

    private fun markEps(e: Entry, tid: Int, sel: List<Trakt.Pending>, total: Int) {
        toast("Registrando en Trakt…")
        thread {
            try {
                val n = Trakt.markEpisodes(Store(this), tid, sel)
                val quedan = total - sel.size
                try {
                    val pr = Trakt.progress(Store(this), tid.toString())
                    Store(this).setNext(e.item.id, tid, pr.next?.first ?: 0, pr.next?.second ?: 0, pr.left)
                    Store(this).setLeft(e.item.id, pr.left, pr.lastWatched)
                } catch (x: Exception) { }
                runOnUiThread {
                    if (quedan <= 0 && n > 0) { toast("Registré $n capítulos. Ya no te falta ninguno: la saco de la estantería."); removeEntry(e) }
                    else { toast(if (n > 0) "Registré $n capítulos como vistos en Trakt" else "Trakt no registró ningún capítulo"); refreshLocal() }
                }
            } catch (x: Exception) { runOnUiThread { toast("Error: ${x.message}") } }
        }
    }

    // ---- Backup de lo agregado a mano ----
    private var asking = false

    private fun offerRestoreOnStart(s: Store) {
        if (asking || s.manual().length() > 0 || s.backupSig != null) return
        asking = true
        thread {
            val b = Backup.find(applicationContext)
            runOnUiThread {
                if (b == null || (b.count == 0 && b.extrasN == 0)) { asking = false }
                else AlertDialog.Builder(this).setTitle("Encontré un backup")
                    .setMessage("Del ${Backup.fmt(b.ts)}, con ${b.count} títulos agregados a mano, ${b.webs.length()} webs permitidas y tu orden/cajas borradas. ¿Lo restauro?")
                    .setPositiveButton("Restaurar") { _, _ -> doRestore(b) }
                    .setNegativeButton("No, empezar de cero") { _, _ -> Store(this).backupSig = "x" }
                    .setOnDismissListener { asking = false }.show()
            }
        }
    }

    // v50: si el backup lo hizo una versión MÁS NUEVA que la instalada, avisa antes de restaurar.
    private fun doRestore(b: Backup.Info) {
        val cur = Backup.curV(this)
        if (cur > 0 && b.appV > cur) {
            AlertDialog.Builder(this).setTitle("Backup de una versión más nueva")
                .setMessage("Este backup lo hizo la v${b.appV} y en la tele tenés la v$cur. Puede traer datos que esta versión no entiende o ignora. ¿Lo restauro igual?")
                .setPositiveButton("Restaurar igual") { _, _ -> doRestore2(b) }.setNegativeButton("No", null).show()
            return
        }
        doRestore2(b)
    }

    private fun doRestore2(b: Backup.Info) {
        thread {
            val n = Backup.restore(applicationContext, b)
            runOnUiThread { toast(if (n > 0) "Restauré $n cosas" else "No faltaba nada: ya estaba todo"); refreshLocal() }
        }
    }

    private var bsrv: BackupServer? = null

    // v46: carátulas en español o en inglés (interruptor general) y carátula elegida a mano por caja.
    private fun toggleStickers() {
        val s = Store(this)
        val v = !s.stickers
        s.stickers = v
        toast("Círculos Falta TMDB/Trakt: " + (if (v) "Sí" else "No"))
        if (v) sync("", "") else refreshLocal()
    }

    private fun togglePosters() {
        val s = Store(this)
        if (!s.postersEs) {
            if (s.tmdbKey.isNullOrBlank()) { toast("Falta la clave de TMDB: cargala y probá de nuevo"); askKey { }; return }
            s.postersEs = true
            toast("Carátulas en español: las voy cambiando de a poco")
            sync("", "")
        } else {
            s.postersEs = false
            toast("Carátulas en inglés")
            refreshLocal()
        }
    }

    private fun changeCover(e: Entry) {
        val s = Store(this); val key = s.tmdbKey
        if (key.isNullOrBlank()) { toast("Falta la clave de TMDB"); askKey { changeCover(e) }; return }
        toast("Buscando carátulas…")
        thread {
            val list = try { Tmdb.posters(key, e.item.id, e.item.type != "movie") } catch (x: Exception) { null }
            runOnUiThread {
                if (list == null) toast("No pude traer las carátulas (revisá internet y la clave)")
                else if (list.isEmpty()) toast("TMDB no tiene carátulas de este título")
                else showCovers(e, list)
            }
        }
    }

    private fun showCovers(e: Entry, list: List<Tmdb.Pic>) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        var dlg: AlertDialog? = null
        for (pic in list) {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; isFocusable = true; isClickable = true; setPadding(dp(4), dp(4), dp(4), dp(4)) }
            fun bg(f: Boolean) = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(0x00000000); setStroke(dp(if (f) 3 else 1), if (f) sky else 0x33888888) }
            col.background = bg(false)
            col.setOnFocusChangeListener { v, f -> v.background = bg(f) }
            val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            col.addView(iv, LinearLayout.LayoutParams(dp(110), dp(165)))
            col.addView(TextView(this).apply { text = pic.label; textSize = 12f; gravity = Gravity.CENTER })
            poster(pic.url, iv)
            col.setOnClickListener { Store(this).setPosterOverride(e.item.id, pic.url); dlg?.dismiss(); toast("Carátula cambiada"); refreshLocal() }
            row.addView(col, LinearLayout.LayoutParams(dp(124), WC).apply { rightMargin = dp(6) })
        }
        val hs = HorizontalScrollView(this); hs.addView(row)
        val b = AlertDialog.Builder(this).setTitle("Elegí la carátula").setView(hs).setNegativeButton("Cancelar", null)
        if (Store(this).posterOverrides().has(e.item.id)) b.setNeutralButton("Volver a la automática") { _, _ -> Store(this).setPosterOverride(e.item.id, null); toast("Vuelve a la carátula automática"); refreshLocal() }
        dlg = b.show()
    }

    // v46: qué está conectado (Stremio, TMDB y Trakt); tocando una línea se vuelve a conectar.
    private fun connectionsDialog() {
        val s = Store(this)
        toast("Comprobando…")
        thread {
            val key = s.tmdbKey
            val tmdb = if (key.isNullOrBlank()) 0 else if (Tmdb.keyWorks(key)) 1 else 2
            runOnUiThread {
                val st = s.authKey != null
                val tr = Trakt.connected(s)
                val opts = arrayOf(
                    "Stremio: " + (if (st) "conectado ✔" else "desconectado ✘ (tocá para iniciar sesión)"),
                    "TMDB: " + (if (tmdb == 1) "clave cargada y funciona ✔" else if (tmdb == 2) "clave cargada pero no responde ✘ (tocá para cambiarla)" else "sin clave ✘ (tocá para cargarla)"),
                    "Trakt: " + (if (tr) "conectado ✔ (tocá para volver a conectar)" else "desconectado ✘ (tocá para conectar)"))
                AlertDialog.Builder(this).setTitle("Estado de conexiones").setItems(opts) { _, w ->
                    when (w) {
                        0 -> if (!st) { login.visibility = View.VISIBLE; shelfFrame.visibility = View.GONE } else toast("Stremio ya está conectado")
                        1 -> askKey { }
                        else -> connectTrakt()
                    }
                }.setNegativeButton("Cerrar", null).show()
            }
        }
    }

    // v50: versiones seguras guardadas en Drive: ver la lista, guardar la actual o mandar una a la papelera de Drive.
    private fun driveVersions() {
        val s = Store(this)
        if (s.driveUrl().isBlank()) { toast("Primero conectá Drive"); connectDrive(); return }
        toast("Consultando Drive…")
        thread {
            val l = Drive.list(applicationContext)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (l == null) {
                    AlertDialog.Builder(this).setTitle("Drive").setMessage(Drive.err.ifBlank { "No pude consultar Drive." }).setPositiveButton("Cerrar", null).show()
                    return@runOnUiThread
                }
                val ver = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
                val items = ArrayList<String>()
                items.add("+ Guardar $ver como segura (APK, zip y backup)")
                for (v in l.versions) items.add(v.version + "  ·  " + v.files.size + " archivos" + (if (v.version == ver) "  (la instalada)" else ""))
                val last = Drive.lastAuto(this)
                val bk = if (l.backups.isEmpty()) "todavía no hay" else "${l.backups.size} guardados, el último " + l.backups.first().removePrefix("backup-auto_").removeSuffix(".json")
                val info = "Backup automático de datos: $bk\nÚltima subida desde esta tele: " + Drive.fmtTs(last) +
                    "\n\nSe guarda un archivo por día en la carpeta \"Javi Videoclub - Backup\" y se conservan los últimos 5."
                items.add("Backup automático: " + (if (l.backups.isEmpty()) "sin copias todavía" else "${l.backups.size} copias") + " (tocá para ver)")
                Cols.pick(this, if (l.versions.isEmpty()) "Versiones seguras en Drive (ninguna)" else "Tocá una versión para borrarla de Drive", items.toTypedArray(), "Volver", { menuRespaldos() }) { w ->
                    if (w == 0) markSafe()
                    else if (w == items.size - 1) AlertDialog.Builder(this).setTitle("Backup automático").setMessage(info).setPositiveButton("Cerrar") { _, _ -> driveVersions() }.show()
                    else confirmDriveDelete(l.versions[w - 1].version)
                }
            }
        }
    }

    private fun confirmDriveDelete(v: String) {
        AlertDialog.Builder(this).setTitle("Borrar $v de Drive")
            .setMessage("La carpeta $v (APK, zip y backup) va a la papelera de Drive. No se borra para siempre: la podés recuperar desde la papelera.")
            .setPositiveButton("Mandar a la papelera") { _, _ ->
                toast("Borrando…")
                thread { val r = Drive.delete(applicationContext, v); runOnUiThread { AlertDialog.Builder(this).setTitle("Drive").setMessage(r).setPositiveButton("Cerrar") { _, _ -> driveVersions() }.show() } }
            }.setNegativeButton("Cancelar") { _, _ -> driveVersions() }.show()
    }

    // v45: guardar en Drive la versión que anda (zip + APK + backup).
    private fun markSafe() {
        val s = Store(this)
        if (s.driveUrl().isBlank()) { toast("Primero conectá Drive"); connectDrive(); return }
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
        AlertDialog.Builder(this).setTitle("Marcar $ver como segura")
            .setMessage("Guarda en tu Drive el zip, el APK y el backup de esta versión. Tarda unos segundos.")
            .setPositiveButton("Guardar") { _, _ ->
                toast("Guardando en Drive…")
                Thread { val r = Drive.markSafe(applicationContext, ver); runOnUiThread { AlertDialog.Builder(this).setTitle("Drive").setMessage(r).setPositiveButton("Cerrar", null).show() } }.start()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun connectDrive() {
        val s = Store(this)
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
        val u = EditText(this).apply { hint = "Dirección del script (https://script.google.com/…)"; setText(s.driveUrl()); setSingleLine(true) }
        val k = EditText(this).apply { hint = "Clave"; setText(s.driveKey()); setSingleLine(true) }
        okKb(u); okKb(k)
        l.addView(u); l.addView(k)
        AlertDialog.Builder(this).setTitle("Conectar Drive").setView(l)
            .setPositiveButton("Guardar") { _, _ -> s.setDrive(u.text.toString(), k.text.toString()); toast("Drive conectado") }
            .setNegativeButton("Cancelar", null).show()
    }

    // Página temporal por Wi-Fi para bajar el backup a la compu o subir uno para restaurar.
    private fun wifiBackup() {
        bsrv?.stop()
        val srv = BackupServer(applicationContext) { n -> runOnUiThread { toast(if (n > 0) "Restauré $n cosas" else "No faltaba nada: ya estaba todo"); refreshLocal() } }
        bsrv = srv
        if (!srv.start()) { toast("No pude abrir el servidor por Wi-Fi"); return }
        val u = srv.url()
        val msg = if (u == null) "No encuentro la dirección Wi-Fi de la tele. Revisá que esté conectada al Wi-Fi."
        else "En el navegador de la compu (mismo Wi-Fi) escribí:\n\n$u\n\nAhí bajás el backup o subís uno para restaurar. Cuando termines, tocá Cerrar: la página se apaga."
        AlertDialog.Builder(this).setTitle("Backup por Wi-Fi").setMessage(msg)
            .setPositiveButton("Cerrar") { _, _ -> srv.stop() }.setOnCancelListener { srv.stop() }.show()
    }

    // Ayuda para empezar de cero: pasos y apps a instalar (marca las que ya están).
    private fun recoverHelp() {
        val inst = installedApps().map { (it.first + " " + it.second).lowercase() }
        val ma = Store(this).myApps()
        val list = (0 until ma.length()).sortedBy { ma.getJSONObject(it).optString("l").lowercase() }.joinToString("\n") { val o = ma.getJSONObject(it); (if (hasApp(o.optString("k"), inst)) "✔ " else "✘ ") + o.optString("l") + (if (o.optString("k") == "downloader") " (fija)" else "") }
        val msg = "Apps (✔ ya está, ✘ falta instalarla):\n$list\n\nPasos:\n1. Instalá las que falten.\n2. Entrá a Stremio acá para traer tus series.\n3. Más… → Backup por Wi-Fi: subí el archivo desde la compu (o Restaurar backup si está en Descargas).\n4. Volvé a poner las claves de TMDB y Trakt."
        AlertDialog.Builder(this).setTitle("Recuperar desde backup").setMessage(msg)
            .setPositiveButton("Backup por Wi-Fi") { _, _ -> wifiBackup() }.setNeutralButton("Restaurar de Descargas") { _, _ -> restoreBackup() }.setNegativeButton("Cerrar", null).show()
    }

    override fun onDestroy() { bsrv?.stop(); super.onDestroy() }

    private fun verifyBackup() {
        thread {
            val b = Backup.find(applicationContext)
            val cur = Store(this).manual().length()
            val webs = Store(this).webSites().length(); val wat = Store(this).watchedAll().length()
            runOnUiThread {
                val msg = if (b == null) "No encontré ningún backup en Descargas (${Backup.NAME}). Se crea solo al abrir la app o al agregar algo a mano."
                else "Último backup: ${Backup.fmt(b.ts)}\nTítulos a mano: ${b.count} (en la estantería: $cur)\nPáginas web permitidas: ${b.webs.length()} (en la app: $webs)\nCajas movidas de lugar: ${b.moved.length()}\nCajas ocultas: ${b.hidden.length()}\nSeries con capítulos vistos: ${b.watched.length()} (en la app: $wat)\n\n" +
                    (if (b.count == cur && b.webs.length() == webs && b.watched.length() == wat) "Todo bien: el backup está al día." else "No coinciden: tocá \"Guardar ahora\".")
                AlertDialog.Builder(this).setTitle("Verificar backup").setMessage(msg)
                    .setPositiveButton("Guardar ahora") { _, _ ->
                        thread { val r = Backup.save(applicationContext, false, true); runOnUiThread { toast(r) } }
                    }.setNegativeButton("Cerrar", null).show()
            }
        }
    }

    private fun restoreBackup() {
        thread {
            val b = Backup.find(applicationContext)
            runOnUiThread {
                if (b == null) AlertDialog.Builder(this).setTitle("Restaurar backup")
                    .setMessage("No encontré un backup en Descargas. Si lo tenés en otro lado, elegí el archivo.")
                    .setPositiveButton("Elegir archivo…") { _, _ -> pickBackupFile() }.setNeutralButton("Recibir por Wi-Fi") { _, _ -> wifiBackup() }.setNegativeButton("Salir", null).show()
                else confirmRestore(b)
            }
        }
    }

    private fun confirmRestore(b: Backup.Info) {
        AlertDialog.Builder(this).setTitle("Restaurar backup")
            .setMessage("Del ${Backup.fmt(b.ts)}, con ${b.count} títulos. Solo agrega lo que falte: no borra ni duplica nada.")
            .setPositiveButton("Restaurar") { _, _ -> doRestore(b) }.setNegativeButton("Salir", null).show()
    }

    private fun pickBackupFile() {
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 77)
        } catch (x: Exception) { toast("Este aparato no tiene un explorador de archivos") }
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val u = data?.data
        if (req == 78) {
            val t = if (res == RESULT_OK) data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() else null
            if (!t.isNullOrBlank()) {
                voiceTarget?.setText(t); voiceTarget?.setSelection(t.length)
                toast("Escuché: $t. Tocá Buscar.")
                voiceDlg?.getButton(DialogInterface.BUTTON_POSITIVE)?.requestFocus()
            }
            return
        }
        if (req == 77 && res == RESULT_OK && u != null) {
            thread {
                val b = try { Backup.parse(contentResolver.openInputStream(u)?.bufferedReader()?.use { it.readText() }) } catch (x: Exception) { null }
                runOnUiThread { if (b == null) toast("Ese archivo no es un backup de Javi Videoclub") else confirmRestore(b) }
            }
        }
    }

    // ---- Agregar a mano (búsqueda en TMDB por título original / inglés) ----
    // En la tele, OK dentro de un campo de texto abre el teclado (a veces no lo hacía solo).
    private fun showKb(et: EditText) {
        et.requestFocus()
        try { (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(et, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) } catch (e: Exception) { }
    }
    private fun okKb(et: EditText) {
        et.setOnKeyListener { _, code, ev ->
            if (code == KeyEvent.KEYCODE_DPAD_CENTER) { if (ev.action == KeyEvent.ACTION_UP) showKb(et); true } else false
        }
    }

    // Voz dentro de nuestro cuadro: el reconocimiento de Google escucha y el texto se escribe en el campo.
    private var voiceTarget: EditText? = null
    private var voiceDlg: AlertDialog? = null
    private fun speak(target: EditText, dlg: AlertDialog) {
        voiceTarget = target; voiceDlg = dlg
        try {
            startActivityForResult(Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "es-AR")
                .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Decí el título"), 78)
        } catch (e: Exception) { toast("Este aparato no tiene reconocimiento de voz") }
    }

    private fun askKey(then: () -> Unit) {
        val input = EditText(this).apply { hint = "Clave de TMDB"; inputType = InputType.TYPE_CLASS_TEXT; setSingleLine() }.also { okKb(it) }
        AlertDialog.Builder(this).setTitle("Clave gratuita de TMDB (themoviedb.org → Ajustes → API)").setView(input)
            .setPositiveButton("Guardar") { _, _ -> Store(this).tmdbKey = input.text.toString().trim(); then() }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun lleno(): Boolean {
        if (Sync.entries.size < MAX) return false
        AlertDialog.Builder(this).setTitle("La estantería está llena")
            .setMessage("No puedo agregar más: ya hay $MAX cajas (50 estantes). Borrá alguna (mantené OK sobre una caja) y probá de nuevo.")
            .setPositiveButton("Entendido", null).show()
        return true
    }

    private fun startAdd() {
        if (lleno()) return
        val key = Store(this).tmdbKey
        if (key.isNullOrBlank()) { askKey { startAdd() }; return }
        val input = EditText(this).apply {
            hint = "Título original o en inglés (ej. Carrie)"; inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        val dlg = AlertDialog.Builder(this).setTitle("Agregar manual (datos: TMDB)").setView(input)
            .setPositiveButton("Buscar", null).setNeutralButton("Hablar", null).setNegativeButton("Salir", null).create()
        dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        val go = { dlg.dismiss(); doSearch(key, input.text.toString().trim()) }
        dlg.setOnShowListener {
            dlg.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener { go() }
            dlg.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener { speak(input, dlg) }
            input.postDelayed({ showKb(input) }, 300)   // el teclado se abre solo, con el cursor en el campo
        }
        input.setOnEditorActionListener { _, _, _ -> go(); true }          // Enter / "Buscar" del teclado
        input.setOnKeyListener { _, code, ev ->
            if (code == KeyEvent.KEYCODE_DPAD_CENTER) { if (ev.action == KeyEvent.ACTION_UP) showKb(input); true }   // OK en el campo abre el teclado
            else if (code == KeyEvent.KEYCODE_DPAD_DOWN && ev.action == KeyEvent.ACTION_DOWN) { dlg.getButton(DialogInterface.BUTTON_POSITIVE).requestFocus(); true }   // flecha abajo: va siempre a "Buscar"
            else false
        }
        dlg.show()
    }

    private fun doSearch(key: String, q: String) {
        if (q.isBlank()) return
        thread {
            try { val hits = Tmdb.search(key, q); runOnUiThread { if (hits.isEmpty()) askAddAnyway(q) else showHits(hits, onNone = { addOwnName(q) }) } }
            catch (e: Exception) { runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() } }
        }
    }

    // TMDB no la encuentra: se puede agregar igual (caja negra con el nombre a mano y los círculos Falta TMDB / Falta Trakt).
    private fun askAddAnyway(q: String) {
        AlertDialog.Builder(this).setTitle("No la encuentro en TMDB").setMessage("\"$q\" no aparece en TMDB. ¿Agregar igual?")
            .setPositiveButton("Sí") { _, _ -> addOwnName(q) }.setNegativeButton("No", null).show()
    }

    // v52: agregar con el nombre escrito a mano (también cuando TMDB trae resultados pero ninguno es el buscado).
    private fun addOwnName(q: String) {
        AlertDialog.Builder(this).setTitle("¿Es película o serie?")
            .setItems(arrayOf("Película", "Serie")) { _, i -> askYear(q, i == 1) }
            .setNegativeButton("Salir", null).show()
    }

    private fun askYear(q: String, tv: Boolean) {
        val input = EditText(this).apply { hint = "Año (opcional, ej. 2026)"; inputType = InputType.TYPE_CLASS_NUMBER; setSingleLine() }
        val dlg = AlertDialog.Builder(this).setTitle("¿De qué año es?").setView(input)
            .setPositiveButton("Seguir") { _, _ ->
                val y = Regex("(19|20)\\d\\d").find(input.text.toString())?.value ?: ""
                pickApp(Tmdb.Hit(-1, q, "", y, tv, null))
            }.setNegativeButton("Salir", null).create()
        dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dlg.setOnShowListener { input.postDelayed({ showKb(input) }, 300) }
        input.setOnKeyListener { _, code, ev -> if (code == KeyEvent.KEYCODE_DPAD_CENTER) { if (ev.action == KeyEvent.ACTION_UP) showKb(input); true } else false }
        dlg.show()
    }

    // ---- v49: menú Más… agrupado (6 entradas) ----
    private fun showMoreMenu() {
        AlertDialog.Builder(this).setItems(arrayOf("Sincronizar ahora", "Cuentas y claves  ▸", "Respaldos  ▸", "Mi inicio  ▸", "Apariencia  ▸", "Diagnóstico de arranque")) { _, w ->
            when (w) {
                0 -> { Sync.forcedDone.clear(); Sync.forceBands = true; sync("", "") }; 1 -> menuCuentas(); 2 -> menuRespaldos(); 3 -> menuInicio(); 4 -> menuApariencia()
                else -> { val all = Diag.report(this).split("\n"); AlertDialog.Builder(this).setTitle("Diagnóstico de arranque").setMessage(all.first()).setView(Cols.view(this, all.drop(1) + memLines())).setPositiveButton("Cerrar", null).showWide(this) }
            }
        }.show()
    }

    private fun subMenu(title: String, items: Array<String>, onPick: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setItems(items) { _, w -> onPick(w) }.setNegativeButton("Volver") { _, _ -> showMoreMenu() }.show()
    }

    private fun menuCuentas() {
        val tr = if (Trakt.connected(Store(this))) "Trakt: conectado (volver a conectar)" else "Conectar Trakt"
        subMenu("Cuentas y claves", arrayOf("Clave de TMDB", tr, "Conectar Drive", "Estado de conexiones")) { w ->
            when (w) { 0 -> askKey { }; 1 -> connectTrakt(); 2 -> connectDrive(); else -> connectionsDialog() }
        }
    }

    private fun menuRespaldos() {
        subMenu("Respaldos", arrayOf("Verificar backup", "Restaurar backup", "Backup por Wi-Fi", "Recuperar desde backup (ayuda)", "Versiones seguras en Drive")) { w ->
            when (w) { 0 -> verifyBackup(); 1 -> restoreBackup(); 2 -> wifiBackup(); 3 -> recoverHelp(); else -> driveVersions() }
        }
    }

    private fun menuInicio() {
        subMenu("Mi inicio", arrayOf("Activar fila en el inicio", "Páginas del navegador web", "Mis apps")) { w ->
            when (w) { 0 -> Sync.askRow(this); 1 -> manageSites(); else -> myAppsDialog() }
        }
    }

    private fun menuApariencia() {
        val st = Store(this)
        subMenu("Apariencia", arrayOf(
            if (st.postersEs) "Carátulas: en español (tocá para inglés)" else "Carátulas: en inglés (tocá para español)",
            "Círculos Falta TMDB/Trakt en cajas manuales: " + (if (st.stickers) "Sí" else "No"))) { w ->
            if (w == 0) togglePosters() else toggleStickers()
        }
    }

    // ---- v49: botón Apps: abre las apps de "Mis apps" que están instaladas, con su logo ----
    private fun openAppsDialog() {
        val a = Store(this).myApps()
        val labels = ArrayList<String>(); val pkgs = ArrayList<String>(); val icons = ArrayList<android.graphics.drawable.Drawable?>()
        val order = (0 until a.length()).sortedBy { a.getJSONObject(it).optString("l").lowercase() }
        for (i in order) {
            val l = a.getJSONObject(i).optString("l")
            val pkg = packageFor(l)
            if (pkg.isBlank()) continue   // no está instalada: no se ofrece
            labels.add(l); pkgs.add(pkg)
            icons.add(try { packageManager.getApplicationIcon(pkg) } catch (e: Exception) { null })
        }
        val all = ArrayList<String>(labels); all.add("+ Agregar o quitar apps…")
        val ad = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, all) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                val ic = if (position < icons.size) icons[position] else null
                if (ic != null) { val d = ic.constantState?.newDrawable()?.mutate() ?: ic; d.setBounds(0, 0, dp(40), dp(40)); v.setCompoundDrawables(d, null, null, null) }
                else v.setCompoundDrawables(null, null, null, null)
                v.compoundDrawablePadding = dp(14)
                return v
            }
        }
        AlertDialog.Builder(this).setTitle("Abrir app").setAdapter(ad) { _, w ->
            if (w >= pkgs.size) { myAppsDialog(); return@setAdapter }
            val intent = packageManager.getLeanbackLaunchIntentForPackage(pkgs[w]) ?: packageManager.getLaunchIntentForPackage(pkgs[w])
            if (intent != null) { try { startActivity(intent) } catch (e: Exception) { toast("No pude abrir " + labels[w]) } } else toast("No pude abrir " + labels[w])
        }.setNegativeButton("Cerrar", null).show()
    }

    // Vincular una caja manual con el título correcto de TMDB (si la app se equivocó, o si querés hacerlo más adelante).
    private fun linkTmdb(e: Entry) {
        val key = Store(this).tmdbKey
        if (key.isNullOrBlank()) { askKey { linkTmdb(e) }; return }
        val input = EditText(this).apply { setText(e.item.name); setSelection(text.length); setSingleLine() }
        val dlg = AlertDialog.Builder(this).setTitle("Vincular \"${e.item.name}\" con TMDB").setMessage("Escribí el título como figura en TMDB (podés agregar el año al final).").setView(input)
            .setPositiveButton("Buscar", null).setNegativeButton("Salir", null).create()
        dlg.setOnShowListener {
            dlg.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val q = input.text.toString().trim(); if (q.isBlank()) return@setOnClickListener
                dlg.dismiss()
                thread {
                    try { val hits = Tmdb.search(key, q); runOnUiThread { if (hits.isEmpty()) toast("No encontré nada en TMDB") else showHits(hits) { h -> applyLink(e.item.id, e.item.name, h.id, h.tv, h.title, h.year, h.poster, true) } } }
                    catch (x: Exception) { runOnUiThread { toast("Error: ${x.message}") } }
                }
            }
            input.postDelayed({ showKb(input) }, 300)
        }
        dlg.show()
    }

    private fun applyLink(oldId: String, oldName: String, tmdbId: Int, tv: Boolean, title: String, year: String, poster: String?, rename: Boolean) {
        val st = Store(this); val key = st.tmdbKey
        thread {
            val inf = try { if (key.isNullOrBlank()) Tmdb.Info(0, year) else Tmdb.info(key, tmdbId, tv) } catch (x: Exception) { Tmdb.Info(0, year) }
            val nid = (if (tv) "mt" else "mm") + tmdbId
            val nm = if (rename) title else oldName
            val yr = inf.year.ifBlank { year }
            st.promoteManual(oldId, nid, poster ?: "", yr, if (inf.runtime > 0) inf.runtime else -1, tv, nm)
            if (tv && Trakt.connected(st)) {
                try {
                    val tid = Trakt.showId(st, tmdbId)
                    if (tid != null) { val pr = Trakt.progress(st, tid.toString()); st.setNext(nid, tid, pr.next?.first ?: 0, pr.next?.second ?: 0, pr.left) }
                } catch (x: Exception) { }
            }
            try { Sync.checkBands(st, listOf(Item(nid, nm, if (tv) "series" else "movie", poster, null, 0L, 0L, 0L, yr))) } catch (x: Exception) { }
            runOnUiThread { toast("Listo: \"$nm\" quedó vinculada con TMDB") }
            refreshLocal()
        }
    }

    // TMDB encontró una caja que se agregó sin TMDB: se pregunta antes de actualizarla.
    private var sugOpen = false
    private fun offerSuggestion() {
        if (sugOpen || isFinishing || isDestroyed || moving != null) return
        val st = Store(this)
        val p = st.pendingSuggestions().firstOrNull() ?: return
        val id = p.first; val o = p.second
        var nm = id
        val a = st.manual()
        for (i in 0 until a.length()) if (a.getJSONObject(i).optString("id") == id) nm = a.getJSONObject(i).optString("name")
        sugOpen = true
        val y = o.optString("y")
        AlertDialog.Builder(this).setTitle("Encontré una coincidencia en TMDB")
            .setMessage("\"$nm\" aparece en TMDB como \"${o.optString("ti")}\"" + (if (y.isNotBlank()) " ($y)" else "") + ". ¿Actualizo la caja?")
            .setPositiveButton("Sí") { _, _ ->
                sugOpen = false
                applyLink(id, nm, o.optInt("t"), o.optBoolean("tv"), o.optString("ti"), y, o.optString("po").takeIf { it.isNotBlank() }, false)
            }
            .setNegativeButton("No") { _, _ -> st.declineSuggest(id); sugOpen = false; offerSuggestion() }
            .setOnCancelListener { sugOpen = false }
            .show()
    }

    private fun showHits(h: List<Tmdb.Hit>, onNone: (() -> Unit)? = null, onPick: (Tmdb.Hit) -> Unit = { pickApp(it) }) {
        if (h.isEmpty()) { Toast.makeText(this, "Sin resultados", Toast.LENGTH_LONG).show(); return }
        val names = h.map {
            it.title + (if (it.english.isNotBlank() && it.english != it.title) " / ${it.english}" else "") +
                (if (it.year.isNotBlank()) " (${it.year})" else "") + " · " + (if (it.tv) "Serie" else "Película")
        }.toMutableList()
        if (onNone != null) names.add("Ninguna: agregar con mi nombre")
        Cols.pick(this, "¿Cuál es?", names.toTypedArray()) { i -> if (i < h.size) onPick(h[i]) else onNone?.invoke() }
    }

    private fun installedApps(): List<Pair<String, String>> {
        val pm = packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.LEANBACK_LAUNCHER")
        return pm.queryIntentActivities(q, 0).map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != packageName }.distinctBy { it.first }
    }

    private fun kwOf(label: String): String {
        val a = Store(this).myApps()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.optString("l") == label) return o.optString("k").lowercase() }
        return ""
    }
    private fun packageFor(label: String): String {
        val kw = kwOf(label)
        if (kw.isEmpty()) return ""
        val apps = installedApps()
        return (apps.firstOrNull { it.second.lowercase().contains(kw) } ?: apps.firstOrNull { it.first.lowercase().contains(kw) })?.first ?: ""
    }

    // Opciones de mis apps para ver (en ese orden); luego Navegador web y "Otro" (no abre ninguna lista).
    private fun pickApp(hit: Tmdb.Hit) = pickAppFor { pkg, label, site -> addManual(hit, pkg, label, site) }

    private fun pickAppFor(onPick: (String, String, String) -> Unit) {
        val a = Store(this).myApps(); val ls = ArrayList<String>()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.optBoolean("v", true)) ls.add(o.optString("l")) }
        val names = (ls + listOf("Navegador web", "Otro")).toTypedArray()
        Cols.pick(this, "¿Dónde la vas a ver?", names) { i ->
            if (names[i] == "Navegador web") pickSiteFor(onPick)
            else onPick(if (names[i] == "Otro") "" else packageFor(names[i]), names[i], "")
        }
    }

    private fun hasApp(k: String, inst: List<String>) = inst.any { k.lowercase() in it }

    // Mis apps: lista que manejás vos. Tocá una para sacarla (Downloader no se puede sacar) o agregá una instalada.
    private fun myAppsDialog() {
        val st = Store(this); val a = st.myApps()
        val inst = installedApps().map { (it.first + " " + it.second).lowercase() }
        val order = (0 until a.length()).sortedBy { a.getJSONObject(it).optString("l").lowercase() }
        val labels = ArrayList<String>()
        for (i in order) { val o = a.getJSONObject(i); labels.add((if (hasApp(o.optString("k"), inst)) "✔ " else "✘ ") + o.optString("l") + (if (o.optString("k") == "downloader") " (fija)" else "")) }
        labels.add("+ Agregar una app instalada…")
        Cols.pick(this, "Mis apps (✔ instalada, ✘ falta)", labels.toTypedArray(), "Cerrar") { w ->
            if (w == order.size) addMyApp()
            else {
                val i = order[w]
                val o = a.getJSONObject(i)
                if (o.optString("k") == "downloader") { toast("Downloader es fija: no se puede sacar de la lista"); return@pick }
                AlertDialog.Builder(this).setTitle(o.optString("l")).setMessage("¿Sacarla de Mis apps? (No se desinstala nada.)")
                    .setPositiveButton("Sacar") { _, _ ->
                        val n = JSONArray(); for (j in 0 until a.length()) if (j != i) n.put(a.getJSONObject(j))
                        st.setMyApps(n); toast("Saqué " + o.optString("l")); myAppsDialog()
                    }.setNegativeButton("Cancelar", null).show()
            }
        }
    }

    private fun addMyApp() {
        val st = Store(this); val a = st.myApps()
        val have = HashSet<String>(); for (i in 0 until a.length()) have.add(a.getJSONObject(i).optString("k").lowercase())
        val cand = installedApps().filter { app -> have.none { k -> k in (app.first + " " + app.second).lowercase() } }.sortedBy { it.second.lowercase() }
        if (cand.isEmpty()) { toast("No hay más apps instaladas para agregar"); return }
        Cols.pick(this, "Agregar a Mis apps", cand.map { it.second }.toTypedArray(), "Cancelar") { i ->
            a.put(JSONObject().put("l", cand[i].second).put("k", cand[i].first).put("v", true))
            st.setMyApps(a); toast("Agregué " + cand[i].second + ": ya aparece en ¿Dónde la vas a ver?"); myAppsDialog()
        }
    }

    // Navegador propio: elegís una de las páginas permitidas (se cargan en Más… → Páginas del navegador web).
    private fun pickSite(hit: Tmdb.Hit) = pickSiteFor { pkg, label, site -> addManual(hit, pkg, label, site) }

    private fun pickSiteFor(onPick: (String, String, String) -> Unit) {
        val a = Store(this).webSites()
        val urls = ArrayList<String>()
        for (i in 0 until a.length()) urls.add(a.getString(i))
        if (urls.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Navegador web").setMessage("Todavía no hay páginas permitidas. Agregá una y después elegila para esta serie.")
                .setPositiveButton("Agregar una página") { _, _ -> addSite({ u -> onPick("web:" + WebUtil.host(u), "Web", u) }) { } }.setNegativeButton("Cancelar", null).show()
            return
        }
        val opts = (urls.map { WebUtil.show(it) } + "+ Agregar otra página…").toTypedArray()
        Cols.pick(this, "¿En qué página?", opts, "Cancelar") { i ->
            if (i == urls.size) addSite({ u -> onPick("web:" + WebUtil.host(u), "Web", u) }) { }
            else onPick("web:" + WebUtil.host(urls[i]), "Web", urls[i])
        }
    }

    // Botón "Navegador" de la estantería: elegís una página permitida (o una temporal) y navegás sin entrar a una caja.
    private fun openBrowserPicker() {
        val st = Store(this)
        val a = st.webSites()
        val urls = ArrayList<String>(); val labels = ArrayList<String>()
        for (i in 0 until a.length()) { urls.add(a.getString(i)); labels.add(WebUtil.show(a.getString(i))) }
        for (k in st.tempSites().keys()) { urls.add(k); labels.add(WebUtil.show(k) + " (temporal)") }
        val opts = (labels + "+ Agregar otra página…").toTypedArray()
        Cols.pick(this, "Navegador: ¿qué página?", opts, "Cancelar") { i ->
            if (i == urls.size) addSiteAsk() else startActivity(Intent(this, WebActivity::class.java).putExtra("site", urls[i]))
        }
    }

    // Página nueva: se abre ya, y elegís si queda solo por ahora (7 días) o definitiva.
    private fun addSiteAsk() {
        val et = EditText(this).apply { hint = "ejemplo: pagina.com"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI }.also { okKb(it) }
        AlertDialog.Builder(this).setTitle("Dirección de la página").setView(et)
            .setPositiveButton("Siguiente") { _, _ ->
                val u = WebUtil.norm(et.text.toString())
                if (u == null) { Toast.makeText(this, "Esa dirección no parece válida", Toast.LENGTH_LONG).show(); return@setPositiveButton }
                AlertDialog.Builder(this).setTitle(WebUtil.show(u)).setMessage("¿Agregarla solo por ahora (7 días, no entra en el backup) o definitiva?")
                    .setPositiveButton("Solo por ahora") { _, _ -> Store(this).addTempSite(u); startActivity(Intent(this, WebActivity::class.java).putExtra("site", u)) }
                    .setNeutralButton("Definitiva") { _, _ -> Store(this).addWebSite(u); startActivity(Intent(this, WebActivity::class.java).putExtra("site", u)) }
                    .setNegativeButton("Cancelar", null).show()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun manageSites() {
        val s = Store(this)
        val a = s.webSites()
        val urls = ArrayList<String>()
        for (i in 0 until a.length()) urls.add(a.getString(i))
        val items = (urls.map { WebUtil.show(it) } + "+ Agregar una página").toTypedArray()
        Cols.pick(this, "Páginas permitidas del navegador", items, "Cerrar") { w ->
            if (w == urls.size) addSite { manageSites() }
            else AlertDialog.Builder(this).setTitle(items[w]).setMessage("¿Sacarla de la lista? Las cajas que ya la usan siguen funcionando.")
                .setPositiveButton("Sacar") { _, _ -> s.removeWebSite(w); manageSites() }.setNegativeButton("Cancelar", null).show()
        }
    }

    private fun addSite(onAdded: ((String) -> Unit)? = null, after: () -> Unit) {
        val et = EditText(this).apply { hint = "ejemplo: pagina.com"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI }.also { okKb(it) }
        AlertDialog.Builder(this).setTitle("Dirección de la página").setView(et)
            .setPositiveButton("Agregar") { _, _ ->
                val u = WebUtil.norm(et.text.toString())
                if (u == null) Toast.makeText(this, "Esa dirección no parece válida", Toast.LENGTH_LONG).show()
                else { Store(this).addWebSite(u); Toast.makeText(this, "Agregada: " + WebUtil.show(u), Toast.LENGTH_SHORT).show(); onAdded?.invoke(u) }
                after()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun addManual(hit: Tmdb.Hit, pkg: String, label: String, site: String = "") {
        if (lleno()) return
        val key = Store(this).tmdbKey
        thread {
            val inf = try { if (key.isNullOrBlank() || hit.id < 0) Tmdb.Info(0, hit.year) else Tmdb.info(key, hit.id, hit.tv) } catch (e: Exception) { Tmdb.Info(0, hit.year) }
            val unk = hit.id < 0
            val nid = if (unk) "mxa" + (System.currentTimeMillis() / 1000) else (if (hit.tv) "mt" else "mm") + hit.id
            Store(this).addManual(JSONObject().put("id", nid).put("name", hit.title)
                .put("type", if (hit.tv) "series" else "movie").put("poster", hit.poster ?: "")
                .put("pkg", pkg).put("label", label).put("rt", if (inf.runtime > 0) inf.runtime else -1)
                .put("yr", inf.year.ifBlank { hit.year }).put("last", System.currentTimeMillis())
                .also { o -> if (site.isNotBlank()) o.put("wsite", site) })
            val st = Store(this)
            if (hit.tv && hit.id >= 0 && Trakt.connected(st)) {   // serie nueva: el capítulo que dice Trakt; si no figura, queda solo "Serie"
                try {
                    val tid = Trakt.showId(st, hit.id)
                    if (tid != null) { val pr = Trakt.progress(st, tid.toString()); st.setNext("mt" + hit.id, tid, pr.next?.first ?: 0, pr.next?.second ?: 0, pr.left) }
                } catch (x: Exception) { }
            }
            try { Sync.checkBands(st, listOf(Item(nid, hit.title, if (hit.tv) "series" else "movie", null, null, 0L, 0L, 0L, hit.year))) } catch (x: Exception) { }
            refreshLocal()
        }
    }

    // Completa duración y años de lo agregado antes de tener esta función.
    private fun backfillInfo() {
        val s = Store(this); val key = s.tmdbKey
        if (key.isNullOrBlank()) return
        thread {
            var changed = false
            val a = s.manual()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                if (o.has("rt") && o.has("yr")) continue
                val id = o.getString("id")
                val n = id.drop(2).toIntOrNull() ?: continue
                val inf = try { Tmdb.info(key, n, id.startsWith("mt")) } catch (e: Exception) { continue }
                s.setInfo(id, if (inf.runtime > 0) inf.runtime else -1, inf.year); changed = true
            }
            if (changed) refreshLocal()
        }
    }

    // Título en español (TMDB): se busca una sola vez por título y queda guardado en el aparato ("" = no hay uno distinto).
    private val esBusy = HashSet<String>()
    private var shownId = ""
    private fun spanishTitle(e: Entry): String? {
        val x = e.item
        val st = Store(this)
        st.esTitle(x.id)?.let { return it }
        val key = st.tmdbKey
        if (key.isNullOrBlank() || !(x.id.startsWith("tt") || Regex("^m[tm]\\d+$").matches(x.id)) || !esBusy.add(x.id)) return null
        thread {
            try {
                val t = Tmdb.spanishTitle(key, x.id, x.type == "movie")
                val v = if (t.isNullOrBlank() || t.equals(x.name, true)) "" else t
                st.setEsTitle(x.id, v)
                runOnUiThread { esBusy.remove(x.id); if (shownId == x.id && v.isNotEmpty()) showInfo(e) }
            } catch (ex: Exception) { runOnUiThread { esBusy.remove(x.id) } }   // sin internet: reintenta la próxima vez
        }
        return null
    }

    private fun showInfo(e: Entry) {
        val x = e.item
        shownId = x.id
        if (moving == x.id) {
            info1.text = "Moviendo: ${x.name}"; info2.text = "Flechas: mover · OK: soltar acá · Atrás: cancelar"
            info3.text = ""; bar.visibility = View.INVISIBLE
            return
        }
        val svc = e.label.removePrefix(x.name).trim().let { lb ->
            val pk = e.pkg
            if (pk != null && pk.startsWith("web:")) {   // "(Web: danimados.cc)", cortado con puntos suspensivos si es largo
                var h = pk.removePrefix("web:").removePrefix("www.")
                if (h.length > 28) h = h.take(27) + "…"
                "(Web: $h)"
            } else lb
        }
        val yr = Sync.fmtYear(x.year).let { if (it.isEmpty()) "" else " $it" }
        val es = spanishTitle(e).let { if (it.isNullOrBlank()) "" else " ($it)" }   // título en español, mismo color que el título
        val nl = x.name.length + es.length
        val sp = SpannableString(x.name + es + yr + " " + svc)
        if (yr.isNotEmpty()) sp.setSpan(ForegroundColorSpan(sky), nl, nl + yr.length, 0)
        sp.setSpan(ForegroundColorSpan(yellow), nl + yr.length + 1, sp.length, 0)
        sp.setSpan(StyleSpan(Typeface.BOLD_ITALIC), nl + yr.length + 1, sp.length, 0)
        info1.text = sp
        val p = x.videoId?.split(":")?.takeIf { it.size >= 3 }
        info2.text = if (x.type == "movie") "Película" else if (p != null) "Temporada ${p[1]} · Episodio ${p[2]}" else "Serie"
        if (e.pkg != null) {   // lo agregado a mano: muestra cuánto dura
            bar.visibility = View.INVISIBLE
            info3.text = if (x.duration > 0) (if (x.type == "movie") "Duración: ${x.duration} min" else "Capítulos de ${x.duration} min") else ""
        } else if (x.duration > 0) {
            bar.visibility = View.VISIBLE; bar.progress = (x.offset * 1000 / x.duration).toInt().coerceIn(0, 1000)
            info3.text = "Minuto ${x.offset / 60000} de ${x.duration / 60000} (-${maxOf(0L, (x.duration - x.offset) / 60000)})"
        } else { bar.visibility = View.INVISIBLE; info3.text = "" }
    }

    // Las portadas se guardan en el disco: al arrancar se leen de ahí, sin esperar a internet. Si falla, reintenta.
    private fun poster(u: String, img: ImageView, attempt: Int = 0) {
        cache[u]?.let { img.setImageBitmap(it); return }
        pool.execute {
            try {
                val f = java.io.File(cacheDir, "pc_" + u.hashCode() + ".img")
                if (!f.exists() || f.length() == 0L) {
                    val conn = URL(u.replaceFirst("http://", "https://")).openConnection()
                    conn.connectTimeout = 10000; conn.readTimeout = 15000
                    val tmp = java.io.File(f.path + ".tmp")
                    conn.getInputStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                    tmp.renameTo(f)
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }   // a mitad de tamaño: con 450 cajas cuida la memoria
                val bmp = BitmapFactory.decodeFile(f.path, opts)
                if (bmp != null) runOnUiThread { cache[u] = bmp; img.setImageBitmap(bmp); Diag.cover(this) } else f.delete()
            } catch (e: Exception) {
                if (attempt < 4) img.postDelayed({ poster(u, img, attempt + 1) }, 5000L)   // todavía sin internet: prueba de nuevo
            }
        }
    }
}
