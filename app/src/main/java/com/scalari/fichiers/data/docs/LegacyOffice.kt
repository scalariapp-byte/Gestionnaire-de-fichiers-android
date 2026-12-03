package com.scalari.fichiers.data.docs

import java.nio.charset.Charset

/**
 * Formats binaires Office 97-2003. Extraction du contenu sans mise en forme :
 * texte des documents Word (.doc), valeurs des classeurs Excel (.xls), texte des diapositives PowerPoint (.ppt).
 */
object LegacyOffice {

    private val cp1252: Charset = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)

    fun convert(cfb: Cfb, extension: String, title: String): RenderedDoc {
        if (cfb.hasStream("EncryptedPackage") || cfb.hasStream("EncryptionInfo")) {
            throw DocumentException("Document protégé par mot de passe")
        }
        val html = when {
            cfb.hasStream("WordDocument") -> word(cfb, title)
            cfb.hasStream("Workbook") || cfb.hasStream("Book") -> excel(cfb, title)
            cfb.hasStream("PowerPoint Document") -> powerPoint(cfb, title)
            else -> throw DocumentException(
                if (extension == "msg") "Les messages Outlook (.msg) ne sont pas pris en charge"
                else "Format Office 97-2003 non reconnu"
            )
        }
        return RenderedDoc.fromHtml(html, null)
    }

    // ---------------- Word 97-2003 ----------------

    private fun word(cfb: Cfb, title: String): String {
        val wd = cfb.stream("WordDocument") ?: throw DocumentException("Document Word illisible")
        val ident = le16(wd, 0)
        if (ident != 0xA5EC) {
            // Word 6/95 ou fichier atypique : extraction de secours du texte lisible.
            return htmlPage(title, plainToHtml(salvageText(wd)), "Ancien format Word : texte brut extrait, mise en forme non conservée.")
        }
        val flags = le16(wd, 0x0A)
        if (flags and 0x0100 != 0) throw DocumentException("Document protégé par mot de passe")
        val table = cfb.stream(if (flags and 0x0200 != 0) "1Table" else "0Table")
            ?: throw DocumentException("Document Word illisible (table absente)")

        var pos = 32
        val csw = le16(wd, pos); pos += 2 + csw * 2
        val cslw = le16(wd, pos); val lwStart = pos + 2; pos += 2 + cslw * 4
        val ccpText = le32(wd, lwStart + 3 * 4)
        val fcStart = pos + 2
        val fcClx = le32(wd, fcStart + 33 * 8)
        val lcbClx = le32(wd, fcStart + 33 * 8 + 4)

        val text = runCatching { piecesText(wd, table, fcClx, lcbClx, ccpText) }.getOrNull()
            ?: return htmlPage(title, plainToHtml(salvageText(wd)), "Texte extrait partiellement, mise en forme non conservée.")
        return htmlPage(title, wordTextToHtml(text), "Format Word 97-2003 : texte et tableaux affichés sans la mise en forme d'origine.")
    }

    /** Reconstitue le texte du corps du document à partir de la table des morceaux (Clx / PlcPcd). */
    private fun piecesText(wd: ByteArray, table: ByteArray, fcClx: Int, lcbClx: Int, ccpText: Int): String {
        if (fcClx < 0 || lcbClx <= 0 || fcClx + lcbClx > table.size) throw IllegalStateException("Clx")
        var p = fcClx
        val end = fcClx + lcbClx
        while (p < end && table[p].toInt() == 0x01) {
            val cb = le16(table, p + 1)
            p += 3 + cb
        }
        if (p >= end || table[p].toInt() != 0x02) throw IllegalStateException("Pcdt")
        val lcb = le32(table, p + 1)
        val plc = p + 5
        val n = (lcb - 4) / 12
        if (n <= 0 || plc + lcb > table.size) throw IllegalStateException("PlcPcd")
        val limit = if (ccpText > 0) ccpText else Int.MAX_VALUE
        val sb = StringBuilder()
        for (k in 0 until n) {
            val cpStart = le32(table, plc + k * 4)
            val cpEnd = le32(table, plc + (k + 1) * 4)
            if (cpStart >= limit) break
            val count = (minOf(cpEnd, limit) - cpStart).coerceAtLeast(0)
            val pcd = plc + (n + 1) * 4 + k * 8
            val raw = le32(table, pcd + 2)
            val compressed = raw and 0x40000000 != 0
            val fc = raw and 0x3FFFFFFF
            if (compressed) {
                val off = fc / 2
                val len = count.coerceAtMost(wd.size - off).coerceAtLeast(0)
                if (off in wd.indices) sb.append(String(wd, off, len, cp1252))
            } else {
                val len = (count * 2).coerceAtMost(wd.size - fc).coerceAtLeast(0)
                if (fc in wd.indices) sb.append(String(wd, fc, len and 1.inv(), Charsets.UTF_16LE))
            }
            if (sb.length > MAX_HTML_CHARS) break
        }
        return sb.toString()
    }

    /** Caractères spéciaux Word : \r paragraphe, 0x07 fin de cellule, 0x13-0x15 champs, 0x0C saut de page… */
    private fun wordTextToHtml(text: String): String {
        val out = StringBuilder()
        val para = StringBuilder()
        val cells = ArrayList<String>()
        var tableOpen = false
        val fields = ArrayDeque<Boolean>() // true = partie instruction (masquée)
        var prevCellMark = false

        fun flushPara() {
            if (tableOpen && cells.isEmpty()) { out.append("</table></div>"); tableOpen = false }
            out.append("<div class=\"p\">").append(para).append("</div>")
            para.setLength(0)
        }
        for (ch in text) {
            val c = ch.code
            when {
                c == 0x13 -> { fields.addLast(true); continue }
                c == 0x14 -> { if (fields.isNotEmpty()) { fields.removeLast(); fields.addLast(false) }; continue }
                c == 0x15 -> { fields.removeLastOrNull(); continue }
                fields.any { it } -> continue
            }
            val isCellMark = c == 0x07
            when {
                isCellMark -> {
                    if (prevCellMark && para.isEmpty() && cells.isNotEmpty()) {
                        // Marque de fin de ligne : émet la ligne du tableau.
                        if (!tableOpen) { out.append("<div class=\"tw\"><table>"); tableOpen = true }
                        out.append("<tr>")
                        for (cell in cells) out.append("<td>").append(cell).append("</td>")
                        out.append("</tr>")
                        cells.clear()
                    } else {
                        cells += para.toString()
                        para.setLength(0)
                    }
                }
                c == '\r'.code -> if (cells.isNotEmpty()) para.append("<br>") else flushPara()
                c == 0x0B -> para.append("<br>")
                c == 0x0C -> { if (para.isNotEmpty()) flushPara(); out.append("<hr class=\"pb\">") }
                c == 0x09 -> para.append("&emsp;")
                c == 0x1E -> para.append('‑')
                c == 0xA0 -> para.append("&nbsp;")
                c < 0x20 -> Unit // images, notes, marques internes
                else -> appendEscaped(para, ch.toString())
            }
            prevCellMark = isCellMark
        }
        if (cells.isNotEmpty()) {
            if (!tableOpen) { out.append("<div class=\"tw\"><table>"); tableOpen = true }
            out.append("<tr>")
            for (cell in cells) out.append("<td>").append(cell).append("</td>")
            out.append("</tr>")
        }
        if (tableOpen) out.append("</table></div>")
        if (para.isNotEmpty()) out.append("<div class=\"p\">").append(para).append("</div>")
        return out.toString()
    }

    /** Secours : suites de caractères lisibles (UTF-16 puis 8 bits). */
    private fun salvageText(b: ByteArray): String {
        val sb = StringBuilder()
        val run = StringBuilder()
        var i = 0
        while (i + 1 < b.size) {
            val c = le16(b, i)
            if (c == 0x0D || (c in 0x20..0xFFFD && c !in 0xD800..0xDFFF && Character.isDefined(c) && !Character.isISOControl(c))) {
                run.append(c.toChar())
            } else {
                if (run.length >= 8) sb.append(run).append('\n')
                run.setLength(0)
            }
            i += 2
        }
        if (run.length >= 8) sb.append(run)
        return sb.toString().replace('\r', '\n')
    }

    private fun plainToHtml(text: String): String {
        val sb = StringBuilder()
        for (line in text.split('\n')) {
            sb.append("<div class=\"p\">")
            appendEscaped(sb, line)
            sb.append("</div>")
        }
        return sb.toString()
    }

    // ---------------- Excel 97-2003 (BIFF8, BIFF5) ----------------

    private class Record(val type: Int, val offset: Int, val length: Int)

    private fun records(b: ByteArray, start: Int): Sequence<Record> = sequence {
        var p = start
        while (p + 4 <= b.size) {
            val type = le16(b, p)
            val len = le16(b, p + 2)
            if (p + 4 + len > b.size) break
            yield(Record(type, p + 4, len))
            p += 4 + len
        }
    }

    private fun excel(cfb: Cfb, title: String): String {
        val wb = cfb.stream("Workbook") ?: cfb.stream("Book") ?: throw DocumentException("Classeur illisible")
        // BOF : version BIFF (0x0600 = BIFF8 ; 0x0500 = BIFF5/7).
        val biff8 = le16(wb, 4) == 0x0600
        val sheetsInfo = ArrayList<Pair<String, Int>>()
        val sst = ArrayList<String>()
        val formats = HashMap<Int, String>()
        val xfFormat = ArrayList<Int>()
        var date1904 = false
        val all = records(wb, 0).toList()
        var idx = 0
        while (idx < all.size) {
            val r = all[idx]
            when (r.type) {
                0x2F -> throw DocumentException("Classeur protégé par mot de passe")
                0x22 -> date1904 = le16(wb, r.offset) == 1
                0x85 -> { // BOUNDSHEET
                    val pos = le32(wb, r.offset)
                    val type = wb[r.offset + 5].toInt()
                    val hidden = wb[r.offset + 4].toInt() and 0x03
                    val name = if (biff8) {
                        val cch = wb[r.offset + 6].toInt() and 0xFF
                        val high = wb[r.offset + 7].toInt() and 0x01 != 0
                        readChars(wb, r.offset + 8, cch, high)
                    } else {
                        val cch = wb[r.offset + 6].toInt() and 0xFF
                        String(wb, r.offset + 7, cch.coerceAtMost(wb.size - r.offset - 7), cp1252)
                    }
                    if (type == 0 && hidden == 0) sheetsInfo += name to pos
                }
                0xFC -> { // SST + CONTINUE
                    val chunks = arrayListOf(r.offset until r.offset + r.length)
                    var j = idx + 1
                    while (j < all.size && all[j].type == 0x3C) {
                        chunks += all[j].offset until all[j].offset + all[j].length
                        j++
                    }
                    readSst(wb, chunks, sst)
                    idx = j - 1
                }
                0x41E -> { // FORMAT
                    val id = le16(wb, r.offset)
                    val code = if (biff8) {
                        val cch = le16(wb, r.offset + 2)
                        val high = wb[r.offset + 4].toInt() and 0x01 != 0
                        readChars(wb, r.offset + 5, cch, high)
                    } else {
                        val cch = wb[r.offset + 2].toInt() and 0xFF
                        String(wb, r.offset + 3, cch.coerceAtMost(wb.size - r.offset - 3), cp1252)
                    }
                    formats[id] = code
                }
                0xE0 -> xfFormat += le16(wb, r.offset + 2) // XF : index de format
                0x0A -> break // EOF du bloc global
            }
            idx++
        }
        fun isDate(xf: Int): Boolean {
            val f = xfFormat.getOrNull(xf) ?: return false
            return formats[f]?.let { NumberFormats.isDateCode(it) } ?: NumberFormats.isBuiltinDate(f)
        }
        fun isPercent(xf: Int): Boolean {
            val f = xfFormat.getOrNull(xf) ?: return false
            return formats[f]?.let { NumberFormats.isPercentCode(it) } ?: (f == 9 || f == 10)
        }
        fun number(v: Double, xf: Int) = SheetCell(
            if (isDate(xf)) NumberFormats.formatDate(v, date1904) else NumberFormats.formatNumber(v, isPercent(xf)),
            numeric = true,
        )

        val sheets = sheetsInfo.map { (name, start) ->
            val sheet = Sheet(name)
            var pendingFormula: IntArray? = null
            var depth = 0 // graphiques incorporés : sous-blocs BOF…EOF imbriqués
            for (r in records(wb, start)) {
                val o = r.offset
                if (r.type == 0x809) { depth++; continue }
                if (r.type == 0x0A) { if (--depth <= 0) break else continue }
                if (depth > 1) continue
                when (r.type) {
                    0xFD -> { // LABELSST
                        val s = sst.getOrNull(le32(wb, o + 6))
                        if (s != null) sheet.put(le16(wb, o), le16(wb, o + 2), SheetCell(s))
                    }
                    0x204 -> { // LABEL
                        val text = if (biff8) readChars(wb, o + 9, le16(wb, o + 6), wb[o + 8].toInt() and 1 != 0)
                        else String(wb, o + 8, le16(wb, o + 6).coerceAtMost(wb.size - o - 8), cp1252)
                        sheet.put(le16(wb, o), le16(wb, o + 2), SheetCell(text))
                    }
                    0x203 -> sheet.put(le16(wb, o), le16(wb, o + 2), number(double(wb, o + 6), le16(wb, o + 4)))
                    0x27E -> sheet.put(le16(wb, o), le16(wb, o + 2), number(rk(le32(wb, o + 6)), le16(wb, o + 4)))
                    0xBD -> { // MULRK
                        val row = le16(wb, o)
                        val first = le16(wb, o + 2)
                        val count = (r.length - 6) / 6
                        for (k in 0 until count) {
                            val p = o + 4 + k * 6
                            sheet.put(row, first + k, number(rk(le32(wb, p + 2)), le16(wb, p)))
                        }
                    }
                    0x06 -> { // FORMULA : valeur en cache
                        val row = le16(wb, o); val col = le16(wb, o + 2); val xf = le16(wb, o + 4)
                        if (le16(wb, o + 12) == 0xFFFF) {
                            when (wb[o + 6].toInt()) {
                                0 -> pendingFormula = intArrayOf(row, col)
                                1 -> sheet.put(row, col, SheetCell(if (wb[o + 8].toInt() != 0) "VRAI" else "FAUX"))
                                2 -> sheet.put(row, col, SheetCell(errorText(wb[o + 8].toInt())))
                            }
                        } else sheet.put(row, col, number(double(wb, o + 6), xf))
                    }
                    0x207 -> pendingFormula?.let { (row, col) -> // STRING (résultat texte de formule)
                        val text = if (biff8) readChars(wb, o + 3, le16(wb, o), wb[o + 2].toInt() and 1 != 0)
                        else String(wb, o + 2, le16(wb, o).coerceAtMost(wb.size - o - 2), cp1252)
                        sheet.put(row, col, SheetCell(text))
                        pendingFormula = null
                    }
                    0x205 -> { // BOOLERR
                        val v = wb[o + 6].toInt()
                        val text = if (wb[o + 7].toInt() == 0) (if (v != 0) "VRAI" else "FAUX") else errorText(v)
                        sheet.put(le16(wb, o), le16(wb, o + 2), SheetCell(text))
                    }
                    0xE5 -> { // MERGEDCELLS
                        val n = le16(wb, o)
                        for (k in 0 until n) {
                            val p = o + 2 + k * 8
                            if (p + 8 > o + r.length) break
                            sheet.merges += intArrayOf(le16(wb, p), le16(wb, p + 4), le16(wb, p + 2), le16(wb, p + 6))
                        }
                    }
                }
            }
            sheet
        }
        return SheetRenderer.render(title, sheets)
    }

    private fun errorText(code: Int): String = when (code) {
        0x00 -> "#NUL!"
        0x07 -> "#DIV/0!"
        0x0F -> "#VALEUR!"
        0x17 -> "#REF!"
        0x1D -> "#NOM?"
        0x24 -> "#NOMBRE!"
        0x2A -> "#N/A"
        else -> "#ERREUR"
    }

    private fun double(b: ByteArray, off: Int): Double {
        val lo = le32(b, off).toLong() and 0xFFFFFFFFL
        val hi = le32(b, off + 4).toLong() and 0xFFFFFFFFL
        return java.lang.Double.longBitsToDouble((hi shl 32) or lo)
    }

    private fun rk(v: Int): Double {
        val d = if (v and 0x02 != 0) (v shr 2).toDouble()
        else java.lang.Double.longBitsToDouble(((v and 0xFFFFFFFC.toInt()).toLong() and 0xFFFFFFFFL) shl 32)
        return if (v and 0x01 != 0) d / 100.0 else d
    }

    private fun readChars(b: ByteArray, off: Int, count: Int, high: Boolean): String {
        if (off !in b.indices || count <= 0) return ""
        return if (high) String(b, off, (count * 2).coerceAtMost(b.size - off) and 1.inv(), Charsets.UTF_16LE)
        else String(b, off, count.coerceAtMost(b.size - off), Charsets.ISO_8859_1)
    }

    /** Table des chaînes partagées, réparties sur SST + CONTINUE (un octet d'options à chaque reprise). */
    private fun readSst(b: ByteArray, chunks: List<IntRange>, out: MutableList<String>) {
        var ci = 0
        var p = chunks[0].first
        fun avail() = chunks[ci].last + 1 - p
        fun nextChunk(): Boolean {
            ci++
            if (ci >= chunks.size) return false
            p = chunks[ci].first
            return true
        }
        fun ensure(n: Int): Boolean {
            while (avail() < n) {
                if (avail() > 0) return false
                if (!nextChunk()) return false
            }
            return true
        }
        fun skip(nIn: Int) {
            var n = nIn
            while (n > 0) {
                val a = avail()
                if (a <= 0) { if (!nextChunk()) return; continue }
                val k = minOf(a, n)
                p += k; n -= k
            }
        }
        val unique = le32(b, p + 4)
        p += 8
        repeat(unique.coerceIn(0, 2_000_000)) {
            if (!ensure(3)) return
            val cch = le16(b, p)
            var flags = b[p + 2].toInt()
            p += 3
            var runs = 0
            var ext = 0
            if (flags and 0x08 != 0) { if (!ensure(2)) return; runs = le16(b, p); p += 2 }
            if (flags and 0x04 != 0) { if (!ensure(4)) return; ext = le32(b, p); p += 4 }
            val sb = StringBuilder(cch)
            var remaining = cch
            while (remaining > 0) {
                if (avail() <= 0) {
                    if (!nextChunk()) break
                    flags = b[p].toInt(); p += 1 // reprise : nouvel octet d'options
                }
                val high = flags and 0x01 != 0
                val can = if (high) avail() / 2 else avail()
                val k = minOf(can, remaining)
                if (k <= 0) { if (!nextChunk()) break; flags = b[p].toInt(); p += 1; continue }
                if (high) { sb.append(String(b, p, k * 2, Charsets.UTF_16LE)); p += k * 2 }
                else { sb.append(String(b, p, k, Charsets.ISO_8859_1)); p += k }
                remaining -= k
            }
            out += sb.toString()
            skip(runs * 4 + ext)
        }
    }

    // ---------------- PowerPoint 97-2003 ----------------

    private fun powerPoint(cfb: Cfb, title: String): String {
        val s = cfb.stream("PowerPoint Document") ?: throw DocumentException("Présentation illisible")
        // 1) Textes de SlideListWithText (instance 0 = diapositives), découpés par SlidePersistAtom.
        val slides = ArrayList<MutableList<Pair<Int, String>>>()
        fun walk(start: Int, end: Int, depth: Int, inSlideList: Boolean) {
            var p = start
            while (p + 8 <= end && depth < 12) {
                val verInst = le16(s, p)
                val type = le16(s, p + 2)
                val len = le32(s, p + 4)
                if (len < 0 || p + 8 + len > end) break
                val body = p + 8
                val isContainer = verInst and 0x0F == 0x0F
                if (type == 0x2F14) throw DocumentException("Présentation protégée par mot de passe") // CryptSession10Container
                when {
                    type == 0x0FF0 && isContainer -> if ((verInst shr 4) == 0) walk(body, body + len, depth + 1, true)
                    isContainer -> walk(body, body + len, depth + 1, inSlideList)
                    inSlideList && type == 0x03F3 -> slides.add(ArrayList())
                    inSlideList && type == 0x0F9F -> slides.lastOrNull()?.add(le32(s, body) to "")
                    inSlideList && (type == 0x0FA0 || type == 0x0FA8) -> {
                        val text = if (type == 0x0FA0) String(s, body, len and 1.inv(), Charsets.UTF_16LE) else String(s, body, len, cp1252)
                        val list = slides.lastOrNull() ?: ArrayList<Pair<Int, String>>().also { slides.add(it) }
                        val last = list.lastOrNull()
                        if (last != null && last.second.isEmpty()) list[list.size - 1] = last.first to text else list += 1 to text
                    }
                }
                p = body + len
            }
        }
        walk(0, s.size, 0, false)
        // 2) Repli : textes contenus dans les dessins de chaque diapositive (fichiers enregistrés par Office récent).
        if (slides.all { list -> list.all { it.second.isBlank() } }) {
            slides.clear()
            fun walkSlides(start: Int, end: Int, depth: Int, current: MutableList<Pair<Int, String>>?) {
                var p = start
                while (p + 8 <= end && depth < 16) {
                    val verInst = le16(s, p)
                    val type = le16(s, p + 2)
                    val len = le32(s, p + 4)
                    if (len < 0 || p + 8 + len > end) break
                    val body = p + 8
                    val isContainer = verInst and 0x0F == 0x0F
                    when {
                        type == 0x03EE && isContainer -> { // Slide
                            val list = ArrayList<Pair<Int, String>>()
                            slides.add(list)
                            walkSlides(body, body + len, depth + 1, list)
                        }
                        type == 0x03F8 || type == 0x0FD9 -> Unit // MainMaster, HeadersFooters : ignorés
                        isContainer || type == 0xF00D -> walkSlides(body, body + len, depth + 1, current)
                        current != null && type == 0x0F9F -> current += le32(s, body) to ""
                        current != null && (type == 0x0FA0 || type == 0x0FA8) -> {
                            val text = if (type == 0x0FA0) String(s, body, len and 1.inv(), Charsets.UTF_16LE) else String(s, body, len, cp1252)
                            val last = current.lastOrNull()
                            if (last != null && last.second.isEmpty()) current[current.size - 1] = last.first to text else current += 1 to text
                        }
                    }
                    p = body + len
                }
            }
            walkSlides(0, s.size, 0, null)
        }
        val nonEmpty = slides.filter { list -> list.any { it.second.isNotBlank() } }
        if (nonEmpty.isEmpty() && cfb.hasStream("EncryptedSummary")) throw DocumentException("Présentation protégée par mot de passe")
        val body = StringBuilder()
        nonEmpty.forEachIndexed { i, list ->
            body.append("<section class=\"slide\"><div class=\"sn\">Diapositive ").append(i + 1).append("</div>")
            for ((kind, text) in list) {
                if (text.isBlank()) continue
                val lines = text.split('\r', '\u000B').filter { it.isNotBlank() }
                if (kind == 0 || kind == 6) { // titre, titre centré
                    body.append("<h2>"); appendEscaped(body, lines.joinToString(" ")); body.append("</h2>")
                } else if (lines.size > 1) {
                    body.append("<ul>")
                    for (l in lines) { body.append("<li>"); appendEscaped(body, l); body.append("</li>") }
                    body.append("</ul>")
                } else {
                    body.append("<div class=\"p\">"); appendEscaped(body, lines.firstOrNull() ?: ""); body.append("</div>")
                }
            }
            body.append("</section>")
        }
        if (nonEmpty.isEmpty()) body.append("<div class=\"p\">Aucun texte trouvé dans cette présentation.</div>")
        return htmlPage(title, body, "Format PowerPoint 97-2003 : texte des diapositives uniquement.")
    }
}
