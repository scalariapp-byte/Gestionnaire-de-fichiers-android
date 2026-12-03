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
            Builder(zip, rels, styles.headings, styles.numbering, numbering, styles.props, styles.defaults).run(newXmlParser(input))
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

    /**
     * Mise en forme d'un style ou d'un paragraphe (valeurs Word : retraits et espacements en twips,
     * taille en demi-points). null = non défini à ce niveau (hérité).
     */
    private class Props {
        var jc: String? = null
        var indLeft: Int? = null
        var indFirst: Int? = null
        var before: Int? = null
        var after: Int? = null
        var shade: String? = null
        var bold: Boolean? = null
        var italic: Boolean? = null
        var color: String? = null
        var sz: Int? = null
        var serif: Boolean? = null

        fun inheritFrom(o: Props) {
            if (jc == null) jc = o.jc
            if (indLeft == null) indLeft = o.indLeft
            if (indFirst == null) indFirst = o.indFirst
            if (before == null) before = o.before
            if (after == null) after = o.after
            if (shade == null) shade = o.shade
            if (bold == null) bold = o.bold
            if (italic == null) italic = o.italic
            if (color == null) color = o.color
            if (sz == null) sz = o.sz
            if (serif == null) serif = o.serif
        }

        fun copy() = Props().also { it.inheritFrom(this) }
    }

    /** Lit une propriété de paragraphe (sous pPr) ou de caractère (sous rPr) dans [into]. */
    private fun readProp(p: XmlPullParser, tag: String, inPPr: Boolean, inRPr: Boolean, into: Props) {
        val v = p.attr("val")
        fun on() = v == null || v == "1" || v == "true" || v == "on"
        if (inPPr && !inRPr) when (tag) {
            "jc" -> into.jc = v
            "ind" -> {
                (p.attr("left") ?: p.attr("start"))?.toIntOrNull()?.let { into.indLeft = it }
                p.attr("firstLine")?.toIntOrNull()?.let { into.indFirst = it }
                p.attr("hanging")?.toIntOrNull()?.let { into.indFirst = -it }
            }
            "spacing" -> {
                p.attr("before")?.toIntOrNull()?.let { into.before = it }
                p.attr("after")?.toIntOrNull()?.let { into.after = it }
            }
            "shd" -> into.shade = shadeColor(p)
        }
        if (inRPr) when (tag) {
            "b" -> into.bold = on()
            "i" -> into.italic = on()
            "color" -> into.color = textColor(v)
            "sz" -> v?.toIntOrNull()?.let { into.sz = it }
            "rFonts" -> (p.attr("ascii") ?: p.attr("hAnsi"))?.let { into.serif = isSerif(it) }
        }
    }

    private fun textColor(v: String?): String? =
        v?.takeIf { it.length == 6 && it.all { c -> c.isLetterOrDigit() } }?.let { if (it.equals("000000", true)) "" else it }

    private fun shadeColor(p: XmlPullParser): String? =
        p.attr("fill")?.takeIf { it.length == 6 && it.all { c -> c.isLetterOrDigit() } && !it.equals("FFFFFF", true) && !it.equals("auto", true) }

    private val SERIF_FONTS = listOf("times", "georgia", "cambria", "garamond", "antiqua", "palatino", "bookman", "century schoolbook", "baskerville", "didot", "constantia")

    private fun isSerif(font: String): Boolean {
        val f = font.lowercase()
        return "sans" !in f && SERIF_FONTS.any { it in f }
    }

    private class StyleDef(val name: String?, val outline: Int?, val basedOn: String?, val numId: String?, val ilvl: Int?, val props: Props)

    /** Par styleId de paragraphe : niveau de titre, et numérotation héritée du style (listes « List Bullet »…). */
    private class Styles(
        val headings: Map<String, Int>,
        val numbering: Map<String, Pair<String, Int>>,
        /** Mise en forme résolue (héritage basedOn + valeurs par défaut du document). */
        val props: Map<String, Props> = emptyMap(),
        val defaults: Props = Props(),
    )

    private fun readStyles(zip: ZipSource, path: String): Styles {
        val defs = HashMap<String, StyleDef>()
        val defaults = Props()
        zip.open(path)?.use { input ->
            val p = newXmlParser(input)
            var id: String? = null
            var name: String? = null
            var outline: Int? = null
            var basedOn: String? = null
            var numId: String? = null
            var ilvl: Int? = null
            var paragraph = false
            var props = Props()
            var inDefaults = false
            var inPPr = false
            var inRPr = false
            p.walk(
                onStart = { tag ->
                    when (tag) {
                        "docDefaults" -> inDefaults = true
                        "pPr" -> inPPr = true
                        "rPr" -> inRPr = true
                        "jc", "ind", "spacing", "shd", "b", "i", "color", "sz", "rFonts" ->
                            if (id != null) readProp(p, tag, inPPr, inRPr, props)
                            else if (inDefaults) readProp(p, tag, inPPr, inRPr, defaults)
                    }
                    when (tag) {
                        "style" -> {
                            paragraph = p.attr("type") == "paragraph"
                            id = p.attr("styleId"); name = null; outline = null; basedOn = null; numId = null; ilvl = null
                            props = Props()
                        }
                        "numId" -> if (id != null) numId = p.attr("val")
                        "ilvl" -> if (id != null) ilvl = p.attr("val")?.toIntOrNull()
                        "name" -> if (id != null) name = p.attr("val")
                        "basedOn" -> if (id != null) basedOn = p.attr("val")
                        "outlineLvl" -> if (id != null) outline = p.attr("val")?.toIntOrNull()
                    }
                },
                onEnd = { tag ->
                    when (tag) {
                        "docDefaults" -> inDefaults = false
                        "pPr" -> inPPr = false
                        "rPr" -> inRPr = false
                    }
                    if (tag == "style") {
                        val sid = id
                        if (sid != null && paragraph) defs[sid] = StyleDef(name, outline, basedOn, numId, ilvl, props)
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
        // Mise en forme : style → parents (basedOn) → valeurs par défaut du document.
        val resolved = HashMap<String, Props>()
        for ((k, d) in defs) {
            val r = d.props.copy()
            var parent = d.basedOn
            var depth = 0
            while (parent != null && depth++ < 10) {
                val pd = defs[parent] ?: break
                r.inheritFrom(pd.props)
                parent = pd.basedOn
            }
            r.inheritFrom(defaults)
            resolved[k] = r
        }
        // Style « Normal » (par défaut) : appliqué aux paragraphes sans style.
        defs.entries.firstOrNull { it.value.name.equals("Normal", ignoreCase = true) }?.let { resolved[""] = resolved[it.key]!! }
        return Styles(result, nums, resolved, defaults)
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
        /** Mise en forme directe du paragraphe (pPr), prioritaire sur le style. */
        val direct = Props()
        /** Images flottantes ancrées dans ce paragraphe : affichées après son texte. */
        val floats = StringBuilder()
        /** Images flottantes placées au-dessus du paragraphe (décalage vertical négatif). */
        val floatsBefore = StringBuilder()
    }

    private class Run {
        val buf = StringBuilder()
        var bold: Boolean? = null
        var italic: Boolean? = null
        var underline = false
        var strike = false
        var color: String? = null
        var sizeHalfPts: Int? = null
        var highlight: String? = null
        var vertAlign: String? = null
        var serif: Boolean? = null
        var shade: String? = null
    }

    private class Cell {
        var span = 1
        var mergedContinue = false
        var shade: String? = null
    }

    /** Tableau en cours : bordures décidées à la première ligne (après tblPr). */
    private class TableInfo(val buf: StringBuilder, val classPos: Int) {
        var styled = false
        var borders: Boolean? = null
        var decided = false
    }

    private class Builder(
        private val zip: ZipSource,
        private val rels: Map<String, Rel>,
        private val headings: Map<String, Int>,
        private val styleNumbering: Map<String, Pair<String, Int>>,
        private val numbering: Numbering,
        private val styleProps: Map<String, Props>,
        private val defaults: Props,
    ) {
        /** Taille de base du document (demi-points) : les autres tailles s'expriment par rapport à elle. */
        private val baseSz = (styleProps[""]?.sz ?: defaults.sz ?: 22).coerceIn(12, 40)
        private val tables = ArrayDeque<TableInfo>()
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
                "ind", "spacing" -> if (parent() == "pPr") paras.lastOrNull()?.let { readProp(p, tag, true, false, it.direct) }
                "shd" -> when (parent()) {
                    "pPr" -> paras.lastOrNull()?.direct?.shade = shadeColor(p)
                    "rPr" -> runs.lastOrNull()?.shade = shadeColor(p)
                    "tcPr" -> cells.lastOrNull()?.shade = shadeColor(p)
                }
                "rFonts" -> if (parent() == "rPr" && names.size >= 3 && names[names.size - 3] == "r") {
                    (p.attr("ascii") ?: p.attr("hAnsi"))?.let { runs.lastOrNull()?.serif = isSerif(it) }
                }
                "tblStyle" -> if (parent() == "tblPr") tables.lastOrNull()?.styled = true
                "top", "left", "bottom", "right", "start", "end", "insideH", "insideV" -> if (parent() == "tblBorders") {
                    val t = tables.lastOrNull()
                    if (t != null) {
                        val visible = p.attr("val").let { it != null && it != "none" && it != "nil" }
                        t.borders = (t.borders ?: false) || visible
                    }
                }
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
                    val buf = containers.last().buf
                    buf.append("<div class=\"tw\"><table")
                    tables.addLast(TableInfo(buf, buf.length))
                    buf.append('>')
                }
                "tr" -> {
                    // Bordures : explicites (tblBorders), sinon celles d'un style de tableau ;
                    // sans style, Word n'en dessine pas (« Tableau normal »).
                    tables.lastOrNull()?.takeIf { !it.decided }?.let { t ->
                        t.decided = true
                        if (!(t.borders ?: t.styled)) t.buf.insert(t.classPos, " class=\"nb\"")
                    }
                    containers.last().buf.append("<tr>")
                }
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
                "color" -> run.color = textColor(v)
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
                    val css = StringBuilder()
                    if (cell.mergedContinue) css.append("border-top-color:transparent;")
                    cell.shade?.let { css.append("background:#").append(it).append(';') }
                    if (css.isNotEmpty()) parentBuf.append(" style=\"").append(css).append('"')
                    parentBuf.append('>')
                    if (!cell.mergedContinue) parentBuf.append(c.buf)
                    parentBuf.append("</td>")
                }
                "tr" -> containers.last().buf.append("</tr>")
                "tbl" -> {
                    tables.removeLastOrNull()
                    containers.last().buf.append("</table></div>")
                }
            }
        }

        // Dernier fragment écrit : Word découpe souvent un même mot en plusieurs « runs »
        // de mise en forme identique ; on les fusionne pour un HTML plus léger.
        private var lastTarget: StringBuilder? = null
        private var lastEnd = -1
        private var lastOpen = ""

        private fun paraSize(ps: Props?): Int = (ps?.sz ?: baseSz).coerceIn(8, 200)

        /** Mise en forme du style du paragraphe courant (ou du style Normal). */
        private fun paraStyle(): Props? = paras.lastOrNull()?.let { styleProps[it.style ?: ""] ?: styleProps[""] } ?: styleProps[""]

        private fun emitRun(target: StringBuilder, run: Run) {
            val ps = paraStyle()
            val css = StringBuilder()
            // Couleur : celle du run, sinon celle du style est posée sur le paragraphe ("" = noir explicite).
            run.color?.let { c -> if (c.isEmpty()) { if (!ps?.color.isNullOrEmpty()) css.append("color:#000;") } else css.append("color:#").append(c).append(';') }
            // Taille en demi-points, rapportée à celle du paragraphe ; écarts faibles ignorés
            // (lecture homogène sur téléphone).
            val paraSz = paraSize(ps)
            run.sizeHalfPts?.let { if (it in 8..200 && kotlin.math.abs(it - paraSz) >= 4) css.append("font-size:").append(String.format(java.util.Locale.ROOT, "%.2f", it.toDouble() / paraSz)).append("em;") }
            run.serif?.let { if (it != (ps?.serif ?: false)) css.append(if (it) SERIF_CSS else SANS_CSS) }
            run.shade?.let { css.append("background:#").append(it).append(';') }
            run.highlight?.let { css.append("background:").append(highlightColor(it)).append(';') }
            val deco = listOfNotNull("underline".takeIf { run.underline }, "line-through".takeIf { run.strike })
            if (deco.isNotEmpty()) css.append("text-decoration:").append(deco.joinToString(" ")).append(';')
            val open = StringBuilder()
            val close = StringBuilder()
            if (run.bold ?: ps?.bold ?: false) { open.append("<b>"); close.insert(0, "</b>") }
            if (run.italic ?: ps?.italic ?: false) { open.append("<i>"); close.insert(0, "</i>") }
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
            val ps = (styleProps[para.style ?: ""] ?: styleProps[""])
            val eff = para.direct.copy().also { d -> ps?.let { d.inheritFrom(it) } }
            val align = when (para.jc ?: eff.jc) {
                "center" -> "center"
                "right", "end" -> "right"
                "both", "distribute" -> "justify"
                else -> null
            }
            val css = StringBuilder()
            align?.let { css.append("text-align:").append(it).append(';') }
            eff.shade?.let { css.append("background:#").append(it).append(";padding:2px 4px;") }
            eff.color?.takeIf { it.isNotEmpty() }?.let { css.append("color:#").append(it).append(';') }
            if (eff.serif == true) css.append(SERIF_CSS)
            val paraSz = paraSize(ps)
            if (heading == null && kotlin.math.abs(paraSz - baseSz) >= 4) {
                css.append("font-size:").append(String.format(java.util.Locale.ROOT, "%.2f", paraSz.toDouble() / baseSz)).append("em;")
            }
            val numbered = (if (para.numSet) para.numId else styleNumbering[para.style ?: ""]?.first) != null
            // Retraits et espacements (twips → px, 1 px = 15 twips), bornés pour un écran de téléphone.
            if (!numbered && heading == null) {
                // Dans un tableau, la place manque : retraits réduits.
                val maxLeft = if (containers.size == 1) 120 else 16
                eff.indLeft?.let { if (it > 0) css.append("margin-left:").append((it / 15).coerceAtMost(maxLeft)).append("px;") }
                eff.indFirst?.let { if (it != 0) css.append("text-indent:").append((it / 15).coerceIn(-maxLeft / 2, maxLeft / 2)).append("px;") }
            }
            if (containers.size == 1 && heading == null) {
                eff.before?.let { css.append("margin-top:").append((it / 15).coerceIn(0, 36)).append("px;") }
                eff.after?.let { css.append("margin-bottom:").append((it / 15).coerceIn(0, 36)).append("px;") }
            }
            val styleAttr = if (css.isEmpty()) "" else " style=\"$css\""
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

    private const val SERIF_CSS = "font-family:Georgia,'Times New Roman',serif;"
    private const val SANS_CSS = "font-family:sans-serif;"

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
