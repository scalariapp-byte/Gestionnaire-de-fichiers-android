package com.scalari.fichiers.data

import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Transfert Wi-Fi entre téléphones (ou vers un PC), sans appli de l'autre côté :
 * un mini-serveur web local sert les fichiers choisis et accepte des envois.
 *
 * Sécurité : adresse secrète aléatoire (jeton de 16 caractères), réseau local uniquement,
 * seuls les fichiers choisis sont servis, arrêt dès que l'écran de transfert est fermé.
 */
class WifiTransfer(
    private val files: List<File>,
    private val receiveDir: File,
    private val onEvent: (String) -> Unit,
) {
    val token: String = SecureRandom().let { r ->
        val chars = "abcdefghjkmnpqrstuvwxyz23456789"
        String(CharArray(16) { chars[r.nextInt(chars.length)] })
    }
    private var server: ServerSocket? = null
    @Volatile private var running = false

    /** Démarre et renvoie l'adresse à ouvrir, ou null sans réseau local. */
    fun start(bindTo: InetAddress? = localIp()): String? {
        val ip = bindTo ?: return null
        val s = ServerSocket(0, 16)
        server = s
        running = true
        Thread({
            while (running) {
                val client = try { s.accept() } catch (e: SocketException) { break }
                Thread({ handle(client) }, "transfert-client").apply { isDaemon = true }.start()
            }
        }, "transfert-wifi").apply { isDaemon = true }.start()
        return "http://${ip.hostAddress}:${s.localPort}/$token/"
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
    }

    private fun handle(socket: Socket) = socket.use { sock ->
        sock.soTimeout = 60_000
        val input = BufferedInputStream(sock.getInputStream(), 64 * 1024)
        val out = sock.getOutputStream()
        try {
            val requestLine = readLine(input) ?: return
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: return
                if (line.isEmpty()) break
                val i = line.indexOf(':')
                if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
            }
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0]
            val path = parts[1].substringBefore('?')
            val prefix = "/$token/"
            if (!path.startsWith(prefix)) return send(out, 404, "text/plain", "Introuvable".toByteArray())
            val route = path.removePrefix(prefix)
            when {
                method == "GET" && route.isEmpty() -> send(out, 200, "text/html; charset=utf-8", page().toByteArray())
                method == "GET" && route.startsWith("f/") -> {
                    val f = route.removePrefix("f/").toIntOrNull()?.let { files.getOrNull(it) }
                        ?: return send(out, 404, "text/plain", "Introuvable".toByteArray())
                    if (f.isDirectory) sendZip(out, f) else sendFile(out, f)
                    onEvent("Téléchargé : ${f.name}")
                }
                method == "POST" && route == "up" -> {
                    val type = headers["content-type"].orEmpty()
                    val boundary = type.substringAfter("boundary=", "").trim('"')
                    if (boundary.isEmpty()) return send(out, 400, "text/plain", "Requête invalide".toByteArray())
                    val saved = receive(input, boundary)
                    saved.forEach { onEvent("Reçu : ${it.name}") }
                    send(out, 200, "text/html; charset=utf-8", page(received = saved.size).toByteArray())
                }
                else -> send(out, 404, "text/plain", "Introuvable".toByteArray())
            }
        } catch (_: Exception) {
            // Client parti en cours de route : rien à faire.
        }
    }

    // -------------------------------------------------------------- Pages

    private fun page(received: Int = -1): String = buildString {
        append("<!DOCTYPE html><html lang=fr><head><meta charset=utf-8>")
        append("<meta name=viewport content=\"width=device-width,initial-scale=1\"><title>Mes fichiers – transfert</title>")
        append("<style>body{font-family:system-ui,sans-serif;margin:0;background:#f2f4f7;color:#101828}")
        append("main{max-width:640px;margin:auto;padding:16px}h1{font-size:20px}")
        append(".c{background:#fff;border-radius:14px;padding:14px;margin:12px 0;box-shadow:0 1px 3px #0001}")
        append("a.f{display:flex;justify-content:space-between;gap:8px;padding:12px 4px;border-bottom:1px solid #eaecf0;color:#1d4ed8;text-decoration:none;word-break:break-all}")
        append("a.f:last-child{border:0}small{color:#667085;white-space:nowrap}")
        append("button{background:#1d4ed8;color:#fff;border:0;border-radius:10px;padding:12px 18px;font-size:16px;margin-top:10px}")
        append(".ok{color:#15803d}</style></head><body><main><h1>📁 Mes fichiers</h1>")
        if (received >= 0) append("<p class=ok>✓ $received fichier${if (received > 1) "s" else ""} envoyé${if (received > 1) "s" else ""}.</p>")
        if (files.isNotEmpty()) {
            append("<div class=c><b>À télécharger</b>")
            files.forEachIndexed { i, f ->
                val label = if (f.isDirectory) "${f.name}.zip" else f.name
                val size = if (f.isDirectory) "dossier" else formatSize(f.length())
                append("<a class=f href=\"f/$i\" download><span>").append(escape(label)).append("</span><small>").append(size).append("</small></a>")
            }
            append("</div>")
        }
        append("<div class=c><b>Envoyer vers ce téléphone</b><form method=post action=up enctype=multipart/form-data>")
        append("<p><input type=file name=f multiple></p><button>Envoyer</button></form>")
        append("<p><small>Les fichiers arrivent dans « ").append(escape(receiveDir.name)).append(" ».</small></p></div>")
        append("</main></body></html>")
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    // -------------------------------------------------------------- Envoi

    private fun send(out: OutputStream, code: Int, type: String, body: ByteArray) {
        val status = when (code) { 200 -> "OK"; 400 -> "Bad Request"; else -> "Not Found" }
        out.write("HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(body)
        out.flush()
    }

    private fun disposition(name: String): String {
        val ascii = name.map { if (it.code in 32..126 && it != '"' && it != '\\') it else '_' }.joinToString("")
        val utf8 = java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        return "attachment; filename=\"$ascii\"; filename*=UTF-8''$utf8"
    }

    private fun sendFile(out: OutputStream, f: File) {
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: ${mimeTypeOf(f)}\r\nContent-Length: ${f.length()}\r\n" +
                "Content-Disposition: ${disposition(f.name)}\r\nConnection: close\r\n\r\n").toByteArray()
        )
        f.inputStream().use { it.copyTo(out, 256 * 1024) }
        out.flush()
    }

    private fun sendZip(out: OutputStream, dir: File) {
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Disposition: ${disposition(dir.name + ".zip")}\r\n" +
                "Connection: close\r\n\r\n").toByteArray()
        )
        ZipOutputStream(out.buffered(256 * 1024)).use { zip ->
            dir.walkTopDown().filter { it.isFile }.forEach { f ->
                zip.putNextEntry(ZipEntry(dir.name + "/" + f.toRelativeString(dir).replace('\\', '/')))
                f.inputStream().use { it.copyTo(zip, 256 * 1024) }
                zip.closeEntry()
            }
        }
    }

    // -------------------------------------------------------------- Réception (multipart)

    private fun receive(input: InputStream, boundary: String): List<File> {
        receiveDir.mkdirs()
        val saved = ArrayList<File>()
        val delimiter = "\r\n--$boundary".toByteArray()
        // Première ligne : --boundary
        readLine(input) ?: return saved
        while (true) {
            val headers = ArrayList<String>()
            while (true) {
                val line = readLine(input) ?: return saved
                if (line.isEmpty()) break
                headers += line
            }
            val disposition = headers.firstOrNull { it.lowercase().startsWith("content-disposition") }.orEmpty()
            val name = Regex("filename=\"([^\"]*)\"").find(disposition)?.groupValues?.get(1).orEmpty()
                .substringAfterLast('/').substringAfterLast('\\').trim()
            val target = if (name.isNotEmpty() && FileOps.validateName(name) == null) FileOps.uniqueFile(receiveDir, name) else null
            val sink = target?.outputStream()?.buffered(256 * 1024)
            try {
                copyUntil(input, delimiter, sink)
            } finally {
                sink?.close()
            }
            if (target != null) saved += target
            // Après le délimiteur : "--" (fin) ou "\r\n" (partie suivante).
            val a = input.read()
            val b = input.read()
            if (a == '-'.code && b == '-'.code || a < 0) break
        }
        return saved
    }

    /** Copie [input] vers [sink] jusqu'à [delimiter] (exclu, consommé). */
    private fun copyUntil(input: InputStream, delimiter: ByteArray, sink: OutputStream?) {
        val n = delimiter.size
        val window = ByteArray(n)
        var filled = 0
        var start = 0 // tampon circulaire
        while (true) {
            val c = input.read()
            if (c < 0) {
                // Fin inattendue : on écrit ce qui reste.
                for (k in 0 until filled) sink?.write(window[(start + k) % n].toInt())
                return
            }
            if (filled < n) {
                window[(start + filled) % n] = c.toByte()
                filled++
            } else {
                sink?.write(window[start].toInt())
                window[start] = c.toByte()
                start = (start + 1) % n
            }
            if (filled == n) {
                var match = true
                for (k in 0 until n) if (window[(start + k) % n] != delimiter[k]) { match = false; break }
                if (match) return
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val buf = java.io.ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c < 0) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (c == '\n'.code) break
            if (c != '\r'.code) buf.write(c)
            if (buf.size() > 16 * 1024) return null
        }
        return buf.toString("UTF-8")
    }

    companion object {
        /** Adresse IPv4 du téléphone sur le réseau local (Wi-Fi ou point d'accès). */
        fun localIp(): InetAddress? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("ap") || it.name.startsWith("swlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
        }.getOrNull()
    }
}
