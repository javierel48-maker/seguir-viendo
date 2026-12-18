package com.seguirviendo
import android.content.Context
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

// Página temporal por Wi-Fi: desde la compu se baja el backup o se sube uno para restaurar.
// Solo funciona mientras el cuadro de la app está abierto; la dirección lleva un código al azar.
class BackupServer(private val c: Context, private val onRestored: (Int) -> Unit) {
    private var ss: ServerSocket? = null
    val code = (1000 + java.util.Random().nextInt(9000)).toString()
    var port = 0

    fun ip(): String? {
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) for (a in ni.inetAddresses)
                if (a is Inet4Address && a.isSiteLocalAddress) return a.hostAddress
        } catch (e: Exception) { }
        return null
    }

    fun url(): String? = ip()?.let { "http://$it:$port/$code/" }

    fun start(): Boolean {
        for (p in 8080..8090) {
            try { ss = ServerSocket(p); port = p; break } catch (e: Exception) { }
        }
        val s = ss ?: return false
        thread { while (!s.isClosed) { try { val k = s.accept(); thread { handle(k) } } catch (e: Exception) { break } } }
        return true
    }

    fun stop() { try { ss?.close() } catch (e: Exception) { } }

    private fun readLine(i: java.io.InputStream): String? {
        val b = StringBuilder()
        while (true) { val x = i.read(); if (x < 0) return if (b.isEmpty()) null else b.toString(); if (x == 10) return b.toString().trimEnd('\r'); b.append(x.toChar()) }
    }

    private fun handle(k: Socket) {
        try {
            k.soTimeout = 15000
            val i = k.getInputStream(); val o = k.getOutputStream()
            val first = readLine(i) ?: return
            val parts = first.split(" "); val method = parts[0]; val path = parts.getOrElse(1) { "/" }
            var len = 0
            while (true) { val h = readLine(i) ?: break; if (h.isEmpty()) break; if (h.lowercase().startsWith("content-length:")) len = h.substring(15).trim().toIntOrNull() ?: 0 }
            fun send(status: String, type: String, body: ByteArray, extra: String = "") {
                o.write(("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n$extra\r\n").toByteArray()); o.write(body); o.flush()
            }
            val base = "/$code/"
            if (!path.startsWith(base)) { send("404 Not Found", "text/plain; charset=utf-8", "No encontrado".toByteArray()); return }
            val rest = path.substring(base.length)
            if (method == "GET" && rest == "backup.json") {
                send("200 OK", "application/json; charset=utf-8", Backup.build(c).toByteArray(), "Content-Disposition: attachment; filename=\"${Backup.NAME}\"\r\n")
            } else if (method == "POST" && (rest == "subir" || rest == "subir-igual")) {
                if (len <= 0 || len > 20_000_000) { send("400 Bad Request", "text/plain; charset=utf-8", "Archivo vacío o muy grande".toByteArray()); return }
                val buf = ByteArray(len); var got = 0
                while (got < len) { val n = i.read(buf, got, len - got); if (n < 0) break; got += n }
                val info = Backup.parse(String(buf, 0, got, Charsets.UTF_8))
                if (info == null) { send("400 Bad Request", "text/plain; charset=utf-8", "Ese archivo no es un backup de Javi Videoclub".toByteArray()); return }
                val cur = Backup.curV(c)
                if (rest == "subir" && cur > 0 && info.appV > cur) {   // v50: backup de una versión más nueva: se avisa y se pide confirmar
                    send("200 OK", "text/plain; charset=utf-8", ("AVISO: este backup lo hizo la v" + info.appV + " y en la tele tenés la v" + cur + ". Puede traer datos que esta versión no entiende.").toByteArray())
                    return
                }
                val n = Backup.restore(c, info)
                onRestored(n)
                send("200 OK", "text/plain; charset=utf-8", "Listo: se agregaron $n cosas. Ya podés volver a la tele.".toByteArray())
            } else {
                val html = "<!DOCTYPE html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width'><title>Javi Videoclub</title></head>" +
                    "<body style='font-family:sans-serif;max-width:560px;margin:30px auto;padding:0 14px'><h2>Javi Videoclub - backup</h2>" +
                    "<p><a href='backup.json' download='${Backup.NAME}' style='font-size:20px'>Bajar el backup</a></p><hr>" +
                    "<p>Subir un backup para restaurar (solo agrega lo que falte):</p><input type=file id=f accept='.json'> <button onclick='go()'>Subir y restaurar</button><p id=r></p>" +
                    "<script>function go(){var f=document.getElementById('f').files[0];if(!f){return}var rd=new FileReader();rd.onload=function(){fetch('subir',{method:'POST',body:rd.result}).then(function(x){return x.text()}).then(function(t){if(t.indexOf('AVISO')==0){if(confirm(t+' ¿Restaurar igual?')){fetch('subir-igual',{method:'POST',body:rd.result}).then(function(x){return x.text()}).then(function(t2){document.getElementById('r').textContent=t2})}else{document.getElementById('r').textContent='No se restauró nada.'}}else{document.getElementById('r').textContent=t}})};rd.readAsText(f)}</script></body></html>"
                send("200 OK", "text/html; charset=utf-8", html.toByteArray())
            }
        } catch (e: Exception) { } finally { try { k.close() } catch (e: Exception) { } }
    }
}
