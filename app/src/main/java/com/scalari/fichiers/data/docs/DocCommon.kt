package com.scalari.fichiers.data.docs

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.net.URLDecoder
import java.util.zip.ZipFile

/** Hôte virtuel servi par la visionneuse : aucune requête ne sort de l'appareil. */
const val DOC_HOST = "document.local"
const val DOC_BASE = "https://$DOC_HOST/"

/** Ressource servie à la WebView (page générée, image, chapitre…). */
class DocResource(val mime: String, val bytes: ByteArray)

/**
 * Document converti : une page d'entrée [startPath] et un résolveur de ressources
 * (chemins relatifs à [DOC_BASE]). [close] libère l'archive source.
 */
class RenderedDoc(
    val startPath: String,
    private val resolver: (String) -> DocResource?,
    private val onClose: () -> Unit = {},
) : Closeable {
    fun resource(path: String): DocResource? = runCatching { resolver(path) }.getOrNull()
    override fun close() = onClose()

    companion object {
        /** Document fait d'une seule page HTML générée et d'images lues dans l'archive [zip]. */
        fun fromHtml(html: String, zip: ZipSource?): RenderedDoc {
            val page = DocResource("text/html", html.toByteArray(Charsets.UTF_8))
            return RenderedDoc(
                startPath = "index.html",
                resolver = { path -> if (path == "index.html") page else zip?.resource(path) },
                onClose = { zip?.close() },
            )
        }
    }
}

class DocumentException(message: String) : Exception(message)

/**
 * Détection des images « vides » (fond blanc ou transparent, éventuellement un simple cadre).
 * Le décodage dépend de la plateforme : Android branche [decoder] (BitmapFactory) ; sans décodeur,
 * aucune image n'est considérée comme vide.
 */
object ImageInspector {
    /** Décode une image réduite → (pixels ARGB, largeur, hauteur), ou null. */
    @Volatile
    var decoder: ((ByteArray) -> Triple<IntArray, Int, Int>?)? = null

    fun isBlank(bytes: ByteArray): Boolean {
        val (px, w, h) = runCatching { decoder?.invoke(bytes) }.getOrNull() ?: return false
        return isBlankPixels(px, w, h)
    }

    /** Vide si l'intérieur (marges de 8 % exclues, où se trouve un éventuel cadre) n'a presque aucun pixel foncé. */
    fun isBlankPixels(px: IntArray, w: Int, h: Int): Boolean {
        if (w < 8 || h < 8 || px.size < w * h) return false
        val mx = maxOf(1, w * 8 / 100)
        val my = maxOf(1, h * 8 / 100)
        var ink = 0
        var total = 0
        for (y in my until h - my) {
            for (x in mx until w - mx) {
                val c = px[y * w + x]
                val a = c ushr 24
                val lum = (((c shr 16) and 0xFF) * 3 + ((c shr 8) and 0xFF) * 6 + (c and 0xFF)) / 10
                if (a > 40 && lum < 215) ink++
                total++
            }
        }
        return total > 0 && ink * 1000 < total * 5 // moins de 0,5 % de pixels marqués
    }
}

/** Accès aux entrées d'une archive ZIP (formats Office Open XML, OpenDocument, EPUB). */
class ZipSource(file: File) : Closeable {
    private val zip = ZipFile(file)

    /** Index de secours : certains outils écrivent « xl\\workbook.xml » ou changent la casse. */
    private val loose: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (e in zip.entries()) m.putIfAbsent(e.name.replace('\\', '/').trimStart('/').lowercase(), e.name)
        m
    }

    private fun entry(path: String): java.util.zip.ZipEntry? =
        zip.getEntry(path) ?: loose[path.replace('\\', '/').trimStart('/').lowercase()]?.let { zip.getEntry(it) }

    fun exists(path: String): Boolean = entry(path) != null

    fun open(path: String): InputStream? = entry(path)?.let { zip.getInputStream(it) }

    fun bytes(path: String, max: Long = 64L * 1024 * 1024): ByteArray? {
        val entry = entry(path) ?: return null
        if (entry.size > max) return null
        return zip.getInputStream(entry).use { it.readBytes() }
    }

    fun text(path: String): String? = bytes(path)?.toString(Charsets.UTF_8)

    fun resource(path: String): DocResource? {
        val clean = path.substringBefore('#').substringBefore('?')
        val b = bytes(clean) ?: bytes(decodeUrlPath(clean)) ?: return null
        return DocResource(mimeForPath(clean), b)
    }

    override fun close() = zip.close()
}

fun decodeUrlPath(path: String): String =
    runCatching { URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") }.getOrDefault(path)

/** Résout [target] relatif au dossier de [base] (« word/document.xml » + « media/a.png » → « word/media/a.png »). */
fun resolvePath(base: String, target: String): String {
    if (target.startsWith("/")) return normalizePath(target.trimStart('/'))
    val dir = base.substringBeforeLast('/', "")
    return normalizePath(if (dir.isEmpty()) target else "$dir/$target")
}

fun normalizePath(path: String): String {
    val out = ArrayDeque<String>()
    for (part in path.split('/')) {
        when (part) {
            "", "." -> Unit
            ".." -> out.removeLastOrNull()
            else -> out.addLast(part)
        }
    }
    return out.joinToString("/")
}

fun mimeForPath(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
    "png" -> "image/png"
    "jpg", "jpeg", "jpe" -> "image/jpeg"
    "gif" -> "image/gif"
    "bmp" -> "image/bmp"
    "webp" -> "image/webp"
    "svg" -> "image/svg+xml"
    "tif", "tiff" -> "image/tiff"
    "css" -> "text/css"
    "xhtml", "xht", "xml" -> "application/xhtml+xml"
    "html", "htm" -> "text/html"
    "ttf" -> "font/ttf"
    "otf" -> "font/otf"
    "woff" -> "font/woff"
    "woff2" -> "font/woff2"
    else -> "application/octet-stream"
}

/** Images que la WebView sait afficher (pas d'EMF/WMF). */
fun isDisplayableImage(path: String): Boolean =
    path.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "jpe", "gif", "bmp", "webp", "svg")

fun escapeHtml(s: String): String {
    val sb = StringBuilder(s.length + 16)
    appendEscaped(sb, s)
    return sb.toString()
}

fun appendEscaped(sb: StringBuilder, s: CharSequence) {
    for (c in s) {
        when (c) {
            '<' -> sb.append("&lt;")
            '>' -> sb.append("&gt;")
            '&' -> sb.append("&amp;")
            '"' -> sb.append("&quot;")
            '\'' -> sb.append("&#39;")
            else -> if (c < ' ' && c != '\n' && c != '\t') Unit else sb.append(c)
        }
    }
}

/** Analyseur XML en flux, sensible aux espaces de noms (disponible sur Android et, via kxml2, sur JVM). */
fun newXmlParser(input: InputStream): XmlPullParser {
    val factory = XmlPullParserFactory.newInstance()
    factory.isNamespaceAware = true
    val parser = factory.newPullParser()
    parser.setInput(input, null)
    return parser
}

/** Attribut par nom local, quel que soit son préfixe (w:val, r:id, a:embed…). */
fun XmlPullParser.attr(localName: String): String? {
    for (i in 0 until attributeCount) {
        if (getAttributeName(i) == localName) return getAttributeValue(i)
    }
    return null
}

/** Attribut par espace de noms se terminant par [nsSuffix] (évite de confondre r:id et w:id). */
fun XmlPullParser.attrNs(nsSuffix: String, localName: String): String? {
    for (i in 0 until attributeCount) {
        if (getAttributeName(i) == localName && (getAttributeNamespace(i) ?: "").endsWith(nsSuffix)) return getAttributeValue(i)
    }
    return null
}

/** Ignore le sous-arbre de l'élément courant (le curseur doit être sur START_TAG). */
fun XmlPullParser.skipSubtree() {
    var depth = 1
    while (depth > 0) {
        when (next()) {
            XmlPullParser.START_TAG -> depth++
            XmlPullParser.END_TAG -> depth--
            XmlPullParser.END_DOCUMENT -> return
        }
    }
}

/** Parcourt un XML : [onStart]/[onEnd] reçoivent le nom local, [onText] le texte (entités résolues). */
inline fun XmlPullParser.walk(
    onStart: (String) -> Unit,
    onEnd: (String) -> Unit,
    onText: (String) -> Unit = {},
) {
    var event = eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        when (event) {
            XmlPullParser.START_TAG -> onStart(name)
            XmlPullParser.END_TAG -> onEnd(name)
            XmlPullParser.TEXT -> onText(text)
        }
        event = next()
    }
}

/** Relations OOXML (rId → cible résolue) d'une partie, ex. « word/document.xml ». */
fun readRelationships(zip: ZipSource, part: String): Map<String, Rel> {
    val dir = part.substringBeforeLast('/', "")
    val relsPath = (if (dir.isEmpty()) "" else "$dir/") + "_rels/" + part.substringAfterLast('/') + ".rels"
    val input = zip.open(relsPath) ?: return emptyMap()
    val map = HashMap<String, Rel>()
    input.use {
        val p = newXmlParser(it)
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && p.name == "Relationship") {
                val id = p.attr("Id") ?: continue
                val target = p.attr("Target") ?: continue
                val external = p.attr("TargetMode") == "External"
                map[id] = Rel(if (external) target else resolvePath(part, target), external, p.attr("Type") ?: "")
            }
        }
    }
    return map
}

class Rel(val target: String, val external: Boolean, val type: String)

/** Limite la taille de la page générée (une WebView peine au-delà de quelques Mo de HTML). */
const val MAX_HTML_CHARS = 6_000_000

/** Gabarit commun des pages générées. [wide] : pas de largeur max (tableurs). */
fun htmlPage(title: String, body: CharSequence, notice: String? = null, wide: Boolean = false): String = buildString(body.length + 3000) {
    append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
    append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
    append("<title>").append(escapeHtml(title)).append("</title><style>")
    append(BASE_CSS)
    if (wide) append("body{max-width:none}")
    append("</style></head><body>")
    if (notice != null) append("<div class=\"notice\">").append(escapeHtml(notice)).append("</div>")
    append(body)
    append("</body></html>")
}

private const val BASE_CSS = """
html{background:#e9ebef}
body{margin:0 auto;padding:16px 14px 40px;max-width:900px;background:#fff;color:#1d1d1f;
 font-family:sans-serif;font-size:15px;line-height:1.45;overflow-wrap:break-word}
.p{margin:0 0 .6em;min-height:1em}
h1,h2,h3,h4,h5,h6{margin:.9em 0 .4em;line-height:1.25}
h1{font-size:1.6em}h2{font-size:1.35em}h3{font-size:1.18em}h4,h5,h6{font-size:1.05em}
img{max-width:100%;height:auto}
.tw{overflow-x:auto;margin:0 0 .8em;-webkit-overflow-scrolling:touch}
table{border-collapse:collapse;font-size:.95em}
td,th{border:1px solid #c9ccd3;padding:4px 7px;vertical-align:top}
td .p{margin:0}
ul,ol{margin:0 0 .6em;padding-left:1.6em}
a{color:#2f5bea}
hr.pb{border:0;border-top:2px dashed #c9ccd3;margin:1.4em 0}
.notice{background:#fff6dc;border:1px solid #f0d58a;border-radius:8px;padding:8px 10px;margin:0 0 14px;font-size:.88em;color:#5b4700}
.tb{border:1px solid #d7dae0;border-radius:6px;padding:6px 8px;margin:.3em 0}
.sheet-tabs{position:sticky;top:0;background:#fff;padding:6px 0;margin-bottom:8px;border-bottom:1px solid #e1e3e8;z-index:2}
.sheet-tabs a{display:inline-block;margin:2px 4px 2px 0;padding:4px 10px;border-radius:14px;background:#eef1f6;text-decoration:none;color:#1d2939;font-size:.9em}
table.nb td,table.nb th{border-color:transparent}
table.grid{font-size:13px;font-variant-numeric:tabular-nums;overflow-wrap:normal}
table.grid th{background:#f2f4f7;color:#667085;font-weight:500;position:sticky;top:0;white-space:nowrap}
table.grid th.rh{position:sticky;left:0;z-index:1}
table.grid td{white-space:pre-wrap;min-width:40px;max-width:360px}
table.grid td.n{text-align:right;white-space:nowrap}
.slide{border:1px solid #d7dae0;border-radius:10px;padding:14px 16px;margin:0 0 18px;box-shadow:0 1px 3px rgba(0,0,0,.06)}
.sn{font-size:.8em;color:#667085;margin-bottom:6px}
.slide h2{margin-top:0}
.pre{white-space:pre-wrap}
"""
