package com.scalari.fichiers.data.docs

import java.io.File
import java.util.Locale
import java.util.zip.ZipException

/** Choix du convertisseur d'après le contenu réel du fichier (signature), puis l'extension. */
object DocumentConverter {

    enum class Kind { PDF, HTML_DOC, UNSUPPORTED }

    /** Extensions ouvertes par la visionneuse de documents intégrée. */
    val extensions = setOf(
        "pdf",
        "docx", "docm", "dotx", "dotm", "doc", "dot",
        "xlsx", "xlsm", "xltx", "xltm", "xls", "xlt",
        "pptx", "pptm", "ppsx", "ppsm", "potx", "potm", "ppt", "pps", "pot",
        "odt", "ott", "ods", "ots", "odp", "otp", "odg", "otg",
        "rtf", "epub",
    )

    fun canView(name: String): Boolean = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in extensions

    private const val MAX_BINARY_BYTES = 80L * 1024 * 1024

    fun kind(file: File): Kind {
        val head = readHead(file)
        return when {
            head.startsWith("%PDF".toByteArray()) -> Kind.PDF
            file.extension.equals("pdf", ignoreCase = true) && head.indexOf("%PDF".toByteArray()) in 0..1023 -> Kind.PDF
            canView(file.name) -> Kind.HTML_DOC
            else -> Kind.UNSUPPORTED
        }
    }

    /** Convertit en HTML (bloquant : à appeler hors du fil principal). */
    fun convert(file: File): RenderedDoc {
        if (!file.exists()) throw DocumentException("Fichier introuvable")
        if (!file.canRead()) throw DocumentException("Lecture du fichier refusée")
        val title = file.nameWithoutExtension
        val ext = file.extension.lowercase(Locale.ROOT)
        val head = readHead(file)
        return when {
            head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() -> convertZip(file, ext, title)
            Cfb.isCfb(head) -> {
                if (file.length() > MAX_BINARY_BYTES) throw DocumentException("Fichier trop volumineux pour l'aperçu")
                LegacyOffice.convert(Cfb(file.readBytes()), ext, title)
            }
            head.startsWith("{\\rtf".toByteArray()) -> {
                if (file.length() > MAX_BINARY_BYTES) throw DocumentException("Fichier trop volumineux pour l'aperçu")
                RtfConverter.convert(file.readBytes(), title)
            }
            // Fichiers « .doc » qui sont en réalité du HTML ou du texte (exports web courants).
            looksLikeHtml(head) -> RenderedDoc.fromHtml(sanitizeHtml(file.readText()), null)
            looksLikeText(head) && file.length() < 4L * 1024 * 1024 ->
                RenderedDoc.fromHtml(htmlPage(title, "<div class=\"pre\">${escapeHtml(file.readText())}</div>"), null)
            head.isEmpty() -> throw DocumentException("Fichier vide")
            else -> throw DocumentException("Format non reconnu ou fichier endommagé")
        }
    }

    private fun convertZip(file: File, ext: String, title: String): RenderedDoc {
        val zip = try {
            ZipSource(file)
        } catch (e: ZipException) {
            throw DocumentException("Archive du document endommagée")
        }
        try {
            val mimetype = zip.text("mimetype")?.trim().orEmpty()
            return when {
                mimetype == "application/epub+zip" || ext == "epub" -> EpubConverter.convert(zip, title)
                mimetype.startsWith("application/vnd.oasis.opendocument") || zip.exists("content.xml") -> OdfConverter.convert(zip, title)
                zip.exists("word/document.xml") || ext.startsWith("doc") || ext.startsWith("dot") -> DocxConverter.convert(zip, title)
                zip.exists("xl/workbook.xml") || ext.startsWith("xl") -> XlsxConverter.convert(zip, title)
                zip.exists("ppt/presentation.xml") || ext.startsWith("pp") || ext.startsWith("pot") -> PptxConverter.convert(zip, title)
                else -> throw DocumentException("Archive ZIP qui n'est pas un document reconnu")
            }
        } catch (e: Throwable) {
            zip.close()
            throw e
        }
    }

    private fun readHead(file: File): ByteArray = runCatching {
        file.inputStream().use { input ->
            val buf = ByteArray(1024)
            val n = input.read(buf).coerceAtLeast(0)
            buf.copyOf(n)
        }
    }.getOrDefault(ByteArray(0))

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    private fun ByteArray.indexOf(needle: ByteArray): Int {
        outer@ for (i in 0..size - needle.size) {
            for (j in needle.indices) if (this[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }

    private fun looksLikeHtml(head: ByteArray): Boolean {
        val s = String(head, Charsets.ISO_8859_1).trimStart('﻿', 'ï', '»', '¿', ' ', '\n', '\r', '\t').lowercase(Locale.ROOT)
        return s.startsWith("<!doctype html") || s.startsWith("<html") || (s.startsWith("<?xml") && s.contains("<html"))
    }

    private fun looksLikeText(head: ByteArray): Boolean =
        head.isNotEmpty() && head.count { b -> val c = b.toInt() and 0xFF; c < 0x09 || (c in 0x0E..0x1F) } == 0

    /** Retire scripts et ressources externes d'une page HTML (JavaScript reste de toute façon désactivé). */
    private fun sanitizeHtml(html: String): String =
        html.replace(Regex("(?is)<script.*?</script>"), "")
            .replace(Regex("(?i)<meta[^>]+http-equiv[^>]*>"), "")
}
