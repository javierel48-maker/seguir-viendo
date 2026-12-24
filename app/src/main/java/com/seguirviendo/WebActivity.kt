package com.seguirviendo
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.content.DialogInterface
import kotlin.concurrent.thread
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import org.json.JSONObject
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap

// Navegador propio: solo abre las páginas de la lista, bloquea anuncios y ventanas emergentes, y se maneja con las flechas (cursor).
class WebActivity : Activity() {
    private val MP = ViewGroup.LayoutParams.MATCH_PARENT
    private lateinit var root: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var web: WebView
    private lateinit var bar: LinearLayout
    private lateinit var cursor: View
    private var btnSerie: Button? = null
    private var itemId = ""
    private var siteUrl = ""
    @Volatile private var unb: Set<String> = emptySet()   // dominios que desbloqueaste en esta página
    @Volatile private var bkd: Set<String> = emptySet()   // dominios que bloqueaste a mano en esta página
    @Volatile private var domSite = ""
    @Volatile private var errShown = false
    private var seriesUrl = ""
    private val allowed = HashSet<String>()
    private var cx = 0f
    private var cy = 0f
    private var full: View? = null
    private var fullCb: WebChromeClient.CustomViewCallback? = null
    private val ui = Handler(Looper.getMainLooper())
    private var ready = false
    private val seen = ConcurrentHashMap<String, Boolean>()   // servidores que cargó la página (true = bloqueado)
    private var maxed = false
    private var lastOk = 0L
    private var itemName = ""
    private var pendingSearch = false
    private var autoClean = false
    private var pendingPause: Runnable? = null
    private var unmuteUntil = 0L
    private var cleanOn = true
    private var autoMax = true
    private var autoSearch = true
    private var freeMode = false
    private var pause2 = false
    private var maxTried = false
    private var markedOnce = false
    private var pseudo = false
    private var noFsUntil = 0L
    private var btnConfirm: Button? = null
    private lateinit var opts: android.content.SharedPreferences
    private var hideCur: Runnable? = null
    private var staleLink = false
    private var cursorPlaced = false

    private val PADX get() = dp(28)
    private val PADT get() = dp(10)
    private val PADB get() = dp(14)
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun say(t: String) { Toast.makeText(this, t, Toast.LENGTH_SHORT).show() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        opts = getSharedPreferences("webopt", 0)
        cleanOn = opts.getBoolean("clean", true); autoSearch = opts.getBoolean("asearch", true)
        itemId = intent.getStringExtra("i") ?: ""
        freeMode = itemId.isBlank()
        val s = Store(this)
        val a = s.manual()
        var item: JSONObject? = null
        for (k in 0 until a.length()) if (a.getJSONObject(k).optString("id") == itemId) item = a.getJSONObject(k)
        siteUrl = if (freeMode) (intent.getStringExtra("site") ?: "") else (item?.optString("wsite") ?: "")
        itemName = item?.optString("name") ?: ""
        pendingSearch = itemName.isNotBlank() && autoSearch
        pause2 = opts.getBoolean("p2_" + WebUtil.host(siteUrl), false)
        autoMax = opts.getBoolean("amax_" + WebUtil.host(siteUrl), false)
        seriesUrl = item?.optString("wurl") ?: ""
        // Enlace guardado AUTOMÁTICAMENTE que no parece de esta serie: se ignora y se busca por nombre (el marcado a mano siempre se respeta).
        if (item?.optBoolean("wauto") == true && seriesUrl.isNotBlank() && nameTokens().isNotEmpty() && !pathHasName(seriesUrl)) { seriesUrl = ""; staleLink = true }
        if (siteUrl.isBlank()) { say("Esta caja no tiene página asociada"); finish(); return }
        allowed.add(WebUtil.host(siteUrl))
        val ws = s.webSites()
        for (k in 0 until ws.length()) allowed.add(WebUtil.host(ws.getString(k)))
        for (k in s.tempSites().keys()) allowed.add(WebUtil.host(k))
        buildUi()
        updateTempBtn()
        ready = true
        if (staleLink) say("El enlace guardado no parecía de esta serie: la busco por nombre")
        val okVid = seriesUrl.isNotBlank() && videoHost(WebUtil.host(seriesUrl)) && Regex("/video(embed)?/\\d+").containsMatchIn(seriesUrl)
        web.loadUrl(if (seriesUrl.isNotBlank() && !okVid) seriesUrl else siteUrl)   // si ya marcaste la serie, abre directo ahí
    }

    private fun button(text: String, sub: String, color: Int, act: () -> Unit): Button {
        val bt = Button(this)
        val sp = android.text.SpannableString(text + "\n" + sub)
        sp.setSpan(android.text.style.RelativeSizeSpan(0.72f), text.length + 1, sp.length, 0)
        sp.setSpan(android.text.style.ForegroundColorSpan(0xFFB9C4E8.toInt()), text.length + 1, sp.length, 0)
        bt.text = sp; bt.isAllCaps = false; bt.textSize = 10f; bt.setAutoSizeTextTypeUniformWithConfiguration(6, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP); bt.setTextColor(color); bt.maxLines = 2; bt.gravity = Gravity.CENTER
        bt.setLineSpacing(0f, 0.95f)
        bt.minWidth = 0; bt.minimumWidth = 0; bt.minHeight = 0; bt.minimumHeight = 0; bt.setPadding(dp(2), 0, dp(2), 0)
        bt.isFocusable = false
        bt.background = GradientDrawable().apply { setColor(0xFF06101F.toInt()); setStroke(dp(2), color); cornerRadius = dp(8).toFloat() }
        bt.setOnClickListener { act() }
        bar.addView(bt, LinearLayout.LayoutParams(0, dp(52), 1f).apply { leftMargin = dp(2); rightMargin = dp(2) })
        return bt
    }

    private fun buildUi() {
        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(PADX, PADT, PADX, PADB)   // márgenes seguros: el televisor corta los bordes
        bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(0xFF0B1B4D.toInt())
        bar.setPadding(dp(4), dp(4), dp(4), dp(4))
        web = WebView(this)
        setupWeb()

        val sky = 0xFF19E3FF.toInt(); val yellow = 0xFFFFD23F.toInt(); val magenta = 0xFFFF2E93.toInt()
        button("Atrás", "volver", sky) { goBackSmart() }
        button("Inicio", "portada", sky) { web.loadUrl(siteUrl) }
        btnSerie = button("Serie", "guardada", if (seriesUrl.isBlank()) 0xFF7A8AB8.toInt() else yellow) {
            if (freeMode) say("Esto funciona dentro de una caja")
            else if (seriesUrl.isBlank()) say("Todavía no marcaste el enlace de esta serie") else { say("Abro: " + WebUtil.host(seriesUrl) + (try { android.net.Uri.parse(seriesUrl).path ?: "" } catch (e: Exception) { "" }).take(60)); web.loadUrl(seriesUrl) }
        }
        button("Marcar", "serie", yellow) { saveLink() }
        button("Buscar", "por nombre", yellow) { searchAgain() }
        button("Nombre", "de búsqueda", yellow) { editSearchName() }
        button("Borrar", "enlace", yellow) { clearLink() }
        button("Agregar", "caja nueva", magenta) { addToShelf() }
        button("◀ Cap", "anterior", sky) { navChapter(-1) }
        button("Cap ▶", "siguiente", sky) { navChapter(1) }
        button("Visto", "capítulo", yellow) { markSeen() }
        button("Pausa", "pausa/sigue", yellow) { togglePause() }
        button("Subtít.", "del video", sky) { pickCaptions() }
        button("Maximizar", "completa", sky) { toggleMax() }
        button("Limpiar", "carteles", sky) { cleanOverlays() }
        button("Dominios", "y opciones", sky) { showHosts() }
        btnConfirm = button("Confirmar", "pág. temporal", magenta) { confirmTemp() }
        button("Salir", "estantería", magenta) { finish() }

        content.addView(bar, LinearLayout.LayoutParams(MP, dp(62)))
        content.addView(web, LinearLayout.LayoutParams(MP, 0, 1f))
        root.addView(content, FrameLayout.LayoutParams(MP, MP))

        cursor = object : View(this@WebActivity) {
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 3f }
            val path = Path()
            override fun onDraw(c: Canvas) {
                val u = resources.displayMetrics.density
                path.reset()
                path.moveTo(cx, cy); path.lineTo(cx, cy + 22f * u); path.lineTo(cx + 6f * u, cy + 17f * u)
                path.lineTo(cx + 11f * u, cy + 27f * u); path.lineTo(cx + 15f * u, cy + 25f * u)
                path.lineTo(cx + 10f * u, cy + 15f * u); path.lineTo(cx + 17f * u, cy + 15f * u); path.close()
                c.drawPath(path, fill); c.drawPath(path, line)
            }
        }
        root.addView(cursor, FrameLayout.LayoutParams(MP, MP))
        setContentView(root)
        root.post { cx = root.width / 2f; cy = root.height / 2f; cursor.invalidate() }
    }

    private fun setupWeb() {
        val st = web.settings
        st.javaScriptEnabled = true
        st.domStorageEnabled = true
        st.javaScriptCanOpenWindowsAutomatically = false
        st.mediaPlaybackRequiresUserGesture = false   // ok.ru no debe arrancar mudo
        st.setSupportMultipleWindows(true)
        st.allowFileAccess = false
        st.allowContentAccess = false
        st.builtInZoomControls = false
        st.useWideViewPort = true
        st.loadWithOverviewMode = true
        st.userAgentString = st.userAgentString.replace("; wv", "").replace(" Mobile", "")
        if (Build.VERSION.SDK_INT >= 26) st.safeBrowsingEnabled = true
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        web.setDownloadListener { _, _, _, _, _ -> say("Las descargas están bloqueadas") }

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                val sch = u.scheme ?: ""
                if (sch != "http" && sch != "https") return true
                if (!r.isForMainFrame) return false
                if (hostAllowed(u.host ?: "") || videoHost(u.host ?: "")) return false
                say("Bloqueado: " + (u.host ?: ""))
                return true
            }

            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                val h = r.url.host ?: ""
                val bl = blockedNow(r.url)
                if (h.isNotEmpty() && seen.size < 300) seen[h] = bl || (seen[h] == true)
                if (bl) return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                return null
            }

            // Aviso claro cuando el reproductor (un marco de la página) no responde: error del servidor y no un bloqueo nuestro.
            override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, e: WebResourceResponse) {
                if (r.isForMainFrame || e.statusCode < 400 || errShown) return
                if (!(r.requestHeaders?.get("Accept") ?: "").contains("text/html")) return
                if (blockedNow(r.url)) return
                errShown = true
                val h = r.url.host ?: ""
                ui.post { Toast.makeText(this@WebActivity, "El servidor de video no responde ($h: error ${e.statusCode}). No es un bloqueo: probá otro capítulo o más tarde.", Toast.LENGTH_LONG).show() }
            }

            override fun onPageStarted(v: WebView, url: String?, icon: Bitmap?) {
                errShown = false
                // v50: cookies de terceros solo mientras estás en OK.ru (su reproductor guarda la sesión en otro dominio); en el resto siguen bloqueadas.
                try {
                    val sh = try { android.net.Uri.parse(url ?: "").host ?: "" } catch (e: Exception) { "" }
                    CookieManager.getInstance().setAcceptThirdPartyCookies(web, videoHost(sh))
                } catch (e: Throwable) { }
                cursorPlaced = false; maxTried = false; pseudo = false
                if (maxed) { maxed = false; bar.visibility = View.VISIBLE; cursor.visibility = View.VISIBLE }
            }

            // v53: si el navegador interno se queda sin memoria, la app NO se cae: avisa y vuelve a la estantería.
            override fun onRenderProcessGone(v: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                try { ExitLog.note(applicationContext, "el navegador interno " + (if (detail.didCrash()) "se cayó" else "lo cerró el sistema por falta de memoria") + " en " + WebUtil.host(siteUrl)) } catch (e: Throwable) { }
                runOnUiThread { android.widget.Toast.makeText(this@WebActivity, "El navegador interno se quedó sin memoria. Vuelvo a la estantería.", android.widget.Toast.LENGTH_LONG).show(); finish() }
                return true
            }

            override fun onPageFinished(v: WebView, url: String?) {
                val uh = try { android.net.Uri.parse(url ?: "").host ?: "" } catch (e: Exception) { "" }
                val up = try { android.net.Uri.parse(url ?: "").path ?: "" } catch (e: Exception) { "" }
                try { ExitLog.screen(applicationContext, "navegador: " + uh + up.take(40)) } catch (e: Throwable) { }
                // En las listas y el login de OK.ru no se limpia nada solo (escondía el menú de tres rayas); en el reproductor sí.
                val okList = videoHost(uh) && !up.contains("videoembed")
                if (cleanOn && !okList) v.evaluateJavascript(AdBlock.CLEAN_JS, null); v.evaluateJavascript(AdBlock.FS_JS, null); if (!okList) v.evaluateJavascript(AdBlock.OBS_JS, null)
                if (videoHost(uh)) { unmuteUntil = SystemClock.uptimeMillis() + 12000; ui.removeCallbacks(unmuter); ui.post(unmuter) }
                ui.postDelayed({ if (ready && cleanOn && !okList) web.evaluateJavascript(AdBlock.BANNER_JS, null) }, 2500)
                ui.postDelayed({ if (ready && cleanOn && !okList) web.evaluateJavascript(AdBlock.BANNER_JS, null) }, 6000)
                checkEpisodePage(url)
                scheduleMark()
                scheduleAutoMax(url)
                cursor.visibility = View.VISIBLE; scheduleHide()
                if (pendingSearch) {
                    pendingSearch = false
                    // Si no hay enlace marcado, o el enlace marcado terminó en la página de inicio: busca el título en el buscador de la página
                    val path = try { android.net.Uri.parse(url ?: "").path ?: "/" } catch (e: Exception) { "/" }
                    if (seriesUrl.isBlank() || path.isEmpty() || path == "/") autoSearch()
                }
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            // Ventanas nuevas: solo si las pediste vos con un toque y van al reproductor de video (ok.ru): se abren en esta misma pantalla.
            override fun onCreateWindow(v: WebView?, dialog: Boolean, gesture: Boolean, msg: Message?): Boolean {
                if (!gesture || msg == null) return false
                val tmp = WebView(this@WebActivity)
                var done = false
                fun take(url: String?) {
                    if (done || url.isNullOrBlank() || url == "about:blank") return
                    done = true
                    ui.post { handleNewWindow(url); try { tmp.destroy() } catch (e: Exception) { } }
                }
                tmp.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, r: WebResourceRequest): Boolean { take(r.url.toString()); return true }
                    override fun onPageStarted(view: WebView, url: String?, icon: Bitmap?) { take(url) }
                }
                (msg.obj as WebView.WebViewTransport).webView = tmp
                msg.sendToTarget()
                ui.postDelayed({ if (!done) { done = true; try { tmp.destroy() } catch (e: Exception) { } } }, 15000)
                return true
            }
            override fun onShowCustomView(view: View, cb: CustomViewCallback) {
                if (full != null || SystemClock.uptimeMillis() < noFsUntil) { cb.onCustomViewHidden(); return }
                full = view; fullCb = cb
                content.visibility = View.GONE
                root.addView(view, FrameLayout.LayoutParams(MP, MP))
                cursor.bringToFront()
            }
            override fun onHideCustomView() { hideFull() }
        }
    }

    private fun videoHost(h: String): Boolean {
        val x = WebUtil.strip(h)
        return x == "ok.ru" || x.endsWith(".ok.ru") || x == "okcdn.ru" || x.endsWith(".okcdn.ru")
    }

    private fun handleNewWindow(url: String) {
        val u = android.net.Uri.parse(url)
        val h = u.host ?: ""
        if (videoHost(h)) {
            // ok.ru/video/123 -> el reproductor solo (ok.ru/videoembed/123), que ocupa toda la pantalla
            val m = Regex("^https?://(m\\.)?ok\\.ru/video/(\\d+)").find(url)
            web.loadUrl(if (m != null) "https://ok.ru/videoembed/" + m.groupValues[2] else url)
            say("Abriendo el video…")
        } else if (hostAllowed(h)) web.loadUrl(url)
        else say("Ventana bloqueada: " + h)
    }

    // ---- Agregar a la estantería lo que estás viendo (busca el título en TMDB) ----
    private fun cleanTitle(raw: String?): String {
        var t = (raw ?: "").trim()
        for (sep in arrayOf(" | ", " - ", " – ", " — ", " :: ")) if (t.contains(sep)) { t = t.substringBefore(sep).trim() }
        t = t.replace(Regex("(?i)^(ver|mirar)\\s+"), "").replace(Regex("\\(\\d{4}\\)"), "")
            .replace(Regex("(?i)\\s+(online|gratis|completa|película completa|pelicula completa|hd)\\b.*$"), "").trim()
        return t
    }

    private fun addToShelf() {
        val st = Store(this)
        val key = st.tmdbKey
        if (key.isNullOrBlank()) { say("Falta la clave de TMDB (Más… → Clave de TMDB)"); return }
        val url = web.url ?: ""
        val host = WebUtil.host(url)
        if (!url.startsWith("https://") || !hostAllowed(host)) { say("Volvé a la página de la película o serie (no al video) y probá de nuevo"); return }
        if (Sync.entries.size >= 9 * 50) { say("La estantería está llena: borrá alguna caja"); return }
        val input = EditText(this)
        input.hint = "Título original o en inglés"; input.inputType = InputType.TYPE_CLASS_TEXT; input.setSingleLine(); input.imeOptions = EditorInfo.IME_ACTION_SEARCH
        val guess = cleanTitle(web.title)
        // Solo se sugiere el título de la página si parece un nombre (corto); si no, el cuadro queda vacío.
        if (guess.isNotBlank() && guess.length <= 45 && guess.split(" ").size <= 6 && !videoHost(host) && !WebUtil.strip(host).startsWith(guess.lowercase().replace(" ", ""))) input.setText(guess)
        val dlg = AlertDialog.Builder(this).setTitle("Agregar a la estantería: ¿cómo se llama?").setView(input)
            .setPositiveButton("Buscar", null).setNegativeButton("Salir", null).create()
        val go = {
            val q = input.text.toString().trim()
            if (q.isNotBlank()) { dlg.dismiss(); searchAndAdd(key, q, url, host) }
        }
        dlg.setOnShowListener { dlg.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener { go() } }
        input.setOnEditorActionListener { _, _, _ -> go(); true }
        input.setOnKeyListener { _, code, ev ->
            if (code == KeyEvent.KEYCODE_DPAD_DOWN && ev.action == KeyEvent.ACTION_DOWN) { dlg.getButton(DialogInterface.BUTTON_POSITIVE).requestFocus(); true } else false
        }
        dlg.show()
    }

    private fun searchAndAdd(key: String, q: String, url: String, host: String) {
        thread {
            try {
                val hits = Tmdb.search(key, q)
                runOnUiThread {
                    if (hits.isEmpty()) { say("Sin resultados en TMDB"); return@runOnUiThread }
                    val names = hits.map {
                        it.title + (if (it.english.isNotBlank() && it.english != it.title) " / ${it.english}" else "") +
                            (if (it.year.isNotBlank()) " (${it.year})" else "") + " · " + (if (it.tv) "Serie" else "Película")
                    }.toTypedArray()
                    AlertDialog.Builder(this).setTitle("¿Cuál es?").setItems(names) { _, i -> saveToShelf(key, hits[i], url, host) }
                        .setNegativeButton("Salir", null).show()
                }
            } catch (e: Exception) { runOnUiThread { say("No pude conectar con TMDB: " + (e.message ?: "")) } }
        }
    }

    private fun saveToShelf(key: String, hit: Tmdb.Hit, url: String, host: String) {
        thread {
            val st = Store(this)
            val id = (if (hit.tv) "mt" else "mm") + hit.id
            var exists = false
            val a = st.manual()
            for (k in 0 until a.length()) if (a.getJSONObject(k).optString("id") == id) exists = true
            val inf = try { Tmdb.info(key, hit.id, hit.tv) } catch (e: Exception) { Tmdb.Info(0, hit.year) }
            // la página principal es la de la lista permitida que corresponde a este servidor
            var site = "https://" + host + "/"
            val ws = st.webSites()
            for (k in 0 until ws.length()) if (WebUtil.host(ws.getString(k)) == host) site = ws.getString(k)
            val o = JSONObject().put("id", id).put("name", hit.title).put("type", if (hit.tv) "series" else "movie")
                .put("poster", hit.poster ?: "").put("pkg", "web:$host").put("label", "Web")
                .put("rt", if (inf.runtime > 0) inf.runtime else -1).put("yr", inf.year.ifBlank { hit.year })
                .put("last", System.currentTimeMillis()).put("wsite", site).put("wurl", url)
            st.addManual(o)
            runOnUiThread { say(if (exists) "Ya estaba: la actualicé con esta página" else "Agregada a la estantería: " + hit.title) }
        }
    }

    // v53: Atrás que no se queda trabado: si la página no vuelve (reemplaza su propio historial), abre la portada del sitio.
    private fun goBackSmart() {
        if (web.canGoBack()) {
            val before = web.url
            web.goBack()
            ui.postDelayed({
                if (ready && full == null && web.url == before) { say("No pudo volver: abro la portada del sitio"); web.loadUrl(siteUrl) }
            }, 1800)
        } else if ((web.url ?: "") != siteUrl && siteUrl.isNotBlank()) { say("Primera página: abro la portada del sitio"); web.loadUrl(siteUrl) }
        else say("Estás en la primera página. Salir te lleva a la estantería")
    }

    private var upTop = 0
    private fun hideFull() {
        noFsUntil = SystemClock.uptimeMillis() + 4000   // corta el bucle: OK.ru vuelve a pedir pantalla completa apenas la cerrás
        val v = full ?: run { content.visibility = View.VISIBLE; return }
        full = null
        root.removeView(v)
        content.visibility = View.VISIBLE
        val cb = fullCb
        fullCb = null
        cb?.onCustomViewHidden()
    }

    private fun hostAllowed(h: String): Boolean {
        val x = WebUtil.strip(h)
        return allowed.any { x == it || x.endsWith(".$it") }
    }

    private fun saveLink() {
        if (freeMode) { say("Esto funciona dentro de una caja"); return }
        val u = web.url ?: return
        if (!u.startsWith("https://") || !hostAllowed(WebUtil.host(u))) { say("Esta página no se puede marcar"); return }
        Store(this).setWebLink(itemId, u)
        seriesUrl = u
        btnSerie?.let { it.setTextColor(0xFFFFD23F.toInt()); (it.background as? GradientDrawable)?.setStroke(dp(2), 0xFFFFD23F.toInt()) }
        val pth = try { android.net.Uri.parse(u).path ?: "" } catch (e: Exception) { "" }
        if (pth.length <= 1) say("Guardé solo la página de inicio: esa página no tiene dirección propia, así que al abrir se buscará por nombre")
        else say("Listo, enlace guardado: " + WebUtil.host(u) + pth.take(60))
    }

    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        if (!ready) return super.dispatchKeyEvent(ev)
        val k = ev.keyCode
        if (k == KeyEvent.KEYCODE_BACK) {
            if (ev.action == KeyEvent.ACTION_UP) { if (full != null) hideFull() else if (maxed) { if (cleanOn && !pseudo) web.evaluateJavascript(AdBlock.CLEAN_OVERLAYS_JS, null); toggleMax() } else if (web.canGoBack()) goBackSmart() else finish() }
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (ev.action == KeyEvent.ACTION_DOWN) moveCursor(k, ev.repeatCount)
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) {
                scheduleHide()
                val now = SystemClock.uptimeMillis()
                if (maxed || full != null) {
                    // Maximizado (o pantalla completa propia del video): un OK = pausa/play (con una pequeña espera), doble OK = volver a lo normal
                    if (now - lastOk < 500 && pendingPause != null) {
                        pendingPause?.let { ui.removeCallbacks(it) }; pendingPause = null
                        toggleMax(); lastOk = 0L
                    } else {
                        lastOk = now
                        val r = Runnable { pendingPause = null; togglePause() }
                        pendingPause = r
                        ui.postDelayed(r, 450)
                    }
                } else {
                    tap()
                    // Doble OK sobre la página = maximizar el video
                    if (now - lastOk < 500 && cy > barBottom()) { toggleMax(); lastOk = 0L } else lastOk = now
                }
            }
            return true
        }
        return super.dispatchKeyEvent(ev)
    }

    // Las flechas mueven el cursor; contra el borde de abajo o de arriba de la página, la desplazan.
    private fun moveCursor(k: Int, rep: Int) {
        val d = resources.displayMetrics.density
        val step = (14 + minOf(rep, 20) * 3) * d
        val w = root.width.toFloat()
        val h = root.height.toFloat()
        val barH = barBottom()
        val scroll = ((70 + minOf(rep, 10) * 12) * d).toInt()
        when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT -> cx -= step
            KeyEvent.KEYCODE_DPAD_RIGHT -> cx += step
            KeyEvent.KEYCODE_DPAD_UP ->
                if (full != null && cy <= PADT + 8 * d) {   // v53: en la pantalla completa propia del video, dos veces arriba en el borde = salir (para volver a la barra)
                    upTop++
                    if (upTop >= 2) { upTop = 0; hideFull(); say("Salí de la pantalla completa") }
                } else if (full == null && cy <= barH + 40 * d && cy > barH && web.canScrollVertically(-1)) web.scrollBy(0, -scroll) else { upTop = 0; cy -= step }
            KeyEvent.KEYCODE_DPAD_DOWN ->
                if (full == null && cy >= h - 40 * d && web.canScrollVertically(1)) web.scrollBy(0, scroll) else cy += step
        }
        cx = cx.coerceIn(PADX.toFloat(), w - PADX - 1f)
        cy = cy.coerceIn(PADT.toFloat(), h - PADB - 1f)
        cursor.visibility = View.VISIBLE; scheduleHide()
        cursor.invalidate()
    }

    private fun barBottom(): Float = if (bar.visibility == View.VISIBLE) bar.bottom.toFloat() else PADT.toFloat()

    // Con el video maximizado el cursor se esconde a los 3 segundos y reaparece al mover las flechas.
    private fun scheduleHide() {
        hideCur?.let { ui.removeCallbacks(it) }
        val r = Runnable { cursor.visibility = View.INVISIBLE }
        hideCur = r; ui.postDelayed(r, 3000)
    }

    // OK = un toque en el lugar donde está el cursor.
    private fun tap() = tapAt(cx, cy)

    private fun tapAt(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        root.dispatchTouchEvent(down)
        down.recycle()
        ui.postDelayed({
            val t2 = SystemClock.uptimeMillis()
            val up = MotionEvent.obtain(t, t2, MotionEvent.ACTION_UP, x, y, 0)
            up.source = InputDevice.SOURCE_TOUCHSCREEN
            root.dispatchTouchEvent(up)
            up.recycle()
        }, 60)
    }

    private val unmuter = object : Runnable {
        override fun run() {
            if (!ready || SystemClock.uptimeMillis() > unmuteUntil) return
            web.evaluateJavascript(AdBlock.UNMUTE_JS, null)
            ui.postDelayed(this, 1000)
        }
    }

    // Pausa/Play: primero con el video de la página; si no se alcanza (video dentro de otro marco), toca el centro de la pantalla.
    private fun togglePause() {
        if (full != null) {   // pantalla completa propia del video (OK.ru): primero pausa directa, si no se puede, un toque en el medio
            web.evaluateJavascript(AdBlock.PAUSE_JS) { r ->
                if ((r ?: "0").replace("\"", "") != "1") {
                    tapAt(root.width / 2f, root.height / 2f)
                    if (pause2) ui.postDelayed({ tapAt(root.width / 2f, root.height / 2f) }, 450)   // si el reproductor con el primer toque solo muestra controles
                }
            }
            return
        }
        if (pseudo) {   // reproductor de OK.ru en pantalla completa: un toque en el medio (muestra controles y pausa/reanuda)
            val loc = IntArray(2); web.getLocationOnScreen(loc)
            val rl = IntArray(2); root.getLocationOnScreen(rl)
            tapAt((loc[0] - rl[0]) + web.width / 2f, (loc[1] - rl[1]) + web.height / 2f)
            return
        }
        web.evaluateJavascript(AdBlock.PAUSE_JS) { r ->
            if ((r ?: "0").replace("\"", "") != "1") {
                val loc = IntArray(2); web.getLocationOnScreen(loc)
                val rl = IntArray(2); root.getLocationOnScreen(rl)
                val px = (loc[0] - rl[0]) + web.width / 2f; val py = (loc[1] - rl[1]) + web.height / 2f
                tapAt(px, py)
                if (pause2) ui.postDelayed({ tapAt(px, py) }, 450)   // algunos reproductores (animados) con el primer toque solo muestran los controles
            }
        }
    }

    // Palabras del nombre de la serie (sin acentos), para comprobar que un enlace es de la misma serie.
    private fun nameTokens(): List<String> {
        val n = java.text.Normalizer.normalize((itemName + " " + (if (itemId.isBlank()) "" else (Store(this).esTitle(itemId) ?: ""))).lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        val stop = setOf("the", "los", "las", "del", "and", "una", "uno", "con", "por", "para", "que")
        return n.split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it !in stop }
    }
    private fun pathHasName(u: String): Boolean {
        val t = nameTokens()
        if (t.isEmpty()) return false
        val p = (try { android.net.Uri.parse(u).path ?: "" } catch (e: Exception) { "" }).lowercase()
        return t.any { p.contains(it) }
    }

    // Capítulo anterior/siguiente: usa los botones del propio sitio y no te lleva a otra serie.
    private fun navChapter(dir: Int) {
        val cur = web.url ?: ""
        web.evaluateJavascript(AdBlock.navJs(dir)) { r ->
            val v = try { org.json.JSONArray("[" + (r ?: "\"0\"") + "]").getString(0) } catch (e: Exception) { "0" }
            val no = if (dir > 0) "No encontré el capítulo siguiente" else "No encontré el capítulo anterior"
            when {
                v == "C" -> {}
                v.startsWith("H:") -> {
                    val t = v.substring(2)
                    val th = WebUtil.strip(WebUtil.host(t))
                    if (!t.startsWith("http") || !hostAllowed(th)) say("Ese enlace sale de las páginas permitidas: no lo abro")
                    else if (nameTokens().isNotEmpty() && pathHasName(cur) && !pathHasName(t)) say("Ese capítulo parece de otra serie: no lo abro")
                    else web.evaluateJavascript("location.replace(" + JSONObject.quote(t) + ")", null)
                }
                else -> say(no)
            }
        }
    }

    // ---- Capítulos vistos ----
    private fun epKey(u: String): String {
        val uri = try { android.net.Uri.parse(u) } catch (e: Exception) { return "" }
        val h = WebUtil.strip(uri.host ?: "")
        val p = uri.path ?: ""
        val m = Regex("/video(?:embed)?/(\\d+)").find(p)
        if ((h == "ok.ru" || h.endsWith(".ok.ru")) && m != null) return "ok:" + m.groupValues[1]
        val pp = p.trimEnd('/').lowercase()
        return if (pp.isEmpty()) "" else h + pp
    }

    private fun markSeen() {
        if (freeMode) { say("Esto funciona dentro de una caja"); return }
        val key = epKey(web.url ?: "")
        if (key.isEmpty()) { say("Entrá a un capítulo para marcarlo como visto"); return }
        val st = Store(this)
        if (st.isWatched(itemId, key)) { st.removeWatched(itemId, key); say("Quité la marca de visto aquí (en Trakt no se desmarca desde la app)"); runMark(); return }
        st.addWatched(itemId, key)
        say("Capítulo marcado como visto")
        saveNextLink()
        askTrakt()
    }

    // Después de marcar: ofrece registrarlo también en Trakt (serie: el próximo capítulo que le falta; película: entera).
    private fun askTrakt() {
        val st = Store(this)
        val tmdb = itemId.drop(2).toIntOrNull()
        if (tmdb == null || !(itemId.startsWith("mt") || itemId.startsWith("mm"))) return
        if (!Trakt.connected(st)) { say("Marcado aquí. Trakt no está conectado, así que no lo registré allá"); return }
        thread {
            try {
                if (itemId.startsWith("mm")) {
                    runOnUiThread {
                        AlertDialog.Builder(this).setTitle("Trakt").setMessage("¿Registrar \"$itemName\" como vista en Trakt?")
                            .setPositiveButton("Sí") { _, _ -> thread {
                                try { val ok = Trakt.markMovie(Store(this), tmdb); runOnUiThread { say(if (ok) "Registrada en Trakt" else "Trakt no encontró la película") } }
                                catch (x: Exception) { runOnUiThread { say("Error con Trakt: " + (x.message ?: "")) } }
                            } }.setNegativeButton("No", null).show()
                    }
                    return@thread
                }
                val tid = Trakt.showId(st, tmdb)
                if (tid == null) { runOnUiThread { say("Trakt no encontró esta serie") }; return@thread }
                val nx = Trakt.next(st, tid)
                if (nx == null) { runOnUiThread { say("Trakt no tiene un próximo capítulo para marcar") }; return@thread }
                val title = try { Trakt.pending(st, tid).firstOrNull { it.season == nx.first && it.number == nx.second }?.title ?: "" } catch (e: Exception) { "" }
                runOnUiThread {
                    val lbl = "T${nx.first}E${nx.second}" + (if (title.isNotBlank()) " – \"$title\"" else "")
                    AlertDialog.Builder(this).setTitle("Trakt").setMessage("¿Registrar $lbl como visto en Trakt?")
                        .setPositiveButton("Sí") { _, _ -> thread {
                            try { val n = Trakt.markEpisodes(Store(this), tid, listOf(Trakt.Pending(nx.first, nx.second, title))); if (n > 0) refreshCounter(tid); runOnUiThread { say(if (n > 0) "Registrado en Trakt: $lbl" else "Trakt no lo registró") } }
                            catch (x: Exception) { runOnUiThread { say("Error con Trakt: " + (x.message ?: "")) } }
                        } }.setNegativeButton("No", null).show()
                }
            } catch (x: Exception) { runOnUiThread { say("No pude hablar con Trakt: " + (x.message ?: "")) } }
        }
    }

    // Al marcar Visto, la caja queda lista para abrir en el capítulo SIGUIENTE (sin moverte de acá). Si no hay botón siguiente, queda en este.
    private fun saveNextLink() {
        val cur = web.url ?: return
        val ch = WebUtil.strip(WebUtil.host(cur))
        if (!cur.startsWith("https://") || videoHost(ch) || ch != WebUtil.strip(WebUtil.host(siteUrl))) return
        val cp = try { android.net.Uri.parse(cur).path ?: "" } catch (e: Exception) { "" }
        if (cp.length <= 1) return
        web.evaluateJavascript(AdBlock.navJsDry(1)) { r ->
            val v = try { JSONArray("[" + (r ?: "\"0\"") + "]").getString(0) } catch (e: Exception) { "0" }
            var t = cur
            if (v.startsWith("H:")) {
                val n = v.substring(2)
                val np = try { android.net.Uri.parse(n).path ?: "" } catch (e: Exception) { "" }
                val sameHost = WebUtil.strip(WebUtil.host(n)) == ch
                val otherSeries = nameTokens().isNotEmpty() && pathHasName(cur) && !pathHasName(n)
                if (n.startsWith("https://") && sameHost && np.length > 1 && !otherSeries) t = n
            }
            Store(this).setWebLink(itemId, t); seriesUrl = t; serieStyle(true)
            say(if (t != cur) "La caja abrirá en el capítulo siguiente" else "La caja abrirá en este capítulo")
        }
    }

    // Después de registrar en Trakt, actualiza cuántos capítulos faltan en la estantería.
    private fun refreshCounter(tid: Int) {
        try {
            val st = Store(this)
            val pr = Trakt.progress(st, tid.toString())
            st.setNext(itemId, tid, pr.next?.first ?: 0, pr.next?.second ?: 0, pr.left)
            st.setLeft(itemId, pr.left, pr.lastWatched)
            Sync.rebuild(applicationContext)
        } catch (e: Exception) { }
    }

    // Apaga los capítulos vistos de la lista y deja el cursor sobre el siguiente. Corre liviano: solo si hay capítulos marcados.
    private fun scheduleMark() {
        ui.postDelayed({ runMark() }, 900)
        ui.postDelayed({ runMark() }, 3000)
    }
    private fun runMark() {
        if (!ready) return
        val w = Store(this).watched(itemId)
        if (w.length() == 0 && !markedOnce) return
        if (w.length() > 0) markedOnce = true
        web.evaluateJavascript(AdBlock.MARK_JS.replace("__W__", w.toString())) { r ->
            val v = try { JSONArray("[" + (r ?: "\"\"") + "]").getString(0) } catch (e: Exception) { "" }
            val p = v.split(",")
            if (p.size == 2 && !cursorPlaced && !maxed) {
                val x = p[0].toFloatOrNull(); val y = p[1].toFloatOrNull()
                if (x != null && y != null) {
                    val l = IntArray(2); web.getLocationOnScreen(l)
                    val rl = IntArray(2); root.getLocationOnScreen(rl)
                    @Suppress("DEPRECATION") val sc = web.scale
                    cx = ((l[0] - rl[0]) + x * sc).coerceIn(0f, root.width - 1f)
                    cy = ((l[1] - rl[1]) + y * sc).coerceIn(0f, root.height - 1f)
                    cursorPlaced = true
                    cursor.invalidate()
                }
            }
        }
    }

    private fun serieStyle(on: Boolean) {
        val c = if (on) 0xFFFFD23F.toInt() else 0xFF7A8AB8.toInt()
        btnSerie?.let { it.setTextColor(c); (it.background as? GradientDrawable)?.setStroke(dp(2), c) }
    }

    // Busca la serie por su nombre en la página, SIN borrar el enlace guardado.
    private fun searchAgain() {
        if (freeMode) { say("Esto funciona dentro de una caja"); return }
        pendingSearch = true
        say("Busco la serie por nombre…")
        web.loadUrl(siteUrl)
    }

    private fun clearLink() {
        if (freeMode) { say("Esto funciona dentro de una caja"); return }
        if (seriesUrl.isBlank()) { say("No hay enlace guardado para borrar"); return }
        AlertDialog.Builder(this).setTitle("Borrar enlace").setMessage("¿Borrar el enlace guardado de esta serie?\n" + seriesUrl.take(120))
            .setPositiveButton("Borrar") { _, _ -> Store(this).setWebLink(itemId, ""); seriesUrl = ""; serieStyle(false); say("Enlace borrado") }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun updateTempBtn() { btnConfirm?.visibility = if (Store(this).isTempHost(WebUtil.host(siteUrl))) View.VISIBLE else View.GONE }
    private fun confirmTemp() {
        val h = WebUtil.host(siteUrl)
        if (Store(this).confirmTempHost(h)) say("Página confirmada: $h") else say("Esta página ya es definitiva")
        updateTempBtn()
    }

    private fun scheduleAutoMax(url: String?) {
        val u = url ?: return
        if (!autoMax) return
        val pth = try { android.net.Uri.parse(u).path ?: "" } catch (e: Exception) { "" }
        if (pth.length <= 1) return
        if (!(videoHost(WebUtil.host(u)) || pathHasName(u) || Regex("(?i)(cap|episod|ver-|watch|video|/\\d)").containsMatchIn(pth))) return
        for (d in longArrayOf(2500L, 6000L)) ui.postDelayed({
            if (!ready || maxed || maxTried || web.url != u) return@postDelayed
            web.evaluateJavascript(AdBlock.PLAYER_JS) { r ->
                if ((r ?: "").replace("\"", "") == "true" && !maxed && !maxTried) { maxTried = true; toggleMax(true) }
            }
        }, d)
    }

    // Guarda solo la página del capítulo donde estás (mismo sitio, con reproductor), para que al abrir la caja vuelvas ahí.
    private fun checkEpisodePage(url: String?) {
        val u = url ?: return
        if (!u.startsWith("https://") || u == seriesUrl) return
        if (WebUtil.strip(WebUtil.host(u)) != WebUtil.strip(WebUtil.host(siteUrl))) return
        if (videoHost(WebUtil.host(u)) || videoHost(WebUtil.host(siteUrl))) return   // OK.ru: no se toca el enlace que marcaste
        if (!pathHasName(u)) return   // solo si la dirección lleva el nombre de esta serie
        val pth = try { android.net.Uri.parse(u).path ?: "" } catch (e: Exception) { "" }
        if (pth.length <= 1) return
        ui.postDelayed({
            if (!ready || web.url != u) return@postDelayed
            web.evaluateJavascript(AdBlock.PLAYER_JS) { r ->
                if ((r ?: "").replace("\"", "") == "true" && u != seriesUrl) {
                    Store(this).setWebLink(itemId, u, true)
                    seriesUrl = u
                    serieStyle(true)
                    say("Guardé el capítulo donde estás")
                }
            }
        }, 1500)
    }

    // Al salir con Home (o cambiar de app) el navegador se cierra: al volver se ve la estantería, no la página.
    override fun onUserLeaveHint() { finish() }

    private fun toggleMax(auto: Boolean = false) {
        if (full != null) { hideFull(); return }   // doble OK cierra la pantalla completa propia del video
        // Reproductor de OK.ru (la página ya ES el video a pantalla completa): no se toca el video, solo se esconden/muestran la barra y el cursor.
        if (pseudo) { pseudo = false; maxed = false; bar.visibility = View.VISIBLE; cursor.visibility = View.VISIBLE; scheduleHide(); return }
        val cu = web.url ?: ""
        if (videoHost(WebUtil.host(cu)) && (try { android.net.Uri.parse(cu).path ?: "" } catch (e: Exception) { "" }).contains("video")) {
            pseudo = true; maxed = true; bar.visibility = View.GONE
            if (!auto) say("Pantalla completa. Doble OK o Atrás para volver"); scheduleHide()
            return
        }
        web.evaluateJavascript(AdBlock.MAX_JS) { r ->
            when ((r ?: "").replace("\"", "")) {
                "on" -> { maxed = true; bar.visibility = View.GONE; say("Maximizado. Atrás para volver"); if (cleanOn) web.evaluateJavascript(AdBlock.CLEAN_OVERLAYS_JS, null); startCleaner(); scheduleHide() }
                "off" -> { maxed = false; bar.visibility = View.VISIBLE; cursor.visibility = View.VISIBLE }
                else -> if (!auto) say("No encontré un video en esta página")
            }
        }
    }

    // Escribe el título en el buscador de la página y lo envía (sirve para la mayoría de los sitios).
    // v52: sin puntos suspensivos ni signos raros (TMDB escribe "Título..." y las páginas suelen tenerlo sin eso); o el nombre que el usuario guardó para esta caja.
    private fun searchTerm(): String {
        val saved = if (itemId.isBlank()) null else Store(this).searchName(itemId)
        if (saved != null) return saved
        val t = itemName.replace("…", " ").replace(Regex("\\.{2,}"), " ").replace(Regex("[¿?¡!\"“”]"), " ").replace(Regex("\\s+"), " ").trim().trimEnd(':', ';', ',', '.', ' ')
        return if (t.isBlank()) itemName else t
    }

    private fun editSearchName() {
        if (freeMode) { say("Esto funciona dentro de una caja"); return }
        val input = EditText(this)
        input.inputType = InputType.TYPE_CLASS_TEXT; input.setSingleLine(); input.imeOptions = EditorInfo.IME_ACTION_DONE
        input.setText(searchTerm()); input.selectAll()
        val dlg = AlertDialog.Builder(this).setTitle("Nombre para buscar en las páginas").setView(input)
            .setPositiveButton("Guardar y buscar", null).setNeutralButton("Volver al original", null).setNegativeButton("Salir", null).create()
        val save = { n: String ->
            Store(this).setSearchName(itemId, n); dlg.dismiss()
            pendingSearch = true; say("Busco: " + searchTerm()); web.loadUrl(siteUrl)
        }
        dlg.setOnShowListener {
            dlg.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener { val n = input.text.toString().trim(); if (n.isNotBlank()) save(n) }
            dlg.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener { save("") }
        }
        input.setOnEditorActionListener { _, _, _ -> val n = input.text.toString().trim(); if (n.isNotBlank()) save(n); true }
        input.setOnKeyListener { _, code, ev ->
            if (code == KeyEvent.KEYCODE_DPAD_DOWN && ev.action == KeyEvent.ACTION_DOWN) { dlg.getButton(DialogInterface.BUTTON_POSITIVE).requestFocus(); true } else false
        }
        dlg.show()
    }

    // v53: subtítulos del video, elegidos desde una lista nuestra (con flechas) sin usar el menú CC de la página, que se achica y no deja bajar.
    // Busca en tres lugares: la lista del reproductor JW, el menú de subtítulos de la propia página (si está abierto) y las pistas del video.
    private fun pickCaptions() {
        val js = """(function(){var R={s:'',c:0,l:[],i:''};
try{var p=jwplayer();var l=p.getCaptionsList()||[];R.i='jw:'+l.length;if(l.length>1){R.s='jw';R.c=p.getCurrentCaptions();for(var i=0;i<l.length;i++)R.l.push(String(l[i].label||l[i].id||('Pista '+i)));return JSON.stringify(R);}}catch(e){R.i='sin jw'}
try{var all=document.querySelectorAll('div,ul,section,aside'),pn=null;
for(var i=0;i<all.length;i++){var e=all[i],t=e.textContent||'';if(t.indexOf('Subtitle Sync')>=0&&t.indexOf('Off')>=0&&t.length<4000){if(!pn||pn.contains(e))pn=e;}}
if(pn){var SK={'Subtitle Upload':1,'Subtitle Settings':1,'Subtitle Sync':1,'+':1,'-':1,'\u2013':1,'\u2212':1,'x':1,'X':1,'\u00d7':1,'\u2715':1,'Off':0};
var els=pn.querySelectorAll('*'),n=0,seen={};
for(var k=0;k<els.length;k++){var q=els[k];if(q.children.length>0)continue;var tx=(q.textContent||'').trim();if(!tx||tx.length>30)continue;if(SK[tx]===1)continue;if(/^[-+]?[0-9.]+s$/.test(tx))continue;if(seen[tx])continue;seen[tx]=1;q.setAttribute('data-svsub',String(n));R.l.push(tx);n++;}
R.i+=' dom:'+n;if(n>1){R.s='dom';return JSON.stringify(R);}}}catch(e){R.i+=' dom-err'}
try{var v=document.querySelector('video');if(v&&v.textTracks){R.i+=' tt:'+v.textTracks.length;if(v.textTracks.length>0){R.s='tt';R.l.push('Sin subtítulos');for(var j=0;j<v.textTracks.length;j++){var tt=v.textTracks[j];R.l.push(String(tt.label||tt.language||('Pista '+j)));}return JSON.stringify(R);}}}catch(e){}
return JSON.stringify(R);})()"""
        web.evaluateJavascript(js) { r ->
            val raw = try { org.json.JSONArray("[" + (r ?: "\"\"") + "]").getString(0) } catch (e: Exception) { "" }
            if (raw.isBlank()) { say("No pude leer los subtítulos de esta página"); return@evaluateJavascript }
            try {
                val o = JSONObject(raw); val la = o.getJSONArray("l"); val src = o.optString("s"); val cur = o.optInt("c", 0)
                if (src.isBlank() || la.length() == 0) { say("No encontré subtítulos para elegir (" + o.optString("i") + "). Abrí el menú CC de la página y volvé a tocar Subtít."); return@evaluateJavascript }
                val names = Array(la.length()) { i -> (if (src == "jw" && i == cur) "● " else "") + (if (src == "jw" && i == 0 && la.getString(0).lowercase().let { it == "off" || it == "apagado" || it == "desactivado" }) "Sin subtítulos" else la.getString(i)) }
                Cols.pick(this, "Subtítulos", names) { i ->
                    val act = when (src) {
                        "jw" -> "jwplayer().setCurrentCaptions($i)"
                        "dom" -> "(function(){var e=document.querySelector('[data-svsub=\"$i\"]');if(!e)return 0;e.click();return 1;})()"
                        else -> "(function(){var v=document.querySelector('video');if(!v)return 0;for(var j=0;j<v.textTracks.length;j++){v.textTracks[j].mode=(j+1===$i)?'showing':'disabled';}return 1;})()"
                    }
                    web.evaluateJavascript("(function(){try{return " + act + ";}catch(e){return 0;}})()") { say("Subtítulos: " + la.getString(i)) }
                }
            } catch (e: Exception) { say("No pude leer los subtítulos de esta página") }
        }
    }

    private fun autoSearch() {
        val q = org.json.JSONObject.quote(searchTerm())
        val js = "(function(q){var sel='input[type=search],input[name=s],input[name=q],input[name=search],input[name=query],input[name=buscar],input[name=keyword],input[name=keywords],input[placeholder*=uscar],input[placeholder*=earch],input[id*=search],input[class*=search]';" +
            "var els=document.querySelectorAll(sel),inp=null,hid=null;for(var i=0;i<els.length;i++){var e=els[i];if(e.disabled||e.type==='hidden'||e.type==='checkbox'||e.type==='radio'||e.type==='submit')continue;if(e.offsetParent!==null){inp=e;break;}if(!hid)hid=e;}" +
            "inp=inp||hid;if(!inp)return 0;try{var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');d.set.call(inp,q);}catch(x){inp.value=q;}" +
            "['input','change'].forEach(function(n){inp.dispatchEvent(new Event(n,{bubbles:true}));});" +
            "var f=inp.form;if(f){try{if(f.requestSubmit)f.requestSubmit();else f.submit();}catch(x){try{f.submit();}catch(y){}}}" +
            "else{['keydown','keypress','keyup'].forEach(function(n){inp.dispatchEvent(new KeyboardEvent(n,{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true}));});}return 1;})($q)"
        web.evaluateJavascript(js) { r -> if ((r ?: "0").replace("\"", "") == "1") say("Buscando: " + searchTerm()) else say("No encontré el buscador de la página") }
    }

    // Limpieza automática mientras estás en pantalla maximizada: cada pocos segundos esconde los carteles que aparezcan encima del video.
    private val cleaner = object : Runnable {
        override fun run() {
            if (!autoClean || !ready) return
            if (maxed && cleanOn && !pseudo) web.evaluateJavascript(AdBlock.CLEAN_OVERLAYS_JS, null)
            ui.postDelayed(this, 3000)
        }
    }
    private fun startCleaner() { if (!autoClean) { autoClean = true; ui.postDelayed(cleaner, 3000) } }

    private fun cleanOverlays() {
        web.evaluateJavascript(AdBlock.CLEAN_OVERLAYS_JS) { r ->
            val n = (r ?: "0").replace("\"", "").toIntOrNull() ?: 0
            web.evaluateJavascript(AdBlock.BANNER_JS) { r2 ->
                val m = (r2 ?: "0").replace("\"", "").toIntOrNull() ?: 0
                say(if (n + m > 0) "Ocultadas ${n + m} capas" else "No encontré carteles para ocultar")
            }
        }
    }

    // Lista de los servidores que cargó la página; sirve para sumar los de publicidad a la lista de bloqueo.
    private fun yn(b: Boolean) = if (b) "Sí" else "No"
    private fun showHosts() {
        val items = arrayOf("Limpieza de carteles: " + yn(cleanOn), "Auto-maximizar en esta página: " + yn(autoMax), "Búsqueda automática: " + yn(autoSearch),
            "Pausa con 2 toques en esta página: " + yn(pause2), "Ver servidores de esta página…")
        AlertDialog.Builder(this).setTitle("Dominios y opciones").setItems(items) { _, w ->
            when (w) {
                0 -> { cleanOn = !cleanOn; opts.edit().putBoolean("clean", cleanOn).apply(); say(if (cleanOn) "Limpieza encendida" else "Limpieza apagada: recargo la página"); web.reload() }
                1 -> { autoMax = !autoMax; opts.edit().putBoolean("amax_" + WebUtil.host(siteUrl), autoMax).apply(); say("Auto-maximizar en " + WebUtil.host(siteUrl) + ": " + yn(autoMax)) }
                2 -> { autoSearch = !autoSearch; opts.edit().putBoolean("asearch", autoSearch).apply(); say("Búsqueda automática: " + yn(autoSearch)) }
                3 -> { pause2 = !pause2; opts.edit().putBoolean("p2_" + WebUtil.host(siteUrl), pause2).apply(); say("Pausa con 2 toques en " + WebUtil.host(siteUrl) + ": " + yn(pause2)) }
                else -> showServers()
            }
        }.setNegativeButton("Cerrar", null).show()
    }

    // Lista de los servidores que cargó la página; sirve para sumar los de publicidad a la lista de bloqueo.
    private fun loadDom() {
        val sh = WebUtil.host(siteUrl)
        if (sh == domSite) return
        unb = HashSet(opts.getStringSet("ub_$sh", emptySet()) ?: emptySet())
        bkd = HashSet(opts.getStringSet("bk_$sh", emptySet()) ?: emptySet())
        domSite = sh
    }
    private fun inSet(s: Set<String>, h: String) = s.isNotEmpty() && s.any { h == it || h.endsWith(".$it") }
    private fun blockedNow(u: android.net.Uri): Boolean {
        loadDom()
        val h = (u.host ?: "").lowercase()
        if (inSet(unb, h)) return false
        return AdBlock.blocked(u) || inSet(bkd, h)
    }

    // Lista de los servidores que cargó la página: tocás uno para desbloquearlo o bloquearlo (vale solo para esta página web).
    private fun showServers() {
        loadDom()
        val hs = seen.keys.sorted()
        val labels = hs.map { h ->
            val b = blockedNow(android.net.Uri.parse("https://$h/"))
            (if (b) "[bloqueado] " else if (inSet(unb, h)) "[desbloqueado] " else "") + h
        }.toTypedArray()
        val b = AlertDialog.Builder(this).setTitle("Servidores de " + WebUtil.host(siteUrl) + " (tocá uno para cambiarlo)")
            .setNeutralButton("Ver marcos") { _, _ -> showFrames() }.setNegativeButton("Cerrar", null)
        var dlg: AlertDialog? = null
        if (hs.isEmpty()) b.setMessage("Todavía no cargó nada.") else b.setView(Cols.view(this, labels.toList()) { i -> dlg?.dismiss(); askToggle(hs[i]) })
        dlg = b.showWide(this)
    }

    private fun askToggle(h: String) {
        val sh = WebUtil.host(siteUrl)
        if (WebUtil.strip(h) == sh) { say("Esa es la página misma: no se puede bloquear"); return }
        val blocked = blockedNow(android.net.Uri.parse("https://$h/"))
        val title = if (blocked) "Desbloquear $h" else "Bloquear $h"
        val msg = if (blocked) "Vale solo para $sh. Puede traer publicidad. La página se recarga. ¿Desbloquear?" else "Vale solo para $sh. La página se recarga. ¿Bloquear?"
        val parts = h.split(".")
        val parent = if (parts.size >= 3) parts.takeLast(2).joinToString(".") else ""
        val b = AlertDialog.Builder(this).setTitle(title).setMessage(msg)
            .setPositiveButton(if (blocked) (if (parent.isNotEmpty()) "Solo este" else "Desbloquear") else "Bloquear") { _, _ -> toggleDomain(h, blocked) }
            .setNegativeButton("Cancelar", null)
        // v53: los servidores de video suelen ser srv351, srv353… del mismo dominio: se puede desbloquear todo el dominio de una vez
        if (blocked && parent.isNotEmpty()) b.setNeutralButton("Todo $parent") { _, _ -> toggleDomain(parent, true) }
        b.show()
    }

    private fun toggleDomain(h: String, wasBlocked: Boolean) {
        val sh = WebUtil.host(siteUrl)
        val u = HashSet(unb); val b = HashSet(bkd)
        if (wasBlocked) { b.remove(h); u.add(h) } else { u.remove(h); b.add(h) }
        unb = u; bkd = b
        opts.edit().putStringSet("ub_$sh", HashSet(u)).putStringSet("bk_$sh", HashSet(b)).apply()
        if (seen.containsKey(h)) seen[h] = !wasBlocked
        Backup.saveAsync(applicationContext)
        say((if (wasBlocked) "Desbloqueado: " else "Bloqueado: ") + h + ". Recargo la página")
        web.reload()
    }

    private fun showFrames() {
        web.evaluateJavascript(AdBlock.FRAMES_JS) { r ->
            val fr = try { org.json.JSONArray("[" + (r ?: "\"\"") + "]").getString(0) } catch (e: Exception) { "" }
            val lines = fr.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            val b = AlertDialog.Builder(this).setTitle("Marcos de la página (tocá uno para ver su dominio)").setPositiveButton("Cerrar", null)
            if (lines.isEmpty()) b.setMessage("(ninguno)")
            else b.setItems(lines.toTypedArray()) { _, i ->
                val h = try { android.net.Uri.parse(lines[i].substringBefore(" ")).host ?: "" } catch (e: Exception) { "" }
                if (h.isBlank()) say("Ese marco no tiene dominio: no hay nada para desbloquear") else askToggle(h)
            }
            b.show()
        }
    }

    override fun onResume() { super.onResume(); if (ready) { web.onResume(); try { ExitLog.screen(this, "navegador: " + WebUtil.host(web.url ?: siteUrl)) } catch (e: Throwable) { } } }
    override fun onPause() { if (ready) web.onPause(); try { CookieManager.getInstance().flush() } catch (e: Throwable) { }; super.onPause() }   // v50: graba las cookies en disco
    override fun onDestroy() { try { CookieManager.getInstance().flush() } catch (e: Throwable) { }; autoClean = false; ui.removeCallbacksAndMessages(null); if (ready) { try { web.destroy() } catch (e: Exception) { } }; super.onDestroy() }
}
