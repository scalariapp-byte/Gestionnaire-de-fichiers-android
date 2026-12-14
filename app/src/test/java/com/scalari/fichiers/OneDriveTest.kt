package com.scalari.fichiers

import com.scalari.fichiers.data.OneDrive
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** Lecture des réponses « delta » de Microsoft Graph : photos gardées, le reste ignoré. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OneDriveTest {

    @Test
    fun delta_garde_les_images_et_applique_les_suppressions() {
        val known = linkedMapOf<String, OneDrive.Photo>()
        OneDrive.applyDelta(JSONArray("""
            [
              {"id":"root","name":"root","folder":{"childCount":3}},
              {"id":"a","name":"IMG_1.jpg","size":1200,"file":{"mimeType":"image/jpeg"},
               "image":{"width":4000,"height":3000},
               "photo":{"takenDateTime":"2024-07-14T10:00:00Z"},
               "createdDateTime":"2025-01-01T00:00:00Z"},
              {"id":"b","name":"IMG_2.heic","size":900,"file":{"mimeType":"application/octet-stream"},"photo":{},
               "fileSystemInfo":{"createdDateTime":"2023-03-02T08:30:00Z"}},
              {"id":"c","name":"notes.txt","size":5,"file":{"mimeType":"text/plain"}}
            ]
        """), known)
        assertEquals(setOf("a", "b"), known.keys)
        val a = known.getValue("a")
        assertEquals(Instant.parse("2024-07-14T10:00:00Z").toEpochMilli(), a.date)
        assertEquals(4000, a.width)
        assertEquals(Instant.parse("2023-03-02T08:30:00Z").toEpochMilli(), known.getValue("b").date)

        // Changements suivants : suppression de « a », « b » devient un fichier non image.
        OneDrive.applyDelta(JSONArray("""
            [
              {"id":"a","deleted":{"state":"deleted"}},
              {"id":"b","name":"doc.pdf","file":{"mimeType":"application/pdf"}}
            ]
        """), known)
        assertTrue(known.isEmpty())
    }

    @Test
    fun dossier_sans_facette_fichier_ignore() {
        assertNull(OneDrive.parsePhoto(org.json.JSONObject("""{"id":"x","name":"Photos","folder":{}}""")))
    }

    @Test
    fun identifiant_application() {
        assertTrue(OneDrive.isValidClientId("3fa85f64-5717-4562-b3fc-2c963f66afa6"))
        assertFalse(OneDrive.isValidClientId("pas-un-identifiant"))
    }
}
