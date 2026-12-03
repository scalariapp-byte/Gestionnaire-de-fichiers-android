package com.scalari.fichiers.data.docs

import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Recherche d'un texte À L'INTÉRIEUR des fichiers : texte brut, Word, Excel, PowerPoint,
 * OpenDocument, EPUB, RTF, formats 97-2003 et PDF (Android 15+).
 * Insensible à la casse et aux accents (« cafe » trouve « Café »).
 */
object ContentSearch {

    private const val MAX_TEXT_BYTES = 4L * 1024 * 1024
    private const val MAX_DOC_BYTES = 40L * 1024 * 1024
    private const val MAX_PDF_PAGES = 300

    private val plainText = setOf(
        "txt", "md", "log", "csv", "tsv", "json", "xml", "html", "htm", "ini", "cfg", "conf", "properties",
        "nfo", "srt", "vtt", "kt", "java", "py", "js", "ts", "c", "cpp", "h", "cs", "php", "rb", "go", "rs",
        "sh", "bat", "yml", "yaml", "toml", "sql", "css", "tex", "gradle", "kts",
    )
    private val zipXml = setOf(
        "docx", "docm", "dotx", "dotm", "xlsx", "xlsm", "xltx", "xltm", "pptx", "pptm", "ppsx", "ppsm",
        "potx", "potm", "odt", "ott", "ods", "ots", "odp", "otp", "epub",
    )
    private val converted = setOf("doc", "dot", "xls", "xlt", "ppt", "pps", "pot", "rtf")

    fun supports(file: File): Boolean {
        val ext = file.extension.lowercase(Locale.ROOT)
        return ext in plainText || ext in zipXml || ext in converted || (ext == "pdf" && Build.VERSION.SDK_INT >= 35)
    }

    /** Forme comparable : minuscules, sans accents, espaces regroupés. */
    fun normalize(s: CharSequence): String {
        val d = Normalizer.normalize(s, Normalizer.Form.NFD)
        val out = StringBuilder(d.length)
        var space = false
        for (c in d) {
            if (Character.getType(c) == Character.NON_SPACING_MARK.toInt()) continue
            if (c.isWhitespace() || c == ' ') {
                if (!space && out.isNotEmpty()) out.append(' ')
                space = true
            } else {
                out.append(c.lowercaseChar())
                space = false
            }
        }
        return out.toString().trimEnd()
    }

    /** Vrai si le fichier contient [normalizedQuery] (déjà passée par [normalize]). */
    fun contains(file: File, normalizedQuery: String): Boolean {
        if (normalizedQuery.isEmpty() || !file.isFile) return false
        val ext = file.extension.lowercase(Locale.ROOT)
        return runCatching {
            when {
                ext in plainText -> file.length() <= MAX_TEXT_BYTES && normalize(readText(file)).contains(normalizedQuery)
                ext in zipXml -> file.length() <= MAX_DOC_BYTES && zipContains(file, normalizedQuery)
                ext in converted -> file.length() <= MAX_DOC_BYTES && convertedContains(file, normalizedQuery)
                ext == "pdf" && Build.VERSION.SDK_INT >= 35 -> file.length() <= MAX_DOC_BYTES * 5 && pdfContains(file, normalizedQuery)
                else -> false
            }
        }.getOrDefault(false)
    }

    private fun readText(file: File): String {
        val bytes = file.readBytes()
        val utf8 = String(bytes, Charsets.UTF_8)
        // Fichiers Windows anciens : si l'UTF-8 est invalide, on relit en Windows-1252.
        return if (utf8.contains('�')) String(bytes, charset("windows-1252")) else utf8
    }

    /** Parties XML qui contiennent le texte, selon le format. */
    private fun textParts(name: String): Boolean {
        val n = name.lowercase(Locale.ROOT)
        return n == "word/document.xml" || n.startsWith("word/header") || n.startsWith("word/footer") ||
            n == "word/footnotes.xml" || n == "word/endnotes.xml" ||
            n == "xl/sharedstrings.xml" || (n.startsWith("xl/worksheets/") && n.endsWith(".xml")) ||
            (n.startsWith("ppt/slides/slide") && n.endsWith(".xml")) || (n.startsWith("ppt/notesslides/") && n.endsWith(".xml")) ||
            n == "content.xml" ||
            n.endsWith(".xhtml") || n.endsWith(".html") || n.endsWith(".htm")
    }

    private fun zipContains(file: File, q: String): Boolean = ZipFile(file).use { zip ->
        for (entry in zip.entries()) {
            if (entry.isDirectory || !textParts(entry.name) || entry.size > MAX_DOC_BYTES) continue
            val xml = zip.getInputStream(entry).use { String(it.readBytes(), Charsets.UTF_8) }
            if (normalize(xmlToText(xml)).contains(q)) return true
        }
        false
    }

    /**
     * Texte d'un XML bureautique : les balises de paragraphe, cellule et saut deviennent des espaces,
     * les autres disparaissent (Word coupe souvent un mot en plusieurs morceaux : « Acci » + « dent »).
     */
    internal fun xmlToText(xml: String): String {
        val out = StringBuilder(xml.length / 3)
        var i = 0
        while (i < xml.length) {
            val c = xml[i]
            if (c == '<') {
                val end = xml.indexOf('>', i)
                if (end < 0) break
                val tag = xml.substring(i + 1, minOf(end, i + 20)).trimStart('/').lowercase(Locale.ROOT)
                if (tag.startsWith("w:p ") || tag.startsWith("w:p>") || tag == "w:p" || tag.startsWith("w:tab") ||
                    tag.startsWith("w:br") || tag.startsWith("w:tc") || tag.startsWith("a:p>") || tag.startsWith("a:p ") ||
                    tag.startsWith("a:br") || tag.startsWith("text:p") || tag.startsWith("text:h") || tag == "text:s" || tag.startsWith("text:s ") || tag.startsWith("text:s/") ||
                    tag.startsWith("text:tab") || tag.startsWith("table:table-cell") || tag.startsWith("si>") ||
                    tag.startsWith("c ") || tag.startsWith("p>") || tag.startsWith("p ") || tag.startsWith("br") ||
                    tag.startsWith("div") || tag.startsWith("li") || tag.startsWith("td") || tag.startsWith("h1") ||
                    tag.startsWith("h2") || tag.startsWith("h3") || tag.startsWith("tr")
                ) out.append(' ')
                i = end + 1
            } else if (c == '&') {
                val end = xml.indexOf(';', i)
                if (end in (i + 1)..(i + 10)) {
                    out.append(entity(xml.substring(i + 1, end)))
                    i = end + 1
                } else {
                    out.append(c); i++
                }
            } else {
                out.append(c); i++
            }
        }
        return out.toString()
    }

    private fun entity(e: String): String = when {
        e == "amp" -> "&"
        e == "lt" -> "<"
        e == "gt" -> ">"
        e == "quot" -> "\""
        e == "apos" -> "'"
        e == "nbsp" -> " "
        e.startsWith("#x") -> e.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: ""
        e.startsWith("#") -> e.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: ""
        else -> " "
    }

    private fun convertedContains(file: File, q: String): Boolean =
        DocumentConverter.convert(file).use { doc ->
            val html = doc.resource(doc.startPath)?.bytes ?: return false
            normalize(xmlToText(String(html, Charsets.UTF_8))).contains(q)
        }

    private fun pdfContains(file: File, q: String): Boolean {
        if (Build.VERSION.SDK_INT < 35) return false
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { pdf ->
                // Fenêtre glissante : une phrase peut être coupée entre deux pages.
                var tail = ""
                for (i in 0 until minOf(pdf.pageCount, MAX_PDF_PAGES)) {
                    val text = pdf.openPage(i).use { page -> page.textContents.joinToString(" ") { it.text } }
                    val norm = normalize("$tail $text")
                    if (norm.contains(q)) return true
                    tail = norm.takeLast(q.length)
                }
            }
        }
        return false
    }
}
