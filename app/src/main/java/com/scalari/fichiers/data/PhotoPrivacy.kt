package com.scalari.fichiers.data

import android.content.Context
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.util.Locale

/**
 * Position GPS enregistrée dans les photos (EXIF) : détection, effacement,
 * et copies « sans position » pour le partage (l'original n'est pas modifié).
 */
object PhotoPrivacy {

    /** Formats dont Android sait réécrire les métadonnées. */
    private val writable = setOf("jpg", "jpeg", "png", "webp")

    private val gpsTags = listOf(
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_AREA_INFORMATION,
        ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF,
        ExifInterface.TAG_GPS_TRACK, ExifInterface.TAG_GPS_TRACK_REF,
        ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        ExifInterface.TAG_GPS_DEST_LATITUDE, ExifInterface.TAG_GPS_DEST_LATITUDE_REF,
        ExifInterface.TAG_GPS_DEST_LONGITUDE, ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
        ExifInterface.TAG_GPS_DEST_BEARING, ExifInterface.TAG_GPS_DEST_BEARING_REF,
        ExifInterface.TAG_GPS_DEST_DISTANCE, ExifInterface.TAG_GPS_DEST_DISTANCE_REF,
        ExifInterface.TAG_GPS_SATELLITES, ExifInterface.TAG_GPS_STATUS, ExifInterface.TAG_GPS_MEASURE_MODE,
        ExifInterface.TAG_GPS_DOP, ExifInterface.TAG_GPS_MAP_DATUM, ExifInterface.TAG_GPS_DIFFERENTIAL,
        ExifInterface.TAG_GPS_H_POSITIONING_ERROR, ExifInterface.TAG_GPS_VERSION_ID,
    )

    fun canEdit(file: File): Boolean = file.isFile && file.extension.lowercase(Locale.ROOT) in writable

    /** Coordonnées (latitude, longitude) si la photo en contient. */
    fun location(file: File): DoubleArray? = runCatching {
        if (!file.isFile) return null
        ExifInterface(file).latLong
    }.getOrNull()

    fun hasLocation(file: File): Boolean = canEdit(file) && location(file) != null

    /** Efface la position de [file] (sur place). Vrai si la photo n'a plus de position. */
    fun stripLocation(file: File): Boolean = runCatching {
        val exif = ExifInterface(file)
        for (tag in gpsTags) exif.setAttribute(tag, null)
        exif.saveAttributes()
        ExifInterface(file).latLong == null
    }.getOrDefault(false)

    /**
     * Fichiers à partager : les photos avec position sont remplacées par une copie sans position,
     * dans le cache de l'appli (nettoyé au partage suivant). En cas d'échec, l'original est gardé.
     */
    fun forSharing(context: Context, files: List<File>): List<File> {
        if (files.none { hasLocation(it) }) return files
        val dir = File(context.cacheDir, "partage").apply { mkdirs() }
        val dayAgo = System.currentTimeMillis() - 24 * 3600_000L
        dir.listFiles()?.forEach { old -> if (old.lastModified() < dayAgo) old.deleteRecursively() }
        val batch = File(dir, System.currentTimeMillis().toString()).apply { mkdirs() }
        return files.map { f ->
            if (!hasLocation(f)) return@map f
            runCatching {
                val copy = File(batch, f.name)
                f.copyTo(copy, overwrite = true)
                if (stripLocation(copy)) copy else f
            }.getOrDefault(f)
        }
    }
}
