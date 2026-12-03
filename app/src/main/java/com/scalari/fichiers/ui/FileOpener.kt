package com.scalari.fichiers.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.scalari.fichiers.data.mimeTypeOf
import java.io.File

object FileOpener {

    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    /** Ouvre le fichier dans une application externe. Retourne false si aucune ne convient. */
    fun openExternal(context: Context, file: File, forceChooser: Boolean = false, mime: String = mimeTypeOf(file)): Boolean {
        val uri = runCatching { uriFor(context, file) }.getOrElse { return false }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        return try {
            context.startActivity(
                if (forceChooser || mime == "*/*") Intent.createChooser(intent, "Ouvrir avec")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                else intent
            )
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    fun share(context: Context, files: List<File>) {
        val wanted = files.filter { it.isFile }
        val stripGps = com.scalari.fichiers.FileManagerApp.instance.settingsState.value.shareWithoutLocation
        val shareable = if (stripGps) com.scalari.fichiers.data.PhotoPrivacy.forSharing(context, wanted) else wanted
        if (shareable.isEmpty()) return
        val uris = shareable.mapNotNull { runCatching { uriFor(context, it) }.getOrNull() }
        if (uris.isEmpty()) return
        val mimes = shareable.map { mimeTypeOf(it) }.distinct()
        val mime = when {
            mimes.size == 1 -> mimes.first()
            mimes.all { it.substringBefore('/') == mimes.first().substringBefore('/') } -> mimes.first().substringBefore('/') + "/*"
            else -> "*/*"
        }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.type = mime
        intent.clipData = ClipData.newRawUri(null, uris.first()).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(Intent.createChooser(intent, "Partager")) }
    }

    private fun sendIntent(context: Context, files: List<File>): Intent? {
        val uris = files.filter { it.isFile }.mapNotNull { runCatching { uriFor(context, it) }.getOrNull() }
        if (uris.isEmpty()) return null
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        intent.type = if (files.size == 1) mimeTypeOf(files.first()) else "*/*"
        intent.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Envoi direct par Bluetooth (sans passer par la liste de partage). Faux si indisponible. */
    fun sendBluetooth(context: Context, files: List<File>): Boolean {
        val intent = sendIntent(context, files) ?: return false
        val bt = context.packageManager.queryIntentActivities(intent, 0)
            .firstOrNull { it.activityInfo.packageName.contains("bluetooth", ignoreCase = true) } ?: return false
        intent.setClassName(bt.activityInfo.packageName, bt.activityInfo.name)
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    /** Pièces jointes d'un e-mail : seules les applis de messagerie sont proposées. */
    fun sendEmail(context: Context, files: List<File>): Boolean {
        val intent = sendIntent(context, files) ?: return false
        intent.selector = Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:"))
        return runCatching { context.startActivity(Intent.createChooser(intent, "Envoyer par e-mail").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    /**
     * Prépare les pièces jointes : dossiers et envois de plus de 20 Mo sont regroupés en un ZIP
     * (dans le cache). Renvoie les fichiers à joindre et leur taille totale.
     */
    fun prepareEmail(context: Context, files: List<File>): Pair<List<File>, Long> {
        val total = files.sumOf { com.scalari.fichiers.data.FileOps.sizeOf(it) }
        if (files.none { it.isDirectory } && total <= 20L * 1024 * 1024) return files to total
        val dir = File(context.cacheDir, "email").apply { deleteRecursively(); mkdirs() }
        val zip = File(dir, (files.singleOrNull()?.nameWithoutExtension ?: "fichiers") + ".zip")
        java.util.zip.ZipOutputStream(zip.outputStream().buffered()).use { z ->
            z.setLevel(java.util.zip.Deflater.BEST_COMPRESSION)
            for (root in files) for (f in root.walkTopDown().filter { it.isFile }) {
                val rel = root.parentFile?.let { f.relativeTo(it).path } ?: f.name
                z.putNextEntry(java.util.zip.ZipEntry(rel))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
        return listOf(zip) to zip.length()
    }
}
