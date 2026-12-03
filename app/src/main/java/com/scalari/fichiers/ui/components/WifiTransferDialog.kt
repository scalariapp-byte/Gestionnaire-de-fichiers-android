package com.scalari.fichiers.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Environment
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.scalari.fichiers.data.OperationManager
import com.scalari.fichiers.data.WifiTransfer
import java.io.File

/**
 * Transfert Wi-Fi par QR code : l'autre téléphone (ou un PC) scanne le code, ou tape l'adresse,
 * puis télécharge les fichiers choisis ou en envoie ici. Fonctionne tant que la fenêtre est ouverte.
 */
@Composable
fun WifiTransferDialog(files: List<File>, onDismiss: () -> Unit) {
    val receiveDir = remember {
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Reçus")
    }
    val events = remember { mutableStateListOf<String>() }
    var url by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val view = LocalView.current

    DisposableEffect(Unit) {
        val transfer = WifiTransfer(files, receiveDir) { msg ->
            view.post {
                events.add(0, msg)
                if (msg.startsWith("Reçu")) OperationManager.notifyChanged()
            }
        }
        Thread {
            val started = runCatching { transfer.start() }.getOrNull()
            view.post {
                url = started
                failed = started == null
            }
        }.start()
        // Écran allumé pendant le transfert : sinon le Wi-Fi peut se mettre en veille.
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            transfer.stop()
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(0.92f)) {
            Column(
                Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Transfert Wi-Fi", style = MaterialTheme.typography.titleLarge)
                val link = url
                if (link == null) {
                    Text(
                        if (failed) "Aucun réseau Wi-Fi. Connectez les deux téléphones au même Wi-Fi (ou activez le partage de connexion sur l'un d'eux), puis réessayez."
                        else "Démarrage…",
                        textAlign = TextAlign.Center,
                    )
                } else {
                    val qr = remember(link) { qrBitmap(link, 560) }
                    Image(
                        qr.asImageBitmap(), contentDescription = "QR code du transfert",
                        modifier = Modifier.size(220.dp).background(Color.White),
                    )
                    Text(
                        "Sur l'autre téléphone, connecté au même Wi-Fi : scannez ce code avec l'appareil photo, ou ouvrez l'adresse dans le navigateur.",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    SelectionContainer { Text(link, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    Text(
                        (if (files.isEmpty()) "" else "${files.size} élément${if (files.size > 1) "s" else ""} à télécharger · ") +
                            "fichiers reçus dans Téléchargements/Reçus",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (events.isNotEmpty()) {
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 140.dp)) {
                            items(events) { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                TextButton(onClick = onDismiss) { Text("Arrêter le transfert") }
            }
        }
    }
}

private fun qrBitmap(text: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(
        text, BarcodeFormat.QR_CODE, size, size,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 1),
    )
    val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) AndroidColor.BLACK else AndroidColor.WHITE }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
