package com.scalari.fichiers.data.docs

import org.xmlpull.v1.XmlPullParser
import java.util.Locale

/**
 * OpenDocument (LibreOffice / OpenOffice) : texte (.odt), classeur (.ods), présentation (.odp),
 * dessin (.odg) et leurs modèles. Le contenu est dans content.xml ; les styles nommés dans styles.xml.
 */
object OdfConverter {

    fun convert(zip: ZipSource, title: String): RenderedDoc {
        if (!zip.exists("content.xml")) throw DocumentException("Document OpenDocument illisible (content.xml absent)")
        val mimetype = zip.text("mimetype")?.trim().orEmpty()
        val styles = StyleTable()
        zip.open("styles.xml")?.use { input -> readStylesOnly(newXmlParser(input), styles) }
        val html = zip.open("content.xml")!!.use { input ->
            val p = newXmlParser(input)
            if (mimetype.contains("spreadsheet")) SheetRenderer.render(title, SpreadsheetBuilder(styles).run(p))
            else {
                val b = TextBuilder(styles, mimetype.contains("presentation") || mimetype.contains("graphics"))
                val body = b.run(p)
                htmlPage(title, body, if (b.truncated) "Document très long : seul le début est affiché." else null)
            }
        }
        return RenderedDoc.fromHtml(html, zip)
    }

    // ---- Styles ----

    class TextStyle(
        val parent: String?,
        var bold: Boolean? = null,
        var italic: Boolean? = null,
        var underline: Boolean? = null,
        var strike: Boolean? = null,
        var color: String? = null,
        var sizePt: Double? = null,
        var align: String? = null,
    )

    class StyleTable {
        val styles = HashMap<String, TextStyle>()
        /** Styles de liste : nom → niveaux (1…10) numérotés. */
        val numberedLevels = HashMap<String, MutableSet<Int>>()

        fun resolve(name: String?): TextStyle? {
            if (name == null) return null
            var s = styles[name] ?: return null
            val r = TextStyle(null)
            var depth = 0
            var cur: TextStyle? = s
            while (cur != null && depth < 10) {
                if (r.bold == null) r.bold = cur.bold
                if (r.italic == null) r.italic = cur.italic
                if (r.underline == null) r.underline = cur.underline
                if (r.strike == null) r.strike = cur.strike
                if (r.color == null) r.color = cur.color
                if (r.sizePt == null) r.sizePt = cur.sizePt
                if (r.align == null) r.align = cur.align
                cur = cur.parent?.let { styles[it] }
                depth++
            }
            s = r
            return s
        }

        fun css(style: TextStyle?, withAlign: Boolean = false): String {
            style ?: return ""
            val sb = StringBuilder()
            if (style.bold == true) sb.append("font-weight:bold;")
            if (style.italic == true) sb.append("font-style:italic;")
            val deco = listOfNotNull("underline".takeIf { style.underline == true }, "line-through".takeIf { style.strike == true })
            if (deco.isNotEmpty()) sb.append("text-decoration:").append(deco.joinToString(" ")).append(';')
            style.color?.takeIf { it.lowercase() != "#000000" && it.matches(Regex("#[0-9a-fA-F]{6}")) }?.let { sb.append("color:").append(it).append(';') }
            style.sizePt?.takeIf { it in 4.0..96.0 && (it >= 13.5 || it <= 9.5) }?.let {
                sb.append("font-size:").append(String.format(Locale.ROOT, "%.2f", it / 12.0)).append("em;")
            }
            if (withAlign) style.align?.let { sb.append("text-align:").append(it).append(';') }
            return sb.toString()
        }
    }

    /** Lit un élément de style si le curseur est dessus ; renvoie true s'il a été traité. */
    private class StyleReader(private val table: StyleTable) {
        private var current: TextStyle? = null
        private var listStyle: String? = null

        fun start(p: XmlPullParser, tag: String): Boolean {
            when (tag) {
                "style", "default-style" -> {
                    val name = p.attr("name")
                    val s = TextStyle(p.attr("parent-style-name"))
                    current = s
                    if (name != null) table.styles[name] = s
                }
                "text-properties" -> current?.let { s ->
                    p.attr("font-weight")?.let { s.bold = it == "bold" || (it.toIntOrNull() ?: 400) >= 600 }
                    p.attr("font-style")?.let { s.italic = it == "italic" || it == "oblique" }
                    p.attr("text-underline-style")?.let { s.underline = it != "none" }
                    p.attr("text-line-through-style")?.let { s.strike = it != "none" }
                    p.attr("color")?.let { s.color = it }
                    p.attr("font-size")?.let { v -> if (v.endsWith("pt")) s.sizePt = v.removeSuffix("pt").toDoubleOrNull() }
                }
                "paragraph-properties" -> current?.let { s ->
                    s.align = when (p.attr("text-align")) {
                        "center" -> "center"
                        "end", "right" -> "right"
                        "justify" -> "justify"
                        else -> s.align
                    }
                }
                "list-style" -> listStyle = p.attr("name")
                "list-level-style-number" -> listStyle?.let { n ->
                    val level = p.attr("level")?.toIntOrNull() ?: 1
                    if (!p.attr("num-format").isNullOrEmpty()) table.numberedLevels.getOrPut(n) { HashSet() } += level
                }
                else -> return false
            }
            return true
        }

        fun end(tag: String) {
            when (tag) {
                "style", "default-style" -> current = null
                "list-style" -> listStyle = null
            }
        }
    }

    private fun readStylesOnly(p: XmlPullParser, table: StyleTable) {
        val reader = StyleReader(table)
        p.walk(onStart = { reader.start(p, it) }, onEnd = { reader.end(it) })
    }

    // ---- Texte / présentation ----

    private class TextBuilder(private val styles: StyleTable, private val slides: Boolean) {
        private val reader = StyleReader(styles)
        private val out = StringBuilder()
        private val paras = ArrayDeque<StringBuilder>()
        private val paraClose = ArrayDeque<String>()
        private val spanClose = ArrayDeque<String>()
        private val lists = ArrayDeque<String>() // nom de style de liste hérité
        private val listTags = ArrayDeque<String>()
        private var inBody = false
        private var slideNo = 0
        private var frameIsTitle = false
        var truncated = false

        fun run(p: XmlPullParser): CharSequence {
            p.walk(
                onStart = { tag -> start(p, tag) },
                onEnd = { tag -> end(tag) },
                onText = { text -> if (inBody && paras.isNotEmpty()) text(text) },
            )
            return out
        }

        private fun sink(): StringBuilder = paras.lastOrNull() ?: out

        private fun text(t: String) {
            if (out.length > MAX_HTML_CHARS) { truncated = true; return }
            appendEscaped(sink(), t)
        }

        private fun start(p: XmlPullParser, tag: String) {
            if (!inBody) {
                if (tag == "body") inBody = true else reader.start(p, tag)
                return
            }
            when (tag) {
                // Notes de bas de page, commentaires, suivi des modifications, notes d'orateur : ignorés.
                "note-body", "annotation", "tracked-changes", "notes", "forms", "sequence-decls", "variable-decls" -> p.skipSubtree()
                "automatic-styles" -> Unit
                "page" -> {
                    slideNo++
                    out.append("<section class=\"slide\"><div class=\"sn\">")
                    out.append(if (slides) "Diapositive " else "Page ").append(slideNo)
                    p.attr("name")?.takeIf { slides && !it.matches(Regex("(?i)(page|diapositive|slide)\\s*\\d+")) }?.let {
                        out.append(" — ").append(escapeHtml(it))
                    }
                    out.append("</div>")
                }
                "frame" -> frameIsTitle = p.attr("class") == "title"
                "h" -> {
                    val level = (p.attr("outline-level")?.toIntOrNull() ?: 1).coerceIn(1, 6)
                    openPara("h$level", p.attr("style-name"))
                }
                "p" -> if (slides && frameIsTitle && paras.isEmpty()) openPara("h2", p.attr("style-name")) else openPara("div", p.attr("style-name"))
                "span" -> {
                    val css = styles.css(styles.resolve(p.attr("style-name")))
                    if (css.isNotEmpty()) { sink().append("<span style=\"").append(css).append("\">"); spanClose.addLast("</span>") }
                    else spanClose.addLast("")
                }
                "a" -> {
                    val href = p.attr("href")?.takeIf { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("mailto:") }
                    sink().append(if (href != null) "<a href=\"${escapeHtml(href)}\">" else "<a>")
                }
                "s" -> repeat((p.attr("c")?.toIntOrNull() ?: 1).coerceIn(1, 200)) { sink().append("&nbsp;") }
                "tab" -> sink().append("&emsp;")
                "line-break" -> sink().append("<br>")
                "list" -> {
                    val name = p.attr("style-name") ?: lists.lastOrNull() ?: ""
                    lists.addLast(name)
                    val level = lists.size
                    val tagName = if (styles.numberedLevels[name]?.contains(level) == true) "ol" else "ul"
                    listTags.addLast(tagName)
                    sink().append('<').append(tagName).append('>')
                }
                "list-item", "list-header" -> sink().append(if (tag == "list-header") "<li style=\"list-style:none\">" else "<li>")
                "table" -> sink().append("<div class=\"tw\"><table>")
                "table-row" -> sink().append("<tr>")
                "table-cell" -> {
                    val b = sink()
                    b.append("<td")
                    p.attr("number-columns-spanned")?.toIntOrNull()?.takeIf { it > 1 }?.let { b.append(" colspan=\"").append(it).append('"') }
                    p.attr("number-rows-spanned")?.toIntOrNull()?.takeIf { it > 1 }?.let { b.append(" rowspan=\"").append(it).append('"') }
                    b.append('>')
                }
                "covered-table-cell" -> p.skipSubtree()
                "image" -> {
                    val href = p.attr("href")
                    if (href != null && !href.contains("://") && isDisplayableImage(href)) {
                        sink().append("<img src=\"").append(escapeHtml(normalizePath(href))).append("\" alt=\"\">")
                        p.skipSubtree() // image remplaçante éventuelle
                    }
                }
            }
        }

        private fun openPara(tag: String, styleName: String?) {
            val css = styles.css(styles.resolve(styleName), withAlign = true)
            val b = StringBuilder()
            b.append('<').append(tag)
            if (tag == "div") b.append(" class=\"p\"")
            if (css.isNotEmpty()) b.append(" style=\"").append(css).append('"')
            b.append('>')
            paras.addLast(b)
            paraClose.addLast("</$tag>")
        }

        private fun end(tag: String) {
            if (!inBody) { reader.end(tag); return }
            when (tag) {
                "body" -> inBody = false
                "h", "p" -> {
                    val b = paras.removeLastOrNull() ?: return
                    b.append(paraClose.removeLast())
                    sink().append(b)
                }
                "span" -> sink().append(spanClose.removeLastOrNull() ?: "")
                "a" -> sink().append("</a>")
                "list" -> {
                    lists.removeLastOrNull()
                    sink().append("</").append(listTags.removeLastOrNull() ?: "ul").append('>')
                }
                "list-item", "list-header" -> sink().append("</li>")
                "table" -> sink().append("</table></div>")
                "table-row" -> sink().append("</tr>")
                "table-cell" -> sink().append("</td>")
                "frame" -> frameIsTitle = false
                "page" -> out.append("</section>")
            }
        }
    }

    // ---- Classeur ----

    private class SpreadsheetBuilder(private val styles: StyleTable) {
        private val reader = StyleReader(styles)

        fun run(p: XmlPullParser): List<Sheet> {
            val sheets = ArrayList<Sheet>()
            var inBody = false
            var sheet: Sheet? = null
            var row = 0
            var col = 0
            var rowRepeat = 1
            var cellRepeat = 1
            var cellNumeric = false
            var colSpan = 1
            var rowSpan = 1
            var tableDepth = 0
            val cellText = StringBuilder()
            var inCell = false
            var paraCount = 0
            var inAnnotation = 0
            // Cellules de la ligne courante (répétées ensuite rowRepeat fois).
            val rowCells = ArrayList<Triple<Int, SheetCell, IntArray?>>()

            p.walk(
                onStart = { tag ->
                    if (!inBody) {
                        if (tag == "body") inBody = true else reader.start(p, tag)
                    } else when (tag) {
                        "table" -> {
                            tableDepth++
                            if (tableDepth == 1) {
                                sheet = Sheet(p.attr("name") ?: "Feuille ${sheets.size + 1}").also { sheets += it }
                                row = 0
                            }
                        }
                        "table-row" -> if (tableDepth == 1) {
                            rowRepeat = (p.attr("number-rows-repeated")?.toIntOrNull() ?: 1).coerceAtLeast(1)
                            col = 0
                            rowCells.clear()
                        }
                        "table-cell", "covered-table-cell" -> if (tableDepth == 1) {
                            cellRepeat = (p.attr("number-columns-repeated")?.toIntOrNull() ?: 1).coerceAtLeast(1)
                            val vt = p.attr("value-type")
                            cellNumeric = vt == "float" || vt == "percentage" || vt == "currency" || vt == "date" || vt == "time"
                            colSpan = p.attr("number-columns-spanned")?.toIntOrNull() ?: 1
                            rowSpan = p.attr("number-rows-spanned")?.toIntOrNull() ?: 1
                            cellText.setLength(0)
                            paraCount = 0
                            inCell = tag == "table-cell"
                        }
                        "p" -> if (inCell && inAnnotation == 0) { if (paraCount++ > 0) cellText.append('\n') }
                        "s" -> if (inCell) repeat((p.attr("c")?.toIntOrNull() ?: 1).coerceIn(1, 100)) { cellText.append(' ') }
                        "tab" -> if (inCell) cellText.append('\t')
                        "line-break" -> if (inCell) cellText.append('\n')
                        "annotation" -> inAnnotation++
                    }
                },
                onEnd = { tag ->
                    if (!inBody) { reader.end(tag); return@walk }
                    when (tag) {
                        "body" -> inBody = false
                        "annotation" -> inAnnotation--
                        "table" -> tableDepth--
                        "table-cell", "covered-table-cell" -> if (tableDepth == 1) {
                            val text = cellText.toString()
                            if (inCell && text.isNotEmpty()) {
                                val n = cellRepeat.coerceAtMost(Sheet.MAX_COLS)
                                for (k in 0 until n) {
                                    val merge = if (k == 0 && (colSpan > 1 || rowSpan > 1)) intArrayOf(rowSpan, colSpan) else null
                                    rowCells += Triple(col + k, SheetCell(text, cellNumeric), merge)
                                }
                            }
                            col += cellRepeat.coerceAtMost(1_000_000)
                            inCell = false
                        }
                        "table-row" -> if (tableDepth == 1) {
                            val s = sheet
                            if (s != null && rowCells.isNotEmpty()) {
                                val n = rowRepeat.coerceAtMost(Sheet.MAX_ROWS)
                                for (k in 0 until n) {
                                    val r = row + k
                                    if (r >= Sheet.MAX_ROWS) { s.truncated = true; break }
                                    for ((c, cell, merge) in rowCells) {
                                        s.put(r, c, cell)
                                        if (merge != null) s.merges += intArrayOf(r, c, r + merge[0] - 1, c + merge[1] - 1)
                                    }
                                }
                            }
                            row += rowRepeat.coerceAtMost(10_000_000)
                        }
                    }
                },
                onText = { t -> if (inCell && inAnnotation == 0) cellText.append(t) },
            )
            return sheets
        }
    }
}
