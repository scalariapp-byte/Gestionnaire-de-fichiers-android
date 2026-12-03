package com.scalari.fichiers.ui.viewer

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.webkit.WebView
import com.scalari.fichiers.data.docs.ContentSearch
import java.io.File
import java.util.zip.ZipFile

/** Impression (et « Enregistrer en PDF » du système) et statistiques d'un document. */
object DocPrint {

    fun print(context: Context, file: File, webView: WebView?) {
        val pm = context.getSystemService(PrintManager::class.java) ?: return
        val name = file.nameWithoutExtension
        val adapter = webView?.createPrintDocumentAdapter(name) ?: PdfFileAdapter(file)
        runCatching { pm.print(name, adapter, PrintAttributes.Builder().build()) }
    }

    /** Envoie le PDF tel quel au service d'impression. */
    private class PdfFileAdapter(private val file: File) : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, cb: LayoutResultCallback, extras: Bundle?) {
            if (cancel.isCanceled) return cb.onLayoutCancelled()
            cb.onLayoutFinished(PrintDocumentInfo.Builder(file.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
        }

        override fun onWrite(pages: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal, cb: WriteResultCallback) {
            runCatching {
                file.inputStream().use { i -> ParcelFileDescriptor.AutoCloseOutputStream(dest).use { o -> i.copyTo(o) } }
            }.onSuccess { cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) }
                .onFailure { cb.onWriteFailed(it.message) }
        }
    }

    fun stats(file: File, state: DocState): String {
        val lines = ArrayList<String>()
        when (state) {
            is DocState.Html -> {
                val html = state.doc.resource(state.doc.startPath)?.bytes?.let { String(it, Charsets.UTF_8) }.orEmpty()
                val body = html.substringAfter("<body", html)
                val text = ContentSearch.xmlToText(body).replace(Regex("\\s+"), " ").trim()
                val words = if (text.isEmpty()) 0 else text.split(' ').count { w -> w.any { it.isLetterOrDigit() } }
                lines += "Mots : %,d".format(words).replace(',', ' ')
                lines += "Caractères : %,d".format(text.length).replace(',', ' ')
                docPages(file)?.let { lines += "Pages (selon Word) : $it" }
                lines += "Temps de lecture : ~${(words / 230).coerceAtLeast(1)} min"
            }
            is DocState.Pdf -> lines += "Pages : ${state.pdf.pageCount}"
            else -> Unit
        }
        lines += "Taille : ${com.scalari.fichiers.data.formatSize(file.length())}"
        return lines.joinToString("\n")
    }

    /** Nombre de pages enregistré par Word (docProps/app.xml), s'il existe. */
    private fun docPages(file: File): Int? = runCatching {
        ZipFile(file).use { z ->
            val e = z.getEntry("docProps/app.xml") ?: return null
            val xml = z.getInputStream(e).use { String(it.readBytes()) }
            Regex("<Pages>(\\d+)</Pages>").find(xml)?.groupValues?.get(1)?.toInt()
        }
    }.getOrNull()
}
