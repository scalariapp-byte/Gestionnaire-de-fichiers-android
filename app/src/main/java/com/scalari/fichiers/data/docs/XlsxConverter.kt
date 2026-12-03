package com.scalari.fichiers.data.docs

import org.xmlpull.v1.XmlPullParser

/** Excel 2007+ (.xlsx, .xlsm, .xltx) → tableau HTML par feuille. Affiche les valeurs calculées enregistrées. */
object XlsxConverter {

    fun convert(zip: ZipSource, title: String): RenderedDoc {
        val workbook = readRelationships(zip, "").values
            .firstOrNull { it.type.endsWith("/officeDocument") && !it.external }?.target
            ?.takeIf { zip.exists(it) } ?: "xl/workbook.xml"
        if (!zip.exists(workbook)) throw DocumentException("Classeur Excel illisible (workbook.xml absent)")
        val rels = readRelationships(zip, workbook)
        val shared = rels.values.firstOrNull { it.type.endsWith("/sharedStrings") }?.target?.let { readSharedStrings(zip, it) } ?: emptyList()
        val styles = rels.values.firstOrNull { it.type.endsWith("/styles") }?.target?.let { readStyles(zip, it) } ?: Styles(emptyList(), emptyList())

        val entries = ArrayList<Pair<String, String>>() // nom, chemin
        var date1904 = false
        zip.open(workbook)!!.use { input ->
            val p = newXmlParser(input)
            p.walk(onStart = { tag ->
                when (tag) {
                    "sheet" -> {
                        val name = p.attr("name") ?: "Feuille ${entries.size + 1}"
                        val target = p.attrNs("relationships", "id")?.let { rels[it] }?.target
                        val hidden = p.attr("state") == "hidden" || p.attr("state") == "veryHidden"
                        if (target != null && !hidden) entries += name to target
                    }
                    "workbookPr" -> date1904 = p.attr("date1904").let { it == "1" || it == "true" }
                }
            }, onEnd = {})
        }
        val sheets = entries.mapNotNull { (name, path) ->
            zip.open(path)?.use { readSheet(newXmlParser(it), name, shared, styles, date1904) }
        }
        return RenderedDoc.fromHtml(SheetRenderer.render(title, sheets), zip)
    }

    private fun readSharedStrings(zip: ZipSource, path: String): List<String> {
        val list = ArrayList<String>()
        zip.open(path)?.use { input ->
            val p = newXmlParser(input)
            val sb = StringBuilder()
            var inT = false
            var phonetic = 0
            p.walk(
                onStart = { tag ->
                    when (tag) {
                        "si" -> sb.setLength(0)
                        "t" -> inT = phonetic == 0
                        "rPh" -> phonetic++
                    }
                },
                onEnd = { tag ->
                    when (tag) {
                        "si" -> list += sb.toString()
                        "t" -> inT = false
                        "rPh" -> phonetic--
                    }
                },
                onText = { if (inT) sb.append(it) },
            )
        }
        return list
    }

    /** Par index de style de cellule (attribut s) : date ? pourcentage ? gras ? mise en forme CSS. */
    private class Styles(
        val dates: List<Boolean>,
        val percents: List<Boolean>,
        val bold: List<Boolean> = emptyList(),
        val css: List<String?> = emptyList(),
    )

    private class Font(var bold: Boolean = false, var italic: Boolean = false, var color: String? = null)

    /** Couleur ARGB Excel (« FFRRGGBB ») → « #RRGGBB » ; les couleurs de thème ne sont pas lues. */
    private fun argb(v: String?): String? {
        val hex = v?.takeIf { it.length == 8 && it.all { c -> c.isLetterOrDigit() } } ?: return null
        return "#" + hex.substring(2)
    }

    private fun readStyles(zip: ZipSource, path: String): Styles {
        val custom = HashMap<Int, String>()
        val dates = ArrayList<Boolean>()
        val percents = ArrayList<Boolean>()
        val fonts = ArrayList<Font>()
        val fills = ArrayList<String?>()
        val bold = ArrayList<Boolean>()
        val css = ArrayList<String?>()
        zip.open(path)?.use { input ->
            val p = newXmlParser(input)
            var inCellXfs = false
            var inFonts = false
            var inFills = false
            var font: Font? = null
            var fill: String? = null
            var inFill = false
            var solid = false
            // xf en cours : police, remplissage, alignement (enfant <alignment>).
            var xfFont = 0
            var xfFill = 0
            var xfAlign: String? = null
            var inXf = false
            fun closeXf() {
                val f = fonts.getOrNull(xfFont)
                bold += f?.bold == true
                val sb = StringBuilder()
                f?.color?.takeIf { !it.equals("#000000", true) }?.let { sb.append("color:").append(it).append(';') }
                if (f?.italic == true) sb.append("font-style:italic;")
                fills.getOrNull(xfFill)?.let { sb.append("background:").append(it).append(';') }
                when (xfAlign) {
                    "center", "centerContinuous" -> sb.append("text-align:center;")
                    "right" -> sb.append("text-align:right;")
                    "left" -> sb.append("text-align:left;")
                }
                css += sb.toString().ifEmpty { null }
                inXf = false
            }
            p.walk(
                onStart = { tag ->
                    when (tag) {
                        "fonts" -> inFonts = true
                        "font" -> if (inFonts) font = Font()
                        "b" -> font?.bold = p.attr("val").let { it == null || it == "1" || it == "true" }
                        "i" -> font?.italic = p.attr("val").let { it == null || it == "1" || it == "true" }
                        "color" -> if (font != null) font?.color = argb(p.attr("rgb"))
                        "fills" -> inFills = true
                        "fill" -> if (inFills) { inFill = true; fill = null }
                        "patternFill" -> if (inFill) solid = p.attr("patternType") == "solid"
                        "fgColor" -> if (inFill && solid) fill = argb(p.attr("rgb"))?.takeIf { !it.equals("#FFFFFF", true) }
                        "alignment" -> if (inXf) xfAlign = p.attr("horizontal")
                        "numFmt" -> {
                            val id = p.attr("numFmtId")?.toIntOrNull()
                            val code = p.attr("formatCode")
                            if (id != null && code != null) custom[id] = code
                        }
                        "cellXfs" -> inCellXfs = true
                        "xf" -> if (inCellXfs) {
                            if (inXf) closeXf()
                            inXf = true
                            xfFont = p.attr("fontId")?.toIntOrNull() ?: 0
                            xfFill = p.attr("fillId")?.toIntOrNull() ?: 0
                            xfAlign = null
                            val id = p.attr("numFmtId")?.toIntOrNull() ?: 0
                            val code = custom[id]
                            dates += if (code != null) NumberFormats.isDateCode(code) else NumberFormats.isBuiltinDate(id)
                            percents += if (code != null) NumberFormats.isPercentCode(code) else id == 9 || id == 10
                        }
                    }
                },
                onEnd = { tag ->
                    when (tag) {
                        "cellXfs" -> { if (inXf) closeXf(); inCellXfs = false }
                        "xf" -> if (inCellXfs && inXf) closeXf()
                        "font" -> if (inFonts) { font?.let { fonts += it }; font = null }
                        "fonts" -> inFonts = false
                        "fill" -> if (inFills) { fills += fill; inFill = false }
                        "fills" -> inFills = false
                    }
                },
            )
        }
        return Styles(dates, percents, bold, css)
    }

    private fun readSheet(p: XmlPullParser, name: String, shared: List<String>, styles: Styles, date1904: Boolean): Sheet {
        val sheet = Sheet(name)
        var row = -1
        var nextCol = 0
        var col = 0
        var type: String? = null
        var style = 0
        var value: String? = null
        val inline = StringBuilder()
        var inV = false
        var inInlineT = false
        var inIs = false
        p.walk(
            onStart = { tag ->
                when (tag) {
                    "row" -> {
                        row = p.attr("r")?.toIntOrNull()?.minus(1) ?: (row + 1)
                        nextCol = 0
                    }
                    "c" -> {
                        val ref = p.attr("r")?.let { SheetRenderer.parseRef(it) }
                        col = ref?.second ?: nextCol
                        if (ref != null) row = ref.first
                        type = p.attr("t")
                        style = p.attr("s")?.toIntOrNull() ?: 0
                        value = null
                        inline.setLength(0)
                    }
                    "v" -> { inV = true; value = "" }
                    "is" -> inIs = true
                    "t" -> if (inIs) inInlineT = true
                    "rPh" -> if (inIs) inInlineT = false
                    "col" -> {
                        // Largeur Excel en caractères → px (≈ 7 px par caractère + marge), bornée.
                        val min = p.attr("min")?.toIntOrNull() ?: 0
                        val max = p.attr("max")?.toIntOrNull() ?: min
                        val w = p.attr("width")?.toDoubleOrNull()
                        val hidden = p.attr("hidden").let { it == "1" || it == "true" }
                        if (w != null && min >= 1 && !hidden) {
                            val px = (w * 7 + 5).toInt().coerceIn(24, 360)
                            for (c in min..minOf(max, Sheet.MAX_COLS)) sheet.colWidths[c - 1] = px
                        }
                    }
                    "mergeCell" -> p.attr("ref")?.split(':')?.let { parts ->
                        val a = SheetRenderer.parseRef(parts[0])
                        val b = parts.getOrNull(1)?.let { SheetRenderer.parseRef(it) }
                        if (a != null && b != null) sheet.merges += intArrayOf(a.first, a.second, b.first, b.second)
                    }
                }
            },
            onEnd = { tag ->
                when (tag) {
                    "v" -> inV = false
                    "t" -> inInlineT = false
                    "is" -> inIs = false
                    "c" -> {
                        nextCol = col + 1
                        val v = value
                        val cell: SheetCell? = when (type) {
                            "s" -> v?.trim()?.toIntOrNull()?.let { shared.getOrNull(it) }?.let { SheetCell(it) }
                            "inlineStr" -> SheetCell(inline.toString())
                            "str" -> v?.let { SheetCell(it) }
                            "b" -> v?.let { SheetCell(if (it.trim() == "1") "VRAI" else "FAUX") }
                            "e" -> v?.let { SheetCell(it) }
                            else -> v?.trim()?.toDoubleOrNull()?.let { d ->
                                when {
                                    styles.dates.getOrElse(style) { false } -> SheetCell(NumberFormats.formatDate(d, date1904), numeric = true)
                                    else -> SheetCell(NumberFormats.formatNumber(d, styles.percents.getOrElse(style) { false }), numeric = true)
                                }
                            } ?: v?.let { SheetCell(it) }
                        }
                        if (cell != null) {
                            val b = styles.bold.getOrElse(style) { false }
                            val css = styles.css.getOrNull(style)
                            sheet.put(row, col, if (b || css != null) SheetCell(cell.text, cell.numeric, b, css) else cell)
                        }
                    }
                }
            },
            onText = { text ->
                if (inV) value = (value ?: "") + text
                else if (inInlineT) inline.append(text)
            },
        )
        return sheet
    }
}
