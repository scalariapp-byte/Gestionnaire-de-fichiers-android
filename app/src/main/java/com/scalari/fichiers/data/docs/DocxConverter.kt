package com.scalari.fichiers.data.docs

import org.xmlpull.v1.XmlPullParser

/**
 * Word 2007+ (.docx, .docm, .dotx) → HTML. Conserve titres, gras/italique/souligné/barré,
 * couleurs, tailles, alignement, listes, tableaux (fusion horizontale), images, liens,
 * zones de texte et sauts de page. Ignore en-têtes, pieds de page et notes.
 */
object DocxConverter {

    fun convert(zip: ZipSource, title: String): RenderedDoc {
        val main = findMainPart(zip) ?: throw DocumentException("Document Word illisible (document.xml absent)")
        val rels = readRelationships(zip, main)
        val styles = readStyles(zip, rels.values.firstOrNull { it.type.endsWith("/styles") }?.target ?: "word/styles.xml")
        val numbering = readNumbering(zip, rels.values.firstOrNull { it.type.endsWith("/numbering") }?.target ?: "word/numbering.xml")
        val body = zip.open(main)!!.use { input ->
            Builder(zip, rels, styles.headings, styles.numbering, numbering).run(newXmlParser(input))
        }
        val notice = if (body.truncated) "Document très long : seul le début est affiché." else null
        return RenderedDoc.fromHtml(htmlPage(title, body.html, notice), zip)
    }

    private fun findMainPart(zip: ZipSource): String? {
        val rootRels = readRelationships(zip, "")
        rootRels.values.firstOrNull { it.type.endsWith("/officeDocument") && !it.external }?.let {
            if (zip.exists(it.target)) return it.target
        }
        return "word/document.xml".takeIf { zip.exists(it) }
    }

    // ---- Styles : niveau de titre par styleId (héritage basedOn) ----

    private class StyleDef(val name: String?, val outline: Int?, val basedOn: String?, val numId: String?, val ilvl: Int?)

    /** Par styleId de paragraphe : niveau de titre, et numérotation héritée du style (listes « List Bullet »…). */
    private class Styles(val headings: Map<String, Int>, val numbering: Map<String, Pair<String, Int>>)

    private fun readStyles(zip: ZipSource, path: String): Styles {
        val defs = HashMap<String, StyleDef>()
        zip.open(path)?.use { input ->
            val p = newXmlParser(input)
            var id: String? = null
            var name: String? = null
            var outline: Int? = null
            var basedOn: String? = null
            var numId: String? = null
            var ilvl: Int? = null
            var paragraph = false
            p.walk(
                onStart = { tag ->
                    when (tag) {
                        "style" -> {
                            paragraph = p.attr("type") == "paragraph"
                            id = p.attr("styleId"); name = null; outline = null; basedOn = null; numId = null; ilvl = null
                        }
                        "numId" -> if (id != null) numId = p.attr("val")
                        "ilvl" -> if (id != null) ilvl = p.attr("val")?.toIntOrNull()
                        "name" -> if (id != null) name = p.attr("val")
                        "basedOn" -> if (id != null) basedOn = p.attr("val")
                        "outlineLvl" -> if (id != null) outline = p.attr("val")?.toIntOrNull()
                    }
                },
                onEnd = { tag ->
                    if (tag == "style") {
                        val sid = id
                        if (sid != null && paragraph) defs[sid] = StyleDef(name, outline, basedOn, numId, ilvl)
                        id = null
                    }
                },
            )
        }
        val result = HashMap<String, Int>()
        fun level(id: String, depth: Int): Int? {
            if (depth > 10) return null
            val d = defs[id] ?: return null
            val n = d.name?.lowercase()?.trim()
            if (n != null) {
                if (n == "title" || n == "titre") return 1
                Regex("""^(heading|titre)\s*(\d)$""").find(n)?.let { return it.groupValues[2].toInt().coerceIn(1, 6) }
            }
            d.outline?.let { if (it in 0..8) return (it + 1).coerceAtMost(6) }
            return d.basedOn?.let { level(it, depth + 1) }
        }
        fun num(id: String, depth: Int): Pair<String, Int>? {
            if (depth > 10) return null
            val d = defs[id] ?: return null
            d.numId?.let { n -> return if (n == "0") null else n to (d.ilvl ?: 0) }
            return d.basedOn?.let { num(it, depth + 1) }
        }
        val nums = HashMap<String, Pair<String, Int>>()
        for (k in defs.keys) {
            level(k, 0)?.let { result[k] = it }
            num(k, 0)?.let { nums[k] = it }
        }
        return Styles(result, nums)
    }

    // ---- Numérotation : numId + niveau → liste à puces ou numérotée ----

    private class Numbering(
        val numToAbstract: Map<String, String>,
        val formats: Map<String, Map<Int, String>>,
        val starts: Map<String, Map<Int, Int>> = emptyMap(),
    ) {
        fun start(numId: String, ilvl: Int): Int = starts[numToAbstract[numId]]?.get(ilvl) ?: 1

        fun ordered(numId: String, ilvl: Int): Boolean {
            val fmt = formats[numToAbstract[numId]]?.get(ilvl) ?: return false
            return fmt != "bullet" && fmt != "none"
        }
    }

    private fun readNumbering(zip: ZipSource, path: String): Numbering {
        val numToAbstract = HashMap<String, String>()
        val formats = HashMap<String, HashMap<Int, String>>()
        val starts = HashMap<String, HashMap<Int, Int>>()
        zip.open(path)?.use { input ->
            val p = newXmlParser(input)
            var abstractId: String? = null
            var numId: String? = null
            var lvl = 0
            p.walk(
                onStart = { tag ->
                    when (tag) {
                        "abstractNum" -> abstractId = p.attr("abstractNumId")
                        "lvl" -> lvl = p.attr("ilvl")?.toIntOrNull() ?: 0
                        "start" -> abstractId?.let { a -> p.attr("val")?.toIntOrNull()?.let { starts.getOrPut(a) { HashMap() }[lvl] = it } }
                        "numFmt" -> abstractId?.let { a -> p.attr("val")?.let { formats.getOrPut(a) { HashMap() }[lvl] = it } }
                        "num" -> numId = p.attr("numId")
                        "abstractNumId" -> {
                            val n = numId
                            if (n != null && abstractId == null) p.attr("val")?.let { numToAbstract[n] = it }
                        }
                    }
                },
                onEnd = { tag ->
                    when (tag) {
                        "abstractNum" -> abstractId = null
                        "num" -> numId = null
                    }
                },
            )
        }
        return Numbering(numToAbstract, formats, starts)
    }

    // ---- Corps du document ----

    class Result(val html: CharSequence, val truncated: Boolean)

    private class Para {
        val buf = StringBuilder()
        var style: String? = null
        var jc: String? = null
        var numId: String? = null
        var ilvl: Int? = null
        var numSet = false
        /** Images flottantes ancrées dans ce paragraphe : affichées après son texte. */
        val floats = StringBuilder()
        /** Images flottantes placées au-dessus du paragraphe (décalage vertical négatif). */
        val floatsBefore = StringBuilder()
    }

    private class Run {
        val buf = StringBuilder()
        var bold = false
        var italic = false
        var underline = false
        var strike = false
        var color: String? = null
        var sizeHalfPts: Int? = null
        var highlight: String? = null
        var vertAlign: String? = null
    }

    private class Cell {
        var span = 1
        var mergedContinue = false
    }

    private class Builder(
        private val zip: ZipSource,
        private val rels: Map<String, Rel>,
        private val headings: Map<String, Int>,
        private val styleNumbering: Map<String, Pair<String, Int>>,
        private val numbering: Numbering,
    ) {
        private val containers = ArrayDeque<Container>().apply { addLast(Container(ordered = numbering)) }
        private val paras = ArrayDeque<Para>()
        private val runs = ArrayDeque<Run>()
        private val cells = ArrayDeque<Cell>()
        private val names = ArrayDeque<String>()
        private var inText = false
        private var extentWidthPx: Int? = null
        /** Numéro courant par liste (numId) et niveau : la numérotation continue même entre deux listes. */
        private val counters = HashMap<String, IntArray>()
        private var inAnchor = false
        private var anchorAbove = false
        private var anchorBehind = false
        private var anchorNoWrap = false
        private var truncated = false

        fun run(p: XmlPullParser): Result {
            p.walk(
                onStart = { tag -> start(p, tag) },
                onEnd = { tag -> end(tag) },
                onText = { text -> if (inText) appendText(text) },
            )
            val root = containers.first()
            root.closeLists()
            return Result(root.buf, truncated)
        }

        private fun out(): StringBuilder = runs.lastOrNull()?.buf ?: paras.lastOrNull()?.buf ?: containers.last().buf

        private fun appendText(text: String) {
            if (containers.first().buf.length > MAX_HTML_CHARS) { truncated = true; return }
            appendEscaped(out(), text)
        }

        private fun parent(): String? = if (names.size >= 2) names[names.size - 2] else null

        private fun start(p: XmlPullParser, tag: String) {
            names.addLast(tag)
            when (tag) {
                // Contenus en double (variante de repli) ou hors texte : ignorés.
                "Fallback", "instrText", "delText", "footnoteReference", "endnoteReference", "commentReference" -> {
                    p.skipSubtree(); names.removeLast()
                }
                "p" -> paras.addLast(Para())
                "pStyle" -> if (parent() == "pPr") paras.lastOrNull()?.style = p.attr("val")
                "jc" -> if (parent() == "pPr") paras.lastOrNull()?.jc = p.attr("val")
                "numId" -> if (parent() == "numPr") paras.lastOrNull()?.let { it.numId = p.attr("val")?.takeIf { v -> v != "0" }; it.numSet = true }
                "ilvl" -> if (parent() == "numPr") paras.lastOrNull()?.ilvl = p.attr("val")?.toIntOrNull()
                "r" -> runs.addLast(Run())
                "b", "i", "strike", "dstrike", "u", "color", "sz", "highlight", "vertAlign" ->
                    if (parent() == "rPr" && names.size >= 3 && names[names.size - 3] == "r") runProp(p, tag)
                "t" -> inText = true
                "tab" -> if (parent() == "r") out().append("&emsp;")
                "br", "cr" -> if (parent() == "r") {
                    if (p.attr("type") == "page") out().append("<hr class=\"pb\">") else out().append("<br>")
                }
                "noBreakHyphen" -> out().append('‑')
                "sym" -> p.attr("char")?.toIntOrNull(16)?.let { code ->
                    // Plage F0xx = glyphes de polices symboles (Wingdings…) sans équivalent Unicode fiable.
                    if (code in 0x20 until 0xF000) out().appendCodePoint(code) else out().append('•')
                }
                "hyperlink" -> {
                    val rel = p.attrNs("relationships", "id")?.let { rels[it] }
                    val href = rel?.takeIf { it.external }?.target
                    paras.lastOrNull()?.buf?.append(
                        if (href != null) "<a href=\"${escapeHtml(href)}\">" else "<a>"
                    )
                }
                "posOffset" -> if (parent() == "positionV" && inAnchor) {
                    anchorAbove = (p.nextText().trim().toLongOrNull() ?: 0L) < 0
                    names.removeLast() // nextText() a consommé la balise fermante
                }
                "anchor" -> { inAnchor = true; anchorAbove = false; anchorBehind = p.attr("behindDoc").let { it == "1" || it == "true" }; anchorNoWrap = false }
                "wrapNone" -> anchorNoWrap = true
                "extent" -> p.attr("cx")?.toLongOrNull()?.let { extentWidthPx = (it / 9525).toInt() }
                "blip" -> p.attrNs("relationships", "embed")?.let { image(it) }
                "imagedata" -> p.attrNs("relationships", "id")?.let { image(it) }
                "txbxContent" -> containers.addLast(Container(ordered = numbering))
                "tbl" -> {
                    containers.last().closeLists()
                    containers.last().buf.append("<div class=\"tw\"><table>")
                }
                "tr" -> containers.last().buf.append("<tr>")
                "tc" -> {
                    cells.addLast(Cell())
                    containers.addLast(Container(ordered = numbering))
                }
                "gridSpan" -> if (parent() == "tcPr") cells.lastOrNull()?.span = p.attr("val")?.toIntOrNull() ?: 1
                "vMerge" -> if (parent() == "tcPr") cells.lastOrNull()?.mergedContinue = p.attr("val") != "restart"
            }
        }

        private fun runProp(p: XmlPullParser, tag: String) {
            val run = runs.lastOrNull() ?: return
            val v = p.attr("val")
            fun on() = v == null || v == "1" || v == "true" || v == "on"
            when (tag) {
                "b" -> run.bold = on()
                "i" -> run.italic = on()
                "strike", "dstrike" -> run.strike = on()
                "u" -> run.underline = v == null || (v != "none" && v != "0" && v != "false")
                "color" -> run.color = v?.takeIf { it.length == 6 && it != "000000" && it.all { c -> c.isLetterOrDigit() } }
                "sz" -> run.sizeHalfPts = v?.toIntOrNull()
                "highlight" -> run.highlight = v?.takeIf { it != "none" }
                "vertAlign" -> run.vertAlign = v
            }
        }

        private fun image(relId: String) {
            val rel = rels[relId] ?: return
            if (rel.external) return
            if (!isDisplayableImage(rel.target)) {
                out().append("<span style=\"color:#98a2b3\">[image]</span>")
                return
            }
            // Fond décoratif placé derrière le texte (cadre vide) : sans la mise en page de Word,
            // il apparaîtrait comme un grand rectangle blanc au milieu du document.
            if (anchorBehind && anchorNoWrap && zip.bytes(rel.target)?.let { ImageInspector.isBlank(it) } == true) {
                extentWidthPx = null
                return
            }
            val w = extentWidthPx?.takeIf { it in 8..4000 }
            // Image flottante : Word la pose à côté ou sous le paragraphe d'ancrage, pas au milieu du texte.
            val para = paras.lastOrNull()
            val target = if (inAnchor && para != null) (if (anchorAbove) para.floatsBefore else para.floats) else out()
            target.append("<img src=\"").append(escapeHtml(rel.target)).append('"')
            if (w != null) target.append(" style=\"width:${w}px\"")
            target.append(" alt=\"\">")
            extentWidthPx = null
        }

        private fun end(tag: String) {
            names.removeLastOrNull()
            when (tag) {
                "anchor" -> { inAnchor = false; anchorBehind = false; anchorNoWrap = false }
                "t" -> inText = false
                "r" -> {
                    val run = runs.removeLastOrNull() ?: return
                    if (run.buf.isEmpty()) return
                    val target = runs.lastOrNull()?.buf ?: paras.lastOrNull()?.buf ?: containers.last().buf
                    emitRun(target, run)
                }
                "hyperlink" -> paras.lastOrNull()?.buf?.append("</a>")
                "p" -> {
                    val para = paras.removeLastOrNull() ?: return
                    emitParagraph(para)
                }
                "txbxContent" -> {
                    val c = containers.removeLast()
                    c.closeLists()
                    out().append("<div class=\"tb\">").append(c.buf).append("</div>")
                }
                "tc" -> {
                    val c = containers.removeLast()
                    c.closeLists()
                    val cell = cells.removeLastOrNull() ?: Cell()
                    val parentBuf = containers.last().buf
                    parentBuf.append("<td")
                    if (cell.span > 1) parentBuf.append(" colspan=\"").append(cell.span).append('"')
                    if (cell.mergedContinue) parentBuf.append(" style=\"border-top-color:transparent\"")
                    parentBuf.append('>')
                    if (!cell.mergedContinue) parentBuf.append(c.buf)
                    parentBuf.append("</td>")
                }
                "tr" -> containers.last().buf.append("</tr>")
                "tbl" -> containers.last().buf.append("</table></div>")
            }
        }

        // Dernier fragment écrit : Word découpe souvent un même mot en plusieurs « runs »
        // de mise en forme identique ; on les fusionne pour un HTML plus léger.
        private var lastTarget: StringBuilder? = null
        private var lastEnd = -1
        private var lastOpen = ""

        private fun emitRun(target: StringBuilder, run: Run) {
            val css = StringBuilder()
            if (run.color != null) css.append("color:#").append(run.color).append(';')
            // Taille Word en demi-points, rapportée à 11 pt (sz=22) = taille de base de la page.
            // Entre 8,5 et 12,5 pt, on garde la taille de base : lecture homogène sur téléphone.
            run.sizeHalfPts?.let { if (it in 8..200 && (it <= 16 || it >= 26)) css.append("font-size:").append(String.format(java.util.Locale.ROOT, "%.2f", it / 22.0)).append("em;") }
            run.highlight?.let { css.append("background:").append(highlightColor(it)).append(';') }
            val deco = listOfNotNull("underline".takeIf { run.underline }, "line-through".takeIf { run.strike })
            if (deco.isNotEmpty()) css.append("text-decoration:").append(deco.joinToString(" ")).append(';')
            val open = StringBuilder()
            val close = StringBuilder()
            if (run.bold) { open.append("<b>"); close.insert(0, "</b>") }
            if (run.italic) { open.append("<i>"); close.insert(0, "</i>") }
            when (run.vertAlign) {
                "superscript" -> { open.append("<sup>"); close.insert(0, "</sup>") }
                "subscript" -> { open.append("<sub>"); close.insert(0, "</sub>") }
            }
            if (css.isNotEmpty()) { open.append("<span style=\"").append(css).append("\">"); close.insert(0, "</span>") }
            val o = open.toString()
            val c = close.toString()
            if (c.isNotEmpty() && target === lastTarget && target.length == lastEnd && o == lastOpen) {
                target.setLength(target.length - c.length)
                target.append(run.buf).append(c)
            } else {
                target.append(o).append(run.buf).append(c)
            }
            lastTarget = target
            lastEnd = target.length
            lastOpen = o
        }

        private fun emitParagraph(para: Para) {
            val container = containers.last()
            val heading = para.style?.let { headings[it] }
            val align = when (para.jc) {
                "center" -> "center"
                "right", "end" -> "right"
                "both", "distribute" -> "justify"
                else -> null
            }
            val styleAttr = align?.let { " style=\"text-align:$it\"" } ?: ""
            val fromStyle = para.style?.let { styleNumbering[it] }
            val numId = if (para.numSet) para.numId else fromStyle?.first
            val floats = if (para.floats.isEmpty()) "" else "<div class=\"p\">${para.floats}</div>"
            if (para.floatsBefore.isNotEmpty()) {
                container.closeLists()
                container.buf.append("<div class=\"p\">").append(para.floatsBefore).append("</div>")
            }
            if (numId != null && heading == null) {
                val ilvl = (para.ilvl ?: fromStyle?.second ?: 0).coerceIn(0, 8)
                val levels = counters.getOrPut(numId) { IntArray(9) }
                levels[ilvl] = if (levels[ilvl] == 0) numbering.start(numId, ilvl) else levels[ilvl] + 1
                for (k in ilvl + 1 until 9) levels[k] = 0
                container.listItem(numId, ilvl, StringBuilder(para.buf).append(floats), styleAttr, levels[ilvl])
                return
            }
            container.closeLists()
            val empty = floats.isEmpty() && para.buf.replace(BLANK_CONTENT, "").isEmpty()
            if (empty) {
                // Suites de paragraphes vides : dans Word, elles réservent la place d'images flottantes
                // ou de cadres ; en lecture continue, une seule ligne vide suffit.
                if (container.buf.length == container.lastEmptyEnd) return
                container.buf.append("<div class=\"p\"></div>")
                container.lastEmptyEnd = container.buf.length
                return
            }
            if (heading != null) {
                container.buf.append("<h$heading$styleAttr>").append(para.buf).append("</h$heading>")
            } else {
                container.buf.append("<div class=\"p\"$styleAttr>").append(para.buf).append("</div>")
            }
            container.buf.append(floats)
        }
    }

    /** Zone recevant des paragraphes (corps, cellule, zone de texte), avec sa pile de listes ouvertes. */
    private class Container(private val ordered: Numbering) {
        val buf = StringBuilder()
        /** Longueur de [buf] juste après le dernier paragraphe vide émis (-1 : aucun). */
        var lastEmptyEnd = -1
        private val lists = ArrayDeque<String>() // "ul" ou "ol"
        private var itemOpen = false

        fun listItem(numId: String, ilvl: Int, content: CharSequence, styleAttr: String, number: Int) {
            val depth = ilvl.coerceIn(0, 8) + 1
            val tag = if (ordered.ordered(numId, ilvl)) "ol" else "ul"
            while (lists.size > depth) popList()
            if (lists.size == depth && lists.last() != tag) popList()
            if (lists.size < depth) {
                while (lists.size < depth) {
                    buf.append('<').append(tag).append('>')
                    lists.addLast(tag)
                    itemOpen = false
                    if (lists.size < depth) { buf.append("<li style=\"list-style:none\">"); itemOpen = true }
                }
            } else {
                closeItem()
            }
            buf.append("<li")
            if (tag == "ol") buf.append(" value=\"").append(number).append('"')
            buf.append(styleAttr).append('>').append(content)
            itemOpen = true
        }

        /** Ferme la liste la plus profonde ; l'élément parent (s'il existe) reste ouvert. */
        private fun popList() {
            closeItem()
            buf.append("</").append(lists.removeLast()).append('>')
            itemOpen = lists.isNotEmpty()
        }

        private fun closeItem() {
            if (itemOpen) { buf.append("</li>"); itemOpen = false }
        }

        fun closeLists() {
            while (lists.isNotEmpty()) popList()
            itemOpen = false
        }
    }

    /** Balises sans contenu visible (hors images et sauts de page), espaces et tabulations. */
    private val BLANK_CONTENT = Regex("<(?!img|hr)[^>]*>|&emsp;|&nbsp;|\\s")

    private fun highlightColor(name: String): String = when (name) {
        "yellow" -> "#fff59d"
        "green" -> "#c8e6c9"
        "cyan" -> "#b2ebf2"
        "magenta" -> "#f8bbd0"
        "blue" -> "#bbdefb"
        "red" -> "#ffcdd2"
        "darkBlue" -> "#9fa8da"
        "darkCyan" -> "#80cbc4"
        "darkGreen" -> "#a5d6a7"
        "darkMagenta" -> "#ce93d8"
        "darkRed" -> "#ef9a9a"
        "darkYellow" -> "#e6ee9c"
        "darkGray" -> "#bdbdbd"
        "lightGray" -> "#eeeeee"
        else -> "#fff59d"
    }
}
