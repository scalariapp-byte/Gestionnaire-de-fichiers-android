package com.scalari.fichiers

import com.scalari.fichiers.data.WifiTransfer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

/** Mini-serveur du transfert Wi-Fi : page, téléchargement, envoi multipart. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WifiTransferTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun page_telechargement_et_envoi() {
        val shared = tmp.newFile("photo été.txt").apply { writeText("contenu partagé") }
        val inbox = tmp.newFolder("Reçus")
        val t = WifiTransfer(listOf(shared), inbox) {}
        val base = t.start(InetAddress.getLoopbackAddress())!!
        try {
            val page = URL(base).readText()
            assertTrue(page, page.contains("photo été.txt"))
            assertEquals("contenu partagé", URL(base + "f/0").readText())

            // Mauvais jeton : refusé.
            val wrong = URL(base.replace(t.token, "x".repeat(16))).openConnection() as HttpURLConnection
            assertEquals(404, wrong.responseCode)

            // Envoi : le contenu contient des motifs proches du séparateur.
            val boundary = "----limite42"
            val payload = ByteArray(70_000) { (it % 251).toByte() } + "\r\n--limite4\r\n------limite4".toByteArray()
            val body = java.io.ByteArrayOutputStream().apply {
                write("--$boundary\r\nContent-Disposition: form-data; name=\"f\"; filename=\"reçu.bin\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
                write(payload)
                write("\r\n--$boundary\r\nContent-Disposition: form-data; name=\"f\"; filename=\"\"\r\n\r\n\r\n--$boundary--\r\n".toByteArray())
            }.toByteArray()
            val up = (URL(base + "up").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                outputStream.use { it.write(body) }
            }
            assertEquals(200, up.responseCode)
            val received = File(inbox, "reçu.bin")
            assertTrue(received.exists())
            assertArrayEquals(payload, received.readBytes())
            assertEquals(1, inbox.listFiles()!!.size)
        } finally {
            t.stop()
        }
    }
}
