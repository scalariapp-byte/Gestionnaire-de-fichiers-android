package com.scalari.fichiers.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Contrôle d'un APK avant installation : signature comparée à l'appli déjà installée,
 * permissions sensibles, version plus ancienne. Aucun envoi réseau.
 */
object ApkInspector {

    class Report(
        val label: String,
        val packageName: String,
        val version: String,
        /** Problèmes graves (affichés en rouge). */
        val alerts: List<String>,
        /** Points d'attention. */
        val warnings: List<String>,
    )

    private val sensitive = linkedMapOf(
        "android.permission.BIND_ACCESSIBILITY_SERVICE" to "lire l'écran et agir à votre place (accessibilité)",
        "android.permission.BIND_DEVICE_ADMIN" to "administrer l'appareil",
        "android.permission.READ_SMS" to "lire vos SMS",
        "android.permission.RECEIVE_SMS" to "recevoir vos SMS (codes de validation)",
        "android.permission.SEND_SMS" to "envoyer des SMS",
        "android.permission.READ_CALL_LOG" to "lire le journal d'appels",
        "android.permission.SYSTEM_ALERT_WINDOW" to "s'afficher par-dessus les autres applis",
        "android.permission.REQUEST_INSTALL_PACKAGES" to "installer d'autres applis",
        "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" to "lire toutes vos notifications",
        "android.permission.READ_CONTACTS" to "lire vos contacts",
        "android.permission.ACCESS_BACKGROUND_LOCATION" to "suivre votre position en arrière-plan",
        "android.permission.RECORD_AUDIO" to "utiliser le micro",
        "android.permission.CAMERA" to "utiliser l'appareil photo",
        "android.permission.QUERY_ALL_PACKAGES" to "voir toutes vos applis",
    )

    @Suppress("DEPRECATION")
    fun inspect(context: Context, apk: File): Report? {
        val pm = context.packageManager
        val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or
            (if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)
        val info = runCatching { pm.getPackageArchiveInfo(apk.path, flags) }.getOrNull() ?: return null
        info.applicationInfo?.let { it.sourceDir = apk.path; it.publicSourceDir = apk.path }
        val label = runCatching { info.applicationInfo?.loadLabel(pm)?.toString() }.getOrNull() ?: info.packageName
        val alerts = ArrayList<String>()
        val warnings = ArrayList<String>()

        val apkCerts = certs(info)
        val installed = runCatching { pm.getPackageInfo(info.packageName, flags) }.getOrNull()
        if (installed != null) {
            val instCerts = certs(installed)
            if (apkCerts.isNotEmpty() && instCerts.isNotEmpty() && apkCerts.intersect(instCerts).isEmpty()) {
                alerts += "Signature différente de l'appli « $label » installée : cet APK ne vient pas du même éditeur (version modifiée possible)."
            }
            val v1 = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            val v2 = if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode else installed.versionCode.toLong()
            if (v1 < v2) warnings += "Version plus ancienne que celle installée."
        }
        if (apkCerts.isEmpty()) alerts += "APK non signé ou signature illisible."
        val perms = info.requestedPermissions.orEmpty().toSet() +
            info.services.orEmpty().mapNotNull { it.permission }
        val found = sensitive.filterKeys { it in perms }.values
        if (found.isNotEmpty()) warnings += "Demande à : " + found.joinToString(", ") + "."
        val dangerous = listOf("BIND_ACCESSIBILITY_SERVICE", "READ_SMS", "RECEIVE_SMS", "BIND_DEVICE_ADMIN")
            .count { p -> perms.any { it.endsWith(p) } }
        if (dangerous >= 2 && installed == null) {
            alerts += "Combinaison typique des applis malveillantes (SMS, accessibilité ou administration) : n'installez que si vous connaissez la source."
        }
        return Report(label, info.packageName, info.versionName ?: "?", alerts, warnings)
    }

    @Suppress("DEPRECATION")
    private fun certs(info: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else info.signatures
        return sigs.orEmpty().filterNotNull().map { s ->
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }
}
