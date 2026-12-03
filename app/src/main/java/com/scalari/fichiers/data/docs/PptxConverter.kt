package com.scalari.fichiers.data.docs

import org.xmlpull.v1.XmlPullParser

/**
 * PowerPoint 2007+ (.pptx, .ppsx, .potx, .pptm) → une carte par diapositive avec titres, textes,
 * listes, tableaux et images, dans l'ordre du fichier. La mise en page graphique n'est pas reproduite.
 */
object PptxConverter {

    fun convert(zip: ZipSource, title: String): RenderedDoc {
        val presentation = readRelationships(zip, "").values
            .firstOrNull { it.type.endsWith("/officeDocument") && !it.external }?.target
            ?.takeIf { zip.exists(it) } ?: "ppt/presentation.xml"
        if (!zip.exists(presentation)) throw DocumentException("Présentation illisible (presentation.xml absent)")
        val rels = readRelationships(zip, presentation)
        val slides = ArrayList<String>()
        zip.open(presentation)!!.use { input ->
            val p = newXmlParser(input)
            p.walk(onStart = { tag ->
                if (tag == "sldId") p.attrNs("relationships", "id")?.let { rels[it] }?.let { slides += it.target }
            }, onEnd = {})
        }
        val body = StringBuilder()
        var truncated = false
        slides.forEachIndexed { i, path ->
            if (body.length > MAX_HTML_CHARS) { truncated = true; return@forEachIndexed }
            val slideRels = readRelationships(zip, path)
            val content = zip.open(path)?.use { SlideBuilder(slideRels).run(newXmlParser(it)) } ?: ""
            body.append("<section class=\"slide\"><div class=\"sn\">Diapositive ").append(i + 1).append(" / ").append(slides.size).append("</div>")
            body.append(content.ifBlank { "<div class=\"p\" style=\"color:#98a2b3\">(diapositive sans texte)</div>" })
            body.append("</section>")
        }
        if (slides.isEmpty()) body.append("<div class=\"p\">Aucune diapositive.</div>")
        val notice = if (truncated) "Présentation très longue : seul le début est affiché." else "Aperçu du contenu : textes et images de chaque diapositive, sans la mise en page d'origine."
        return RenderedDoc.fromHtml(htmlPage(title, body, notice), zip)
    }

    private class SlideBuilder(private val rels: Map<String, Rel>) {
        private val out = StringBuilder()
        private val para = StringBuilder()
        private var shapeIsTitle = false
        private var inText = false
        private var inPara = false
        private var lvl = 0
        private var bullet = false
        private var runBold = false
        private var runItalic = false
        private var runUnderline = false
        private var runSize: Int? = null
        private var runText = StringBuilder()
        private var inRun = false
        private var listDepth = 0
        private var tableDepth = 0
        private val cell = StringBuilder()
        private var inCell = false

        fun run(p: XmlPullParser): String {
            p.walk(
                onStart = { tag -> start(p, tag) },
                onEnd = { tag -> end(tag) },
                onText = { if (inText) runText.append(it) },
            )
            closeLists()
            return out.toString()
        }

        private fun target(): StringBuilder = if (inCell) cell else out

        private fun start(p: XmlPullParser, tag: String) {
            when (tag) {
                "Fallback" -> p.skipSubtree()
                "sp" -> shapeIsTitle = false
                "ph" -> {
                    val t = p.attr("type")
                    if (t == "title" || t == "ctrTitle") shapeIsTitle = true
                }
                "p" -> {
                    inPara = true
                    para.setLength(0)
                    lvl = 0
                    bullet = false
                }
                "pPr" -> if (inPara) {
                    lvl = p.attr("lvl")?.toIntOrNull() ?: 0
                }
                "buChar", "buAutoNum" -> if (inPara) bullet = true
                "buNone" -> if (inPara) bullet = false
                "r", "fld" -> {
                    inRun = true
                    runBold = false; runItalic = false; runUnderline = false; runSize = null
                    runText.setLength(0)
                }
                "rPr" -> if (inRun) {
                    runBold = p.attr("b") == "1" || p.attr("b") == "true"
                    runItalic = p.attr("i") == "1" || p.attr("i") == "true"
                    runUnderline = p.attr("u").let { it != null && it != "none" }
                    runSize = p.attr("sz")?.toIntOrNull()
                }
                "t" -> if (inRun) inText = true
                "br" -> if (inPara) para.append("<br>")
                "blip" -> p.attrNs("relationships", "embed")?.let { rels[it] }?.let { rel ->
                    if (!rel.external && isDisplayableImage(rel.target)) {
                        closeLists()
                        target().append("<div class=\"p\"><img src=\"").append(escapeHtml(rel.target)).append("\" alt=\"\"></div>")
                    }
                }
                "tbl" -> {
                    closeLists()
                    tableDepth++
                    out.append("<div class=\"tw\"><table>")
                }
                "tr" -> if (tableDepth > 0) out.append("<tr>")
                "tc" -> if (tableDepth > 0) {
                    inCell = true
                    cell.setLength(0)
                    out.append("<td")
                    p.attr("gridSpan")?.toIntOrNull()?.takeIf { it > 1 }?.let { out.append(" colspan=\"").append(it).append('"') }
                    p.attr("rowSpan")?.toIntOrNull()?.takeIf { it > 1 }?.let { out.append(" rowspan=\"").append(it).append('"') }
                    if (p.attr("hMerge") == "1" || p.attr("vMerge") == "1") out.append(" style=\"display:none\"")
                    out.append('>')
                }
            }
        }

        private fun end(tag: String) {
            when (tag) {
                "t" -> inText = false
                "r", "fld" -> {
                    inRun = false
                    if (runText.isEmpty()) return
                    val open = StringBuilder()
                    val close = StringBuilder()
                    if (runBold) { open.append("<b>"); close.insert(0, "</b>") }
                    if (runItalic) { open.append("<i>"); close.insert(0, "</i>") }
                    if (runUnderline) { open.append("<u>"); close.insert(0, "</u>") }
                    val size = runSize
                    if (size != null && !shapeIsTitle && size >= 2400) { open.append("<span style=\"font-size:1.2em\">"); close.insert(0, "</span>") }
                    para.append(open)
                    appendEscaped(para, runText)
                    para.append(close)
                }
                "p" -> {
                    inPara = false
                    if (para.isEmpty()) return
                    when {
                        inCell -> cell.append("<div class=\"p\">").append(para).append("</div>")
                        shapeIsTitle -> { closeLists(); out.append("<h2>").append(para).append("</h2>") }
                        bullet || lvl > 0 -> {
                            val depth = lvl.coerceIn(0, 6) + 1
                            while (listDepth < depth) { out.append("<ul>"); listDepth++ }
                            while (listDepth > depth) { out.append("</ul>"); listDepth-- }
                            out.append("<li>").append(para).append("</li>")
                        }
                        else -> { closeLists(); out.append("<div class=\"p\">").append(para).append("</div>") }
                    }
                }
                "sp" -> { closeLists(); shapeIsTitle = false }
                "tc" -> if (tableDepth > 0) {
                    inCell = false
                    out.append(cell).append("</td>")
                }
                "tr" -> if (tableDepth > 0) out.append("</tr>")
                "tbl" -> if (tableDepth > 0) { tableDepth--; out.append("</table></div>") }
            }
        }

        private fun closeLists() {
            while (listDepth > 0) { out.append("</ul>"); listDepth-- }
        }
    }
}
