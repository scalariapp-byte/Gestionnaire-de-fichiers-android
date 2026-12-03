package com.scalari.fichiers.data.docs

import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.TreeMap

/** Feuille de calcul en mémoire, indépendante du format (xlsx, xls, ods). */
class Sheet(val name: String) {
    /** ligne → (colonne → cellule), indices à partir de 0. */
    val rows = TreeMap<Int, TreeMap<Int, SheetCell>>()
    val merges = ArrayList<IntArray>() // [r1, c1, r2, c2] inclusifs
    /** Largeur des colonnes en px (si le fichier l'indique). */
    val colWidths = HashMap<Int, Int>()
    var truncated = false

    fun put(row: Int, col: Int, cell: SheetCell) {
        if (row < 0 || col < 0) return
        if (row >= MAX_ROWS || col >= MAX_COLS) { truncated = true; return }
        if (cell.text.isEmpty()) return
        rows.getOrPut(row) { TreeMap() }[col] = cell
    }

    companion object {
        const val MAX_ROWS = 5000
        const val MAX_COLS = 120
    }
}

/** [css] : mise en forme supplémentaire de la cellule (couleurs, italique, alignement). */
class SheetCell(val text: String, val numeric: Boolean = false, val bold: Boolean = false, val css: String? = null)

object SheetRenderer {

    fun render(title: String, sheets: List<Sheet>): String {
        val body = StringBuilder()
        val visible = sheets.ifEmpty { listOf(Sheet("Feuille 1")) }
        if (visible.size > 1) {
            body.append("<div class=\"sheet-tabs\">")
            visible.forEachIndexed { i, s ->
                body.append("<a href=\"#s").append(i).append("\">").append(escapeHtml(s.name)).append("</a>")
            }
            body.append("</div>")
        }
        var truncated = false
        visible.forEachIndexed { i, sheet ->
            body.append("<h3 id=\"s").append(i).append("\">").append(escapeHtml(sheet.name)).append("</h3>")
            if (sheet.truncated) truncated = true
            if (body.length > MAX_HTML_CHARS) { truncated = true; return@forEachIndexed }
            renderSheet(body, sheet)
        }
        val notice = if (truncated) "Aperçu limité aux ${Sheet.MAX_ROWS} premières lignes et ${Sheet.MAX_COLS} premières colonnes de chaque feuille." else null
        return htmlPage(title, body, notice, wide = true)
    }

    private fun renderSheet(sb: StringBuilder, sheet: Sheet) {
        if (sheet.rows.isEmpty()) {
            sb.append("<div class=\"p\" style=\"color:#667085\">Feuille vide</div>")
            return
        }
        val lastRow = sheet.rows.lastKey()
        var lastCol = 0
        for (r in sheet.rows.values) lastCol = maxOf(lastCol, r.lastKey())
        // Fusions : cellule d'origine → (rowspan, colspan) ; cellules couvertes ignorées.
        val spans = HashMap<Long, IntArray>()
        val covered = HashSet<Long>()
        for (m in sheet.merges) {
            val r1 = m[0]; val c1 = m[1]
            val r2 = minOf(m[2], lastRow); val c2 = minOf(m[3], lastCol)
            if (r2 < r1 || c2 < c1 || (r2 - r1 + 1).toLong() * (c2 - c1 + 1) > 100_000) continue
            spans[key(r1, c1)] = intArrayOf(r2 - r1 + 1, c2 - c1 + 1)
            for (r in r1..r2) for (c in c1..c2) if (r != r1 || c != c1) covered.add(key(r, c))
        }
        sb.append("<div class=\"tw\"><table class=\"grid\"><tr><th class=\"rh\"></th>")
        for (c in 0..lastCol) {
            val w = sheet.colWidths[c]
            if (w != null) sb.append("<th style=\"min-width:").append(w).append("px\">") else sb.append("<th>")
            sb.append(columnName(c)).append("</th>")
        }
        sb.append("</tr>")
        var prev = -1
        for ((r, cells) in sheet.rows) {
            // Lignes vides intermédiaires : une seule ligne compacte au lieu de milliers.
            val gap = r - prev - 1
            if (gap in 1..3) {
                for (g in prev + 1 until r) emptyRow(sb, g, lastCol, covered)
            } else if (gap > 3) {
                sb.append("<tr><th class=\"rh\">⋮</th><td colspan=\"").append(lastCol + 1).append("\"></td></tr>")
            }
            sb.append("<tr><th class=\"rh\">").append(r + 1).append("</th>")
            for (c in 0..lastCol) {
                val k = key(r, c)
                if (k in covered) continue
                val cell = cells[c]
                sb.append("<td")
                spans[k]?.let { (rs, cs) ->
                    if (rs > 1) sb.append(" rowspan=\"").append(rs).append('"')
                    if (cs > 1) sb.append(" colspan=\"").append(cs).append('"')
                }
                if (cell?.numeric == true) sb.append(" class=\"n\"")
                cell?.css?.let { sb.append(" style=\"").append(it).append('"') }
                sb.append('>')
                if (cell != null) {
                    if (cell.bold) sb.append("<b>")
                    appendEscaped(sb, cell.text)
                    if (cell.bold) sb.append("</b>")
                }
                sb.append("</td>")
            }
            sb.append("</tr>")
            prev = r
        }
        sb.append("</table></div>")
    }

    private fun emptyRow(sb: StringBuilder, r: Int, lastCol: Int, covered: Set<Long>) {
        sb.append("<tr><th class=\"rh\">").append(r + 1).append("</th>")
        for (c in 0..lastCol) if (key(r, c) !in covered) sb.append("<td></td>")
        sb.append("</tr>")
    }

    private fun key(r: Int, c: Int): Long = (r.toLong() shl 32) or c.toLong()

    fun columnName(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.insert(0, ('A' + rem))
            n = (n - 1) / 26
        }
        return sb.toString()
    }

    /** « B12 » → (11, 1). */
    fun parseRef(ref: String): Pair<Int, Int>? {
        var i = 0
        var col = 0
        while (i < ref.length && ref[i].isLetter()) {
            col = col * 26 + (ref[i].uppercaseChar() - 'A' + 1)
            i++
        }
        val row = ref.substring(i).filter { it.isDigit() }.toIntOrNull() ?: return null
        if (col == 0) return null
        return (row - 1) to (col - 1)
    }
}

/** Formats numériques des tableurs : détection des dates, rendu français. */
object NumberFormats {

    /** Identifiants de formats intégrés Excel qui sont des dates/heures. */
    fun isBuiltinDate(id: Int): Boolean = id in 14..22 || id in 27..36 || id in 45..47 || id in 50..58

    /** Code de format personnalisé contenant des jetons de date (hors texte entre guillemets / crochets de couleur). */
    fun isDateCode(code: String): Boolean {
        val stripped = code.replace(Regex("\"[^\"]*\""), "")
            .replace(Regex("\\[(?!h\\]|hh\\]|m\\]|mm\\]|s\\]|ss\\])[^\\]]*\\]"), "")
            .replace(Regex("\\\\."), "")
            .lowercase()
        if (stripped.contains("general")) return false
        return stripped.any { it == 'd' || it == 'y' || it == 'h' } ||
            (stripped.contains('m') && !stripped.contains('0') && !stripped.contains('#'))
    }

    fun isPercentCode(code: String): Boolean = code.replace(Regex("\"[^\"]*\""), "").contains('%')

    private val utc = TimeZone.getTimeZone("UTC")

    /** Numéro de série Excel (système 1900, ou 1904 si [date1904]) → date lisible. */
    fun formatDate(serial: Double, date1904: Boolean = false): String {
        if (serial.isNaN() || serial < 0 || serial > 2_958_465) return formatNumber(serial)
        // Origine 30/12/1899 : compense le faux 29/02/1900 d'Excel pour les dates après mars 1900.
        val days = if (date1904) serial + 1462 else serial
        val millis = Math.round((days - 25569.0) * 86_400_000.0)
        val hasDate = serial >= 1.0
        val hasTime = Math.abs(serial - Math.floor(serial)) > 1e-9
        val pattern = when {
            hasDate && hasTime -> "dd/MM/yyyy HH:mm"
            hasDate -> "dd/MM/yyyy"
            else -> "HH:mm:ss"
        }
        return SimpleDateFormat(pattern, Locale.FRANCE).apply { timeZone = utc }.format(Date(millis))
    }

    fun formatNumber(v: Double, percent: Boolean = false): String {
        if (v.isNaN()) return "#NOMBRE!"
        if (v.isInfinite()) return if (v > 0) "∞" else "-∞"
        val value = if (percent) v * 100 else v
        val bd = BigDecimal(value).round(java.math.MathContext(15)).stripTrailingZeros()
        var s = if (bd.scale() > 10) bd.setScale(10, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() else bd.toPlainString()
        if (s == "-0") s = "0"
        s = s.replace('.', ',')
        return if (percent) "$s %" else s
    }
}
