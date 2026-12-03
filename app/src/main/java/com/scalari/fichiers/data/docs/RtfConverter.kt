package com.scalari.fichiers.data.docs

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/**
 * RTF → HTML : paragraphes, gras/italique/souligné/barré, exposant/indice, alignement,
 * tableaux simples, Unicode (\uN) et pages de codes (\ansicpg, \'hh). Images et objets ignorés.
 */
object RtfConverter {

    fun convert(data: ByteArray, title: String): RenderedDoc {
        val body = Parser(data).run()
        return RenderedDoc.fromHtml(htmlPage(title, body.html, if (body.truncated) "Document très long : seul le début est affiché." else null), null)
    }

    private class Format(
        var bold: Boolean = false,
        var italic: Boolean = false,
        var underline: Boolean = false,
        var strike: Boolean = false,
        var sup: Boolean = false,
        var sub: Boolean = false,
        var skip: Boolean = false,
        var uc: Int = 1,
        var align: String? = null,
        var inTable: Boolean = false,
    ) {
        fun copy() = Format(bold, italic, underline, strike, sup, sub, skip, uc, align, inTable)
        fun sameRun(o: Format) = bold == o.bold && italic == o.italic && underline == o.underline &&
            strike == o.strike && sup == o.sup && sub == o.sub
    }

    class Result(val html: CharSequence, val truncated: Boolean)

    private val skipDestinations = setOf(
        "fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "header", "footer", "headerl", "headerr",
        "headerf", "footerl", "footerr", "footerf", "footnote", "fldinst", "themedata", "colorschememapping",
        "datastore", "latentstyles", "listtable", "listoverridetable", "rsidtbl", "generator", "xmlnstbl",
        "mmathPr", "pgdsctbl", "bkmkstart", "bkmkend", "filetbl", "revtbl", "annotation", "atnid", "atnauthor",
        "nonshppict", "shpinst", "blipuid", "falt", "panose", "wgrffmtfilter", "listtext", "pntext", "pntxta", "pntxtb",
    )

    private class Parser(private val d: ByteArray) {
        private var i = 0
        private var fmt = Format()
        private val stack = ArrayDeque<Format>()
        private var charset: Charset = Charsets.ISO_8859_1.let { runCatching { Charset.forName("windows-1252") }.getOrDefault(it) }
        private val out = StringBuilder()
        private val para = StringBuilder()
        private var runFmt: Format? = null
        private val pendingBytes = ByteArrayOutputStream()
        private var skipChars = 0
        // Tableau : cellules de la ligne en cours, lignes déjà émises.
        private val rowCells = ArrayList<String>()
        private var tableOpen = false
        private var truncated = false

        fun run(): Result {
            while (i < d.size) {
                if (out.length > MAX_HTML_CHARS) { truncated = true; break }
                val c = d[i].toInt() and 0xFF
                when (c) {
                    '{'.code -> { flushBytes(); stack.addLast(fmt.copy()); i++ }
                    '}'.code -> { flushBytes(); fmt = stack.removeLastOrNull() ?: fmt; i++ }
                    '\\'.code -> controlWord()
                    '\r'.code, '\n'.code -> i++
                    else -> { i++; if (!consumeSkip()) byte(c) }
                }
            }
            flushBytes()
            endParagraph(force = false)
            closeTable()
            return Result(out, truncated)
        }

        /** Après \uN, les [skipChars] caractères de repli suivants sont ignorés. */
        private fun consumeSkip(): Boolean {
            if (skipChars > 0) { skipChars--; return true }
            return false
        }

        private fun byte(b: Int) {
            if (fmt.skip) return
            pendingBytes.write(b)
        }

        private fun flushBytes() {
            if (pendingBytes.size() == 0) return
            val s = String(pendingBytes.toByteArray(), charset)
            pendingBytes.reset()
            emit(s)
        }

        private fun emit(s: String) {
            if (fmt.skip || s.isEmpty()) return
            val rf = runFmt
            if (rf == null || !rf.sameRun(fmt)) {
                closeRun()
                openRun()
            }
            appendEscaped(para, s)
        }

        private fun openRun() {
            val f = fmt.copy()
            if (f.bold) para.append("<b>")
            if (f.italic) para.append("<i>")
            if (f.underline) para.append("<u>")
            if (f.strike) para.append("<s>")
            if (f.sup) para.append("<sup>")
            if (f.sub) para.append("<sub>")
            runFmt = f
        }

        private fun closeRun() {
            val f = runFmt ?: return
            if (f.sub) para.append("</sub>")
            if (f.sup) para.append("</sup>")
            if (f.strike) para.append("</s>")
            if (f.underline) para.append("</u>")
            if (f.italic) para.append("</i>")
            if (f.bold) para.append("</b>")
            runFmt = null
        }

        private fun endParagraph(force: Boolean) {
            flushBytes()
            closeRun()
            if (para.isEmpty() && !force) return
            if (fmt.inTable) {
                // Paragraphe dans une cellule : simple saut de ligne dans la cellule.
                if (para.isNotEmpty()) para.append("<br>")
                return
            }
            closeTable()
            out.append("<div class=\"p\"")
            fmt.align?.let { out.append(" style=\"text-align:").append(it).append('"') }
            out.append('>').append(para).append("</div>")
            para.setLength(0)
        }

        private fun endCell() {
            flushBytes()
            closeRun()
            var cell = para.toString()
            if (cell.endsWith("<br>")) cell = cell.removeSuffix("<br>")
            rowCells += cell
            para.setLength(0)
        }

        private fun endRow() {
            if (!tableOpen) { out.append("<div class=\"tw\"><table>"); tableOpen = true }
            out.append("<tr>")
            for (c in rowCells) out.append("<td>").append(c).append("</td>")
            out.append("</tr>")
            rowCells.clear()
        }

        private fun closeTable() {
            if (rowCells.isNotEmpty()) endRow()
            if (tableOpen) { out.append("</table></div>"); tableOpen = false }
        }

        private fun controlWord() {
            i++ // '\'
            if (i >= d.size) return
            val c = d[i].toInt() and 0xFF
            // Symboles de contrôle.
            if (!c.toChar().isLetter()) {
                i++
                when (c.toChar()) {
                    '\'' -> {
                        if (i + 2 <= d.size) {
                            val hex = String(d, i, 2, Charsets.ISO_8859_1).toIntOrNull(16)
                            i += 2
                            if (hex != null && !consumeSkip()) byte(hex)
                        }
                    }
                    '\\', '{', '}' -> if (!consumeSkip()) byte(c)
                    '~' -> { flushBytes(); emit(" ") }
                    '_' -> { flushBytes(); emit("‑") }
                    '-' -> Unit
                    '*' -> fmt.skip = true
                    '\n', '\r' -> endParagraph(force = true)
                    else -> Unit
                }
                return
            }
            val start = i
            while (i < d.size && (d[i].toInt() and 0xFF).toChar().isLetter() && i - start < 32) i++
            val word = String(d, start, i - start, Charsets.ISO_8859_1)
            var param: Int? = null
            if (i < d.size && (d[i] == '-'.code.toByte() || (d[i].toInt() and 0xFF).toChar().isDigit())) {
                val ps = i
                i++
                while (i < d.size && (d[i].toInt() and 0xFF).toChar().isDigit() && i - ps < 11) i++
                param = String(d, ps, i - ps, Charsets.ISO_8859_1).toIntOrNull()
            }
            if (i < d.size && d[i] == ' '.code.toByte()) i++ // délimiteur
            handle(word, param)
        }

        private fun handle(word: String, param: Int?) {
            if (word in skipDestinations) { flushBytes(); fmt.skip = true; return }
            if (fmt.skip) {
                // Groupe ignoré : seules les données binaires doivent être sautées.
                if (word == "bin") i += (param ?: 0).coerceAtLeast(0)
                return
            }
            if (word != "u" && word != "bin") flushBytes()
            when (word) {
                "ansicpg" -> param?.let { cp ->
                    runCatching { Charset.forName(if (cp == 65001) "UTF-8" else "windows-$cp") }
                        .recoverCatching { Charset.forName("cp$cp") }
                        .getOrNull()?.let { charset = it }
                }
                "mac" -> runCatching { Charset.forName("x-MacRoman") }.getOrNull()?.let { charset = it }
                "par", "sect" -> endParagraph(force = true)
                "line" -> emitRaw("<br>")
                "page" -> { endParagraph(force = false); out.append("<hr class=\"pb\">") }
                "tab" -> emit("\t")
                "emdash" -> emit("—")
                "endash" -> emit("–")
                "bullet" -> emit("•")
                "lquote" -> emit("‘")
                "rquote" -> emit("’")
                "ldblquote" -> emit("“")
                "rdblquote" -> emit("”")
                "emspace", "enspace", "qmspace" -> emit(" ")
                "b" -> fmt.bold = param != 0
                "i" -> fmt.italic = param != 0
                "ul", "uld", "uldb", "ulw", "ulth", "uldash" -> fmt.underline = param != 0
                "ulnone" -> fmt.underline = false
                "strike", "striked" -> fmt.strike = param != 0
                "super" -> { fmt.sup = true; fmt.sub = false }
                "sub" -> { fmt.sub = true; fmt.sup = false }
                "nosupersub" -> { fmt.sup = false; fmt.sub = false }
                "plain" -> { fmt.bold = false; fmt.italic = false; fmt.underline = false; fmt.strike = false; fmt.sup = false; fmt.sub = false }
                "pard" -> { fmt.align = null; fmt.inTable = false }
                "qc" -> fmt.align = "center"
                "qr" -> fmt.align = "right"
                "qj" -> fmt.align = "justify"
                "ql" -> fmt.align = null
                "intbl" -> fmt.inTable = true
                "cell", "nestcell" -> endCell()
                "row", "nestrow" -> { if (para.isNotEmpty()) endCell(); endRow() }
                "uc" -> fmt.uc = param ?: 1
                "u" -> {
                    flushBytes()
                    param?.let { v ->
                        val cp = if (v < 0) v + 65536 else v
                        emit(cp.toChar().toString())
                    }
                    skipChars = fmt.uc
                }
                "bin" -> { flushBytes(); i += (param ?: 0).coerceAtLeast(0) }
            }
        }

        private fun emitRaw(html: String) {
            if (fmt.skip) return
            closeRun()
            para.append(html)
        }
    }
}
