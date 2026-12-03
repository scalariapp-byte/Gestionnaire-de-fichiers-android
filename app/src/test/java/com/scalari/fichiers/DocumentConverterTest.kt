package com.scalari.fichiers

import com.scalari.fichiers.data.docs.DocumentConverter
import com.scalari.fichiers.data.docs.DocumentException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Conversion des documents en HTML (analyseur XML réel fourni par Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DocumentConverterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun zip(name: String, entries: Map<String, String>): File {
        val f = tmp.newFile(name)
        ZipOutputStream(f.outputStream()).use { z ->
            for ((path, content) in entries) {
                z.putNextEntry(ZipEntry(path))
                z.write(content.toByteArray())
                z.closeEntry()
            }
        }
        return f
    }

    private fun html(f: File): String = DocumentConverter.convert(f).use { doc ->
        String(doc.resource(doc.startPath)!!.bytes, Charsets.UTF_8)
    }

    private val w = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"

    @Test
    fun docx_paragraphes_gras_tableau_et_echappement() {
        val f = zip(
            "test.docx",
            mapOf(
                "word/document.xml" to """<?xml version="1.0"?><w:document xmlns:w="$w"><w:body>
                    <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Titre</w:t></w:r></w:p>
                    <w:p><w:r><w:rPr><w:b/></w:rPr><w:t>gras</w:t></w:r><w:r><w:t xml:space="preserve"> &amp; &lt;texte&gt;</w:t></w:r></w:p>
                    <w:tbl><w:tr><w:tc><w:p><w:r><w:t>A1</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                    </w:body></w:document>""",
                "word/styles.xml" to """<?xml version="1.0"?><w:styles xmlns:w="$w">
                    <w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/></w:style></w:styles>""",
                "word/_rels/document.xml.rels" to """<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""",
            ),
        )
        val out = html(f)
        assertTrue(out, out.contains("<h1>Titre</h1>"))
        assertTrue(out, out.contains("<b>gras</b> &amp; &lt;texte&gt;"))
        assertTrue(out, out.contains("<td><div class=\"p\">A1</div></td><td><div class=\"p\">B1</div></td>"))
    }

    @Test
    fun docx_paragraphes_vides_regroupes() {
        val empty = "<w:p/>".repeat(12)
        val f = zip(
            "vides.docx",
            mapOf(
                "word/document.xml" to """<?xml version="1.0"?><w:document xmlns:w="$w"><w:body>
                    <w:p><w:r><w:t>Titre</w:t></w:r></w:p>$empty<w:p><w:r><w:t>Suite</w:t></w:r></w:p>
                    </w:body></w:document>""",
            ),
        )
        val out = html(f)
        assertTrue(out, out.contains("<div class=\"p\">Titre</div><div class=\"p\"></div><div class=\"p\">Suite</div>"))
    }

    @Test
    fun docx_fragments_identiques_fusionnes_taille_normale_ignoree() {
        val r = "<w:r><w:rPr><w:b/><w:sz w:val=\"24\"/></w:rPr><w:t>%s</w:t></w:r>"
        val f = zip(
            "runs.docx",
            mapOf(
                "word/document.xml" to """<?xml version="1.0"?><w:document xmlns:w="$w"><w:body>
                    <w:p>${r.format("Acci")}${r.format("dent")}<w:r><w:rPr><w:sz w:val="40"/></w:rPr><w:t>Grand</w:t></w:r></w:p>
                    </w:body></w:document>""",
            ),
        )
        val out = html(f)
        assertTrue(out, out.contains("<b>Accident</b><span style=\"font-size:1.82em;\">Grand</span>"))
    }

    @Test
    fun xlsx_chaines_partagees_nombres_et_dates() {
        val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val f = zip(
            "test.xlsx",
            mapOf(
                "xl/workbook.xml" to """<?xml version="1.0"?><workbook xmlns="$main" xmlns:r="$rel"><sheets><sheet name="Budget" sheetId="1" r:id="rId1"/></sheets></workbook>""",
                "xl/_rels/workbook.xml.rels" to """<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Type="$rel/worksheet" Target="worksheets/sheet1.xml"/>
                    <Relationship Id="rId2" Type="$rel/sharedStrings" Target="sharedStrings.xml"/>
                    <Relationship Id="rId3" Type="$rel/styles" Target="styles.xml"/></Relationships>""",
                "xl/sharedStrings.xml" to """<?xml version="1.0"?><sst xmlns="$main"><si><t>Loyer</t></si></sst>""",
                "xl/styles.xml" to """<?xml version="1.0"?><styleSheet xmlns="$main"><cellXfs><xf numFmtId="0"/><xf numFmtId="14"/></cellXfs></styleSheet>""",
                "xl/worksheets/sheet1.xml" to """<?xml version="1.0"?><worksheet xmlns="$main"><sheetData>
                    <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1"><v>812.5</v></c><c r="C1" s="1"><v>46095</v></c></row>
                    </sheetData></worksheet>""",
            ),
        )
        val out = html(f)
        assertTrue(out, out.contains("Budget"))
        assertTrue(out, out.contains("<td>Loyer</td>"))
        assertTrue(out, out.contains("<td class=\"n\">812,5</td>"))
        assertTrue(out, out.contains("<td class=\"n\">14/03/2026</td>"))
    }

    @Test
    fun rtf_mise_en_forme_et_unicode() {
        val f = tmp.newFile("test.rtf")
        f.writeText("{\\rtf1\\ansi\\ansicpg1252{\\fonttbl{\\f0 Arial;}}\\pard\\b Gras\\b0  \\u8364? et caf\\'e9\\par}", Charsets.ISO_8859_1)
        val out = html(f)
        assertTrue(out, out.contains("<b>Gras</b>"))
        assertTrue(out, out.contains("€ et café"))
        assertFalse(out, out.contains("Arial"))
    }

    @Test
    fun html_deguise_en_doc_sans_script() {
        val f = tmp.newFile("export.doc")
        f.writeText("<html><body><p>Bonjour</p><script>alert(1)</script></body></html>")
        val out = html(f)
        assertTrue(out.contains("Bonjour"))
        assertFalse(out.contains("<script"))
    }

    @Test
    fun cadre_vide_detecte_mais_pas_une_illustration() {
        val w = 100
        val h = 60
        val white = -1
        val gray = 0xFF999999.toInt()
        // Cadre gris sur fond blanc (fond décoratif) : vide.
        val frame = IntArray(w * h) { i -> val x = i % w; val y = i / w; if (x < 2 || y < 2 || x > w - 3 || y > h - 3) gray else white }
        assertTrue(com.scalari.fichiers.data.docs.ImageInspector.isBlankPixels(frame, w, h))
        // Même cadre avec des lignes de texte au centre : pas vide.
        val text = frame.copyOf().also { px -> for (y in 20 until 40 step 4) for (x in 15 until 85) px[y * w + x] = 0xFF000000.toInt() }
        assertFalse(com.scalari.fichiers.data.docs.ImageInspector.isBlankPixels(text, w, h))
    }

    @Test
    fun docx_styles_couleur_retrait_fond_et_tableau_sans_bordure() {
        val f = zip(
            "styles.docx",
            mapOf(
                "word/document.xml" to """<?xml version="1.0"?><w:document xmlns:w="$w"><w:body>
                    <w:p><w:pPr><w:pStyle w:val="Note"/></w:pPr><w:r><w:t>Remarque</w:t></w:r></w:p>
                    <w:p><w:pPr><w:ind w:left="720"/><w:shd w:val="clear" w:fill="D9D9D9"/></w:pPr><w:r><w:t>Retrait</w:t></w:r></w:p>
                    <w:tbl><w:tr><w:tc><w:tcPr><w:shd w:fill="FFFF00"/></w:tcPr><w:p><w:r><w:t>X</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                    </w:body></w:document>""",
                "word/styles.xml" to """<?xml version="1.0"?><w:styles xmlns:w="$w">
                    <w:style w:type="paragraph" w:styleId="Base"><w:name w:val="Base"/><w:rPr><w:i/><w:color w:val="1F4E79"/></w:rPr></w:style>
                    <w:style w:type="paragraph" w:styleId="Note"><w:name w:val="Note"/><w:basedOn w:val="Base"/><w:rPr><w:b/></w:rPr></w:style></w:styles>""",
                "word/_rels/document.xml.rels" to """<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""",
            ),
        )
        val out = html(f)
        // Style hérité (basedOn) : couleur sur le paragraphe, gras + italique sur le texte.
        assertTrue(out, out.contains("<div class=\"p\" style=\"color:#1F4E79;\"><b><i>Remarque</i></b></div>"))
        assertTrue(out, out.contains("background:#D9D9D9;padding:2px 4px;margin-left:48px;"))
        // Tableau sans style ni bordures déclarées : sans bordure, comme dans Word.
        assertTrue(out, out.contains("<table class=\"nb\"><tr><td style=\"background:#FFFF00;\">"))
    }

    @Test
    fun recherche_dans_le_contenu_docx_texte_et_accents() {
        val cs = com.scalari.fichiers.data.docs.ContentSearch
        val docx = zip(
            "lettre.docx",
            mapOf(
                "word/document.xml" to """<?xml version="1.0"?><w:document xmlns:w="$w"><w:body>
                    <w:p><w:r><w:t>Déclaration d'acci</w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t>dent</w:t></w:r></w:p>
                    <w:p><w:r><w:t>du travail</w:t></w:r></w:p></w:body></w:document>""",
            ),
        )
        assertTrue(cs.contains(docx, cs.normalize("declaration d'ACCIDENT")))
        // Deux paragraphes : séparés par un espace, pas collés.
        assertTrue(cs.contains(docx, cs.normalize("accident du travail")))
        assertFalse(cs.contains(docx, cs.normalize("accidentdu")))
        val txt = tmp.newFile("notes.txt").apply { writeText("Rendez-vous au Café   de la Gare") }
        assertTrue(cs.contains(txt, cs.normalize("cafe de la gare")))
        assertFalse(cs.contains(txt, cs.normalize("mairie")))
    }

    @Test(expected = DocumentException::class)
    fun fichier_endommage_signale() {
        val f = tmp.newFile("casse.docx")
        f.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1, 2, 3))
        DocumentConverter.convert(f)
    }
}
