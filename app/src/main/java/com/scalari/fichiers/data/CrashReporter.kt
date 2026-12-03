package com.scalari.fichiers.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.scalari.fichiers.BuildConfig
import java.io.File

/**
 * Plantages : la trace est enregistrée sur l'appareil ; au lancement suivant, l'appli propose
 * de l'envoyer (page « nouveau ticket » GitHub pré-remplie, rien n'est envoyé sans votre accord).
 */
object CrashReporter {
    private const val FILE = "dernier-plantage.txt"
    private const val ISSUES = "https://github.com/scalariapp-byte/Gestionnaire-de-fichiers-android/issues/new"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val trace = android.util.Log.getStackTraceString(e)
                File(app.filesDir, FILE).writeText(
                    "Version : ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                        "Appareil : ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                        "Fil : ${thread.name}\n\n$trace"
                )
            }
            previous?.uncaughtException(thread, e)
        }
    }

    fun pending(context: Context): String? = File(context.filesDir, FILE).takeIf { it.exists() }?.readText()

    fun clear(context: Context) { File(context.filesDir, FILE).delete() }

    fun send(context: Context, report: String) {
        val title = "Plantage : " + report.lineSequence().firstOrNull { it.contains("Exception") || it.contains("Error") }.orEmpty().take(90)
        val body = "Décrivez ce que vous faisiez :\n\n\n```\n${report.take(5500)}\n```"
        val url = "$ISSUES?title=${Uri.encode(title)}&body=${Uri.encode(body)}"
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        clear(context)
    }
}
