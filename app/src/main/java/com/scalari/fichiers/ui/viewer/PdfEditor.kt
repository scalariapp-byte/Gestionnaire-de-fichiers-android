package com.scalari.fichiers.ui.viewer

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.util.Matrix
import java.io.File

/** PDF chiffré : un mot de passe est nécessaire pour l'ouvrir. */
class PdfPasswordRequired : Exception("PDF protégé par mot de passe")

// ------------------------------------------------------------------ Annotations (modèle)

enum class PdfTool(val label: String) { PEN("Stylo"), HIGHLIGHT("Surligneur"), TEXT("Texte") }

/**
 * Coordonnées normalisées (0..1) dans la page TELLE QU'AFFICHÉE (rotation comprise) :
 * indépendantes du zoom et de la résolution de rendu.
 */
sealed interface PdfMark {
    val page: Int

    class Stroke(
        override val page: Int,
        val highlight: Boolean,
        val color: Long,
        /** Épaisseur rapportée à la largeur affichée de la page. */
        val width: Float,
    ) : PdfMark {
        val points = mutableStateListOf<Offset>()
    }

    class Text(
        override val page: Int,
        /** Coin haut-gauche du texte. */
        val at: Offset,
        val text: String,
        val color: Long,
        /** Taille rapportée à la largeur affichée de la page. */
        val size: Float,
    ) : PdfMark
}

/** État de l'édition en cours (outil, couleur, marques non enregistrées). */
class PdfAnnotations {
    val tool = mutableStateOf(PdfTool.PEN)
    val color = mutableStateOf(0xFF1D4ED8)
    val marks = mutableStateListOf<PdfMark>()
    val dirty get() = marks.isNotEmpty()

    companion object {
        val penColors = listOf(0xFF111827, 0xFF1D4ED8, 0xFFDC2626, 0xFF15803D)
        const val HIGHLIGHT_COLOR = 0xFFFDE047
        const val PEN_WIDTH = 0.004f
        const val HIGHLIGHT_WIDTH = 0.022f
        const val TEXT_SIZE = 0.028f
    }
}

// ------------------------------------------------------------------ Formulaires (modèle)

sealed interface FormField {
    val name: String
    val label: String

    data class TextValue(override val name: String, override val label: String, val value: String, val multiline: Boolean) : FormField
    data class Check(override val name: String, override val label: String, val checked: Boolean) : FormField
    data class Choice(override val name: String, override val label: String, val value: String, val options: List<String>) : FormField
}

// ------------------------------------------------------------------ Opérations PdfBox

object PdfEditor {

    @Volatile
    private var ready = false

    private fun init(context: Context) {
        if (!ready) synchronized(this) {
            if (!ready) {
                PDFBoxResourceLoader.init(context.applicationContext)
                ready = true
            }
        }
    }

    private fun load(context: Context, file: File, password: String?): PDDocument {
        init(context)
        return try {
            PDDocument.load(file, password ?: "")
        } catch (e: InvalidPasswordException) {
            throw PdfPasswordRequired()
        }
    }

    fun isEncrypted(context: Context, file: File, password: String?): Boolean =
        load(context, file, password).use { it.isEncrypted }

    /** Copie déchiffrée temporaire (pour l'affichage), dans le cache de l'appli. */
    fun decrypt(context: Context, file: File, password: String): File {
        val out = File(File(context.cacheDir, "pdf").apply { mkdirs() }, "${System.nanoTime()}.pdf")
        load(context, file, password).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            doc.save(out)
        }
        return out
    }

    /** Écrit les annotations dans [target] (peut être le fichier d'origine : écriture atomique). */
    fun saveAnnotations(context: Context, source: File, password: String?, marks: List<PdfMark>, target: File) {
        load(context, source, password).use { doc ->
            if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
            for ((index, pageMarks) in marks.groupBy { it.page }) {
                if (index !in 0 until doc.numberOfPages) continue
                val page = doc.getPage(index)
                val box = page.cropBox
                val rot = ((page.rotation % 360) + 360) % 360
                val shownWidth = if (rot == 90 || rot == 270) box.height else box.width
                fun map(p: Offset): Pair<Float, Float> {
                    val u = p.x.coerceIn(0f, 1f)
                    val v = p.y.coerceIn(0f, 1f)
                    val (fx, fy) = when (rot) {
                        90 -> v to u
                        180 -> (1 - u) to v
                        270 -> (1 - v) to (1 - u)
                        else -> u to (1 - v)
                    }
                    return (box.lowerLeftX + fx * box.width) to (box.lowerLeftY + fy * box.height)
                }
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    for (m in pageMarks) when (m) {
                        is PdfMark.Stroke -> {
                            if (m.points.isEmpty()) continue
                            cs.saveGraphicsState()
                            if (m.highlight) {
                                cs.setGraphicsStateParameters(PDExtendedGraphicsState().apply { strokingAlphaConstant = 0.38f })
                            }
                            cs.setStrokingColor(r(m.color), g(m.color), b(m.color))
                            cs.setLineWidth(m.width * shownWidth)
                            cs.setLineCapStyle(1)
                            cs.setLineJoinStyle(1)
                            val first = map(m.points.first())
                            cs.moveTo(first.first, first.second)
                            if (m.points.size == 1) cs.lineTo(first.first + 0.1f, first.second)
                            for (p in m.points.drop(1)) map(p).let { cs.lineTo(it.first, it.second) }
                            cs.stroke()
                            cs.restoreGraphicsState()
                        }
                        is PdfMark.Text -> {
                            val font = PDType1Font.HELVETICA
                            val size = m.size * shownWidth
                            val text = winAnsi(font, m.text)
                            if (text.isBlank()) continue
                            // Ligne de base : sous le coin haut-gauche choisi, d'une hauteur de police.
                            val base = map(Offset(m.at.x, m.at.y + m.size * shownWidthRatio(rot, box.width, box.height)))
                            cs.beginText()
                            cs.setNonStrokingColor(r(m.color), g(m.color), b(m.color))
                            cs.setFont(font, size)
                            cs.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(rot.toDouble()), base.first, base.second))
                            cs.showText(text)
                            cs.endText()
                        }
                    }
                }
            }
            saveAtomically(doc, target)
        }
    }

    /** Hauteur affichée exprimée en largeurs affichées (pour convertir une taille relative à la largeur). */
    private fun shownWidthRatio(rot: Int, w: Float, h: Float): Float {
        val shownW = if (rot == 90 || rot == 270) h else w
        val shownH = if (rot == 90 || rot == 270) w else h
        return shownW / shownH
    }

    private fun saveAtomically(doc: PDDocument, target: File) {
        val tmp = File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
        try {
            doc.save(tmp)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    /** Helvetica ne connaît que l'alphabet Windows-1252 : les autres caractères sont remplacés. */
    private fun winAnsi(font: PDType1Font, s: String): String = buildString {
        for (c in s.replace('\n', ' ').replace('\t', ' ')) {
            append(if (runCatching { font.encode(c.toString()) }.isSuccess) c else '?')
        }
    }

    private fun r(c: Long) = ((c shr 16) and 0xFF) / 255f
    private fun g(c: Long) = ((c shr 8) and 0xFF) / 255f
    private fun b(c: Long) = (c and 0xFF) / 255f

    // -------------------------------------------------------------- Formulaires

    fun readForm(context: Context, file: File, password: String?): List<FormField> =
        load(context, file, password).use { doc ->
            val form = doc.documentCatalog.acroForm ?: return emptyList()
            form.fieldTree.mapNotNull { f ->
                val name = f.fullyQualifiedName ?: return@mapNotNull null
                val label = f.alternateFieldName?.takeIf { it.isNotBlank() } ?: f.partialName ?: name
                if (f.isReadOnly) return@mapNotNull null
                when (f) {
                    is PDTextField -> FormField.TextValue(name, label, f.value.orEmpty(), f.isMultiline)
                    is PDCheckBox -> FormField.Check(name, label, f.isChecked)
                    is PDRadioButton -> FormField.Choice(name, label, f.value.orEmpty(), f.onValues.toList())
                    is PDChoice -> FormField.Choice(name, label, f.value.firstOrNull().orEmpty(), f.options)
                    else -> null
                }
            }.toList()
        }

    fun saveForm(context: Context, source: File, password: String?, values: List<FormField>, target: File) {
        load(context, source, password).use { doc ->
            if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
            val form = doc.documentCatalog.acroForm ?: return
            for (v in values) {
                val f = form.getField(v.name) ?: continue
                runCatching {
                    when {
                        v is FormField.TextValue && f is PDTextField -> f.value = v.value
                        v is FormField.Check && f is PDCheckBox -> if (v.checked) f.check() else f.unCheck()
                        v is FormField.Choice && f is PDRadioButton -> if (v.value.isNotEmpty()) f.value = v.value
                        v is FormField.Choice && f is PDChoice -> if (v.value.isNotEmpty()) f.setValue(v.value)
                    }
                }
            }
            saveAtomically(doc, target)
        }
    }
}
