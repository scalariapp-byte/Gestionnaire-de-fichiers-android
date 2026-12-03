package com.scalari.fichiers.data.docs

/**
 * Lecteur minimal du conteneur OLE2 / Compound File Binary (formats Office 97-2003 : .doc, .xls, .ppt).
 * Lecture seule, fichier entièrement en mémoire.
 */
class Cfb(private val data: ByteArray) {

    private class Entry(val name: String, val type: Int, val start: Int, val size: Long)

    private val sectorSize: Int
    private val miniSectorSize: Int
    private val miniCutoff: Long
    private val fat: IntArray
    private val miniFat: IntArray
    private val entries: List<Entry>
    private val miniStream: ByteArray

    init {
        if (data.size < 512 || u32(0) != 0xE011CFD0.toInt() || u32(4) != 0xE11AB1A1.toInt()) {
            throw DocumentException("Fichier Office 97-2003 invalide")
        }
        sectorSize = 1 shl u16(0x1E).coerceIn(7, 16)
        miniSectorSize = 1 shl u16(0x20).coerceIn(4, 12)
        miniCutoff = u32(0x38).toLong() and 0xFFFFFFFFL
        val firstDir = u32(0x30)
        val firstMiniFat = u32(0x3C)
        var difatSector = u32(0x44)

        // DIFAT : 109 entrées dans l'en-tête, puis chaîne de secteurs DIFAT.
        val fatSectors = ArrayList<Int>()
        for (k in 0 until 109) {
            val s = u32(0x4C + k * 4)
            if (s >= 0) fatSectors += s
        }
        var guard = 0
        val perSector = sectorSize / 4
        while (difatSector >= 0 && guard++ < 10_000) {
            val off = offset(difatSector)
            if (off + sectorSize > data.size) break
            for (k in 0 until perSector - 1) {
                val s = u32(off + k * 4)
                if (s >= 0) fatSectors += s
            }
            difatSector = u32(off + (perSector - 1) * 4)
        }
        val fatList = IntArray(fatSectors.size * perSector)
        var idx = 0
        for (s in fatSectors) {
            val off = offset(s)
            if (off + sectorSize > data.size) break
            for (k in 0 until perSector) {
                if (idx >= fatList.size) break
                fatList[idx++] = u32(off + k * 4)
            }
        }
        fat = fatList

        val dir = readChain(firstDir, Long.MAX_VALUE)
        val list = ArrayList<Entry>()
        var pos = 0
        while (pos + 128 <= dir.size) {
            val nameLen = (le16(dir, pos + 0x40) - 2).coerceIn(0, 62)
            val name = String(dir, pos, nameLen, Charsets.UTF_16LE)
            val type = dir[pos + 0x42].toInt()
            val start = le32(dir, pos + 0x74)
            val size = le32(dir, pos + 0x78).toLong() and 0xFFFFFFFFL
            list += Entry(name, type, start, size)
            pos += 128
        }
        entries = list
        miniFat = readChain(firstMiniFat, Long.MAX_VALUE).let { b -> IntArray(b.size / 4) { le32(b, it * 4) } }
        val root = list.firstOrNull { it.type == 5 }
        miniStream = if (root != null && root.start >= 0) readChain(root.start, root.size) else ByteArray(0)
    }

    fun hasStream(name: String): Boolean = entries.any { it.type == 2 && it.name.equals(name, ignoreCase = true) }

    fun stream(name: String): ByteArray? {
        val e = entries.firstOrNull { it.type == 2 && it.name.equals(name, ignoreCase = true) } ?: return null
        return if (e.size < miniCutoff) readMini(e.start, e.size) else readChain(e.start, e.size)
    }

    private fun offset(sector: Int): Int = (sector + 1) * sectorSize

    private fun readChain(start: Int, size: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var s = start
        var guard = 0
        while (s >= 0 && guard++ < 2_000_000) {
            val off = offset(s)
            if (off + sectorSize > data.size) {
                if (off < data.size) out.write(data, off, data.size - off)
                break
            }
            out.write(data, off, sectorSize)
            if (out.size() >= size) break
            s = if (s < fat.size) fat[s] else -2
        }
        val bytes = out.toByteArray()
        return if (size < bytes.size) bytes.copyOf(size.toInt()) else bytes
    }

    private fun readMini(start: Int, size: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var s = start
        var guard = 0
        while (s >= 0 && guard++ < 2_000_000) {
            val off = s * miniSectorSize
            if (off + miniSectorSize > miniStream.size) break
            out.write(miniStream, off, miniSectorSize)
            if (out.size() >= size) break
            s = if (s < miniFat.size) miniFat[s] else -2
        }
        val bytes = out.toByteArray()
        return if (size < bytes.size) bytes.copyOf(size.toInt()) else bytes
    }

    private fun u16(off: Int): Int = le16(data, off)
    private fun u32(off: Int): Int = le32(data, off)

    companion object {
        fun isCfb(head: ByteArray): Boolean =
            head.size >= 8 && head[0] == 0xD0.toByte() && head[1] == 0xCF.toByte() && head[2] == 0x11.toByte() && head[3] == 0xE0.toByte()
    }
}

fun le16(b: ByteArray, off: Int): Int =
    if (off + 1 >= b.size || off < 0) 0 else (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

fun le32(b: ByteArray, off: Int): Int =
    if (off + 3 >= b.size || off < 0) -1
    else (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
        ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)
