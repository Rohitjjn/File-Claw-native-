package com.example.core.format

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure Kotlin reader for Microsoft OLE2 Compound File Binary (CFB) format ([MS-CFB]).
 *
 * Supports regular FAT chains, chained DIFAT sectors (>109 FAT sectors), and MiniFAT / MiniStream
 * reading for small streams (< 4096 bytes) such as WordDocument / Table streams in legacy .doc files,
 * while strictly validating sector bounds and cycle limits for corrupt or oversized files.
 */
class Ole2CompoundFile private constructor(file: File) : AutoCloseable {

    private val raf = RandomAccessFile(file, "r")
    private val fileLength: Long = raf.length()
    private val majorVersion: Int
    private val sectorSize: Int
    private val miniSectorSize: Int
    private val miniStreamCutoffSize: Long
    private val fatTable: IntArray
    private val directoryEntries = mutableListOf<DirEntry>()
    private var rootEntry: DirEntry? = null
    private var cachedMiniFat: IntArray? = null
    private var cachedMiniStream: ByteArray? = null

    data class DirEntry(
        val name: String,
        val type: Int, // 1: storage, 2: stream, 5: root
        val startSector: Int,
        val streamSize: Long
    )

    init {
        try {
            if (fileLength < 512L) {
                throw IllegalArgumentException("Not an OLE2 Compound File (file smaller than 512-byte header)")
            }
            val header = ByteArray(512)
            raf.seek(0)
            raf.readFully(header)

            for (i in OLE2_MAGIC.indices) {
                if (header[i] != OLE2_MAGIC[i]) {
                    throw IllegalArgumentException("Not an OLE2 Compound File (invalid magic header)")
                }
            }

            val headerBuffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            majorVersion = headerBuffer.getShort(26).toInt() and 0xFFFF
            val sectorShift = headerBuffer.getShort(30).toInt() and 0xFFFF
            if (sectorShift !in 7..16) {
                throw IOException("Unsupported OLE2 sector shift: $sectorShift")
            }
            sectorSize = 1 shl sectorShift

            val miniSectorShift = headerBuffer.getShort(32).toInt() and 0xFFFF
            miniSectorSize = if (miniSectorShift in 4..sectorShift) (1 shl miniSectorShift) else 64

            val fatSectorsCount = headerBuffer.getInt(44)
            if (fatSectorsCount < 0 || fatSectorsCount > MAX_FAT_SECTORS) {
                throw IOException("Invalid OLE2 FAT sector count: $fatSectorsCount")
            }
            val firstDirSector = headerBuffer.getInt(48)
            val rawCutoff = headerBuffer.getInt(56).toLong() and 0xFFFFFFFFL
            miniStreamCutoffSize = if (rawCutoff in 512L..65536L) rawCutoff else 4096L
            val firstMiniFatSector = headerBuffer.getInt(60)
            val miniFatSectorsCount = headerBuffer.getInt(64).coerceIn(0, MAX_FAT_SECTORS)
            val firstDifatSector = headerBuffer.getInt(68)
            val difatSectorsCount = headerBuffer.getInt(72).coerceIn(0, MAX_DIFAT_SECTORS)

            val fatSectors = readAllFatSectorIds(headerBuffer, fatSectorsCount, firstDifatSector, difatSectorsCount)
            fatTable = readFatTable(fatSectors)
            readDirectory(firstDirSector)
            rootEntry = directoryEntries.firstOrNull { it.type == 5 }

            if (miniFatSectorsCount > 0 && firstMiniFatSector >= 0 && firstMiniFatSector != ENDOFCHAIN) {
                cachedMiniFat = readMiniFatTable(firstMiniFatSector, miniFatSectorsCount)
            }
        } catch (t: Throwable) {
            close()
            throw t
        }
    }

    private fun sectorOffset(sectorNumber: Int): Long {
        if (sectorNumber < 0) throw IOException("Negative OLE2 sector index: $sectorNumber")
        val offset = (sectorNumber.toLong() + 1L) * sectorSize.toLong()
        if (offset < 512L || offset + sectorSize > fileLength) {
            throw IOException("OLE2 sector $sectorNumber exceeds file length $fileLength")
        }
        return offset
    }

    private fun readSectorSafe(sectorNumber: Int, out: ByteArray) {
        val offset = (sectorNumber.toLong() + 1L) * sectorSize.toLong()
        if (sectorNumber < 0 || offset < 512L || offset >= fileLength) {
            throw IOException("OLE2 sector $sectorNumber is out of bounds")
        }
        raf.seek(offset)
        val available = minOf(sectorSize.toLong(), fileLength - offset).toInt()
        raf.readFully(out, 0, available)
        if (available < sectorSize) {
            out.fill(0, available, sectorSize)
        }
    }

    private fun readAllFatSectorIds(
        headerBuffer: ByteBuffer,
        fatSectorsCount: Int,
        firstDifatSector: Int,
        difatSectorsCount: Int
    ): List<Int> {
        val fatSectors = ArrayList<Int>(minOf(fatSectorsCount, MAX_FAT_SECTORS))
        for (i in 0 until minOf(109, fatSectorsCount)) {
            val sec = headerBuffer.getInt(76 + i * 4)
            if (sec >= 0) fatSectors.add(sec)
        }

        if (fatSectorsCount > 109 && difatSectorsCount > 0 && firstDifatSector >= 0) {
            var currDifat = firstDifatSector
            val difatBuf = ByteArray(sectorSize)
            val entriesPerDifat = (sectorSize / 4) - 1
            val visited = HashSet<Int>()
            var hops = 0
            while (currDifat >= 0 && currDifat != ENDOFCHAIN && currDifat != FREESECT &&
                fatSectors.size < fatSectorsCount && hops++ < difatSectorsCount + 4
            ) {
                if (!visited.add(currDifat)) break
                readSectorSafe(currDifat, difatBuf)
                val bb = ByteBuffer.wrap(difatBuf).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until entriesPerDifat) {
                    if (fatSectors.size >= fatSectorsCount) break
                    val sec = bb.getInt(i * 4)
                    if (sec >= 0) fatSectors.add(sec)
                }
                currDifat = bb.getInt(entriesPerDifat * 4)
            }
        }
        return fatSectors
    }

    private fun readFatTable(fatSectorNumbers: List<Int>): IntArray {
        val intsPerSector = sectorSize / 4
        val totalEntries = fatSectorNumbers.size * intsPerSector
        val fat = IntArray(totalEntries)
        var offset = 0
        val buffer = ByteArray(sectorSize)
        for (sec in fatSectorNumbers) {
            readSectorSafe(sec, buffer)
            val bb = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until intsPerSector) {
                if (offset < fat.size) {
                    fat[offset++] = bb.int
                } else break
            }
        }
        return fat
    }

    private fun readMiniFatTable(firstMiniFatSector: Int, expectedSectors: Int): IntArray {
        val chain = collectFatChain(firstMiniFatSector, maxOf(expectedSectors + 4, 2048))
        if (chain.isEmpty()) return IntArray(0)
        val intsPerSector = sectorSize / 4
        val out = IntArray(chain.size * intsPerSector)
        val buf = ByteArray(sectorSize)
        var offset = 0
        for (sec in chain) {
            readSectorSafe(sec, buf)
            val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until intsPerSector) {
                if (offset < out.size) out[offset++] = bb.int else break
            }
        }
        return out
    }

    private fun collectFatChain(startSector: Int, maxSectors: Int): List<Int> {
        if (startSector < 0 || startSector >= fatTable.size) return emptyList()
        val chain = ArrayList<Int>()
        val visited = HashSet<Int>()
        var curr = startSector
        while (curr >= 0 && curr < fatTable.size && curr != ENDOFCHAIN && curr != FREESECT && chain.size < maxSectors) {
            if (!visited.add(curr)) break
            chain.add(curr)
            curr = fatTable[curr]
        }
        return chain
    }

    private fun readDirectory(firstDirSector: Int) {
        val dirSectors = collectFatChain(firstDirSector, 8192)
        val dirBuffer = ByteArray(sectorSize)
        val entriesPerSector = sectorSize / 128
        for (sec in dirSectors) {
            readSectorSafe(sec, dirBuffer)
            val bb = ByteBuffer.wrap(dirBuffer).order(ByteOrder.LITTLE_ENDIAN)
            for (entryIdx in 0 until entriesPerSector) {
                val base = entryIdx * 128
                bb.position(base)
                val rawName = ByteArray(64)
                bb.get(rawName)
                val nameLen = bb.short.toInt() and 0xFFFF
                val type = bb.get().toInt() and 0xFF
                bb.position(base + 116)
                val startSector = bb.int
                val rawSize = bb.long
                // [MS-CFB] section 2.6.3: Version 3 (512B sectors) uses 32-bit sizes; high DWORD may be nonzero noise.
                val size = if (majorVersion <= 3) (rawSize and 0xFFFFFFFFL) else rawSize.coerceAtLeast(0L)

                if (type == 1 || type == 2 || type == 5) {
                    val clampedNameBytes = nameLen.coerceIn(0, 64)
                    val nameChars = if (clampedNameBytes >= 2) (clampedNameBytes - 2) / 2 else 0
                    val nameBuilder = StringBuilder(nameChars)
                    for (c in 0 until minOf(31, nameChars)) {
                        val ch = (rawName[c * 2].toInt() and 0xFF) or ((rawName[c * 2 + 1].toInt() and 0xFF) shl 8)
                        if (ch == 0) break
                        nameBuilder.append(ch.toChar())
                    }
                    val name = nameBuilder.toString()
                    if (name.isNotEmpty() || type == 5) {
                        directoryEntries.add(DirEntry(name.ifEmpty { "Root Entry" }, type, startSector, size))
                    }
                }
            }
        }
    }

    private fun getOrLoadMiniStream(maxBytes: Int): ByteArray? {
        cachedMiniStream?.let { return it }
        val root = rootEntry ?: return null
        if (root.startSector < 0 || root.streamSize <= 0L) return null
        val bounded = minOf(root.streamSize, maxBytes.toLong(), fileLength).coerceAtLeast(0L).toInt()
        val loaded = readFatStreamBytes(root.startSector, bounded)
        cachedMiniStream = loaded
        return loaded
    }

    private fun readFatStreamBytes(startSector: Int, targetBytes: Int): ByteArray {
        if (targetBytes <= 0) return ByteArray(0)
        val out = ByteArray(targetBytes)
        var bytesRead = 0
        var currSector = startSector
        val sectorBuf = ByteArray(sectorSize)
        val visited = HashSet<Int>()
        val maxSectors = (targetBytes / sectorSize) + 128
        var count = 0
        while (currSector >= 0 && currSector < fatTable.size && currSector != ENDOFCHAIN &&
            currSector != FREESECT && bytesRead < targetBytes && count++ < maxSectors
        ) {
            if (!visited.add(currSector)) break
            readSectorSafe(currSector, sectorBuf)
            val toRead = minOf(sectorSize, targetBytes - bytesRead)
            System.arraycopy(sectorBuf, 0, out, bytesRead, toRead)
            bytesRead += toRead
            currSector = fatTable[currSector]
        }
        return if (bytesRead == targetBytes) out else out.copyOf(bytesRead)
    }

    private fun readMiniStreamBytes(startMiniSector: Int, targetBytes: Int): ByteArray? {
        val miniFat = cachedMiniFat ?: return null
        val miniStream = getOrLoadMiniStream(MAX_MINI_STREAM_BYTES) ?: return null
        if (targetBytes <= 0) return ByteArray(0)
        val out = ByteArray(targetBytes)
        var bytesRead = 0
        var curr = startMiniSector
        val visited = HashSet<Int>()
        val maxMiniSectors = (targetBytes / miniSectorSize) + 256
        var count = 0
        while (curr >= 0 && curr < miniFat.size && curr != ENDOFCHAIN && curr != FREESECT &&
            bytesRead < targetBytes && count++ < maxMiniSectors
        ) {
            if (!visited.add(curr)) break
            val srcOffset = curr * miniSectorSize
            if (srcOffset < 0 || srcOffset >= miniStream.size) break
            val availableInMini = miniStream.size - srcOffset
            val toRead = minOf(miniSectorSize, minOf(availableInMini, targetBytes - bytesRead))
            if (toRead <= 0) break
            System.arraycopy(miniStream, srcOffset, out, bytesRead, toRead)
            bytesRead += toRead
            curr = miniFat[curr]
        }
        return if (bytesRead == targetBytes) out else out.copyOf(bytesRead)
    }

    fun hasStream(streamName: String): Boolean =
        directoryEntries.any { it.name.equals(streamName, ignoreCase = true) }

    fun getStreamNames(): List<String> = directoryEntries.map { it.name }

    fun getStreamSize(streamName: String): Long? =
        directoryEntries.firstOrNull { it.name.equals(streamName, ignoreCase = true) }?.streamSize

    /** Reads the entire contents of a stream into a byte array, capped at [maxBytes] and physical file length. */
    fun openStream(streamName: String, maxBytes: Int = DEFAULT_MAX_STREAM_BYTES): ByteArray? {
        val entry = directoryEntries.firstOrNull { it.name.equals(streamName, ignoreCase = true) } ?: return null
        if (entry.streamSize <= 0L) return ByteArray(0)
        val readSize = minOf(entry.streamSize, maxBytes.toLong(), fileLength).coerceAtLeast(0L).toInt()
        if (entry.type == 2 && entry.streamSize < miniStreamCutoffSize && cachedMiniFat != null && rootEntry != null) {
            readMiniStreamBytes(entry.startSector, readSize)?.let { return it }
        }
        return readFatStreamBytes(entry.startSector, readSize)
    }

    override fun close() {
        try {
            raf.close()
        } catch (_: Exception) {}
    }

    companion object {
        private const val ENDOFCHAIN = -2
        private const val FREESECT = -1
        private const val MAX_FAT_SECTORS = 200_000
        private const val MAX_DIFAT_SECTORS = 4_096
        private const val MAX_MINI_STREAM_BYTES = 16 * 1024 * 1024
        const val DEFAULT_MAX_STREAM_BYTES = 30_000_000

        private val OLE2_MAGIC = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
        )

        fun isOle2File(file: File): Boolean {
            if (!file.isFile || file.length() < 512L) return false
            return try {
                RandomAccessFile(file, "r").use { f ->
                    val magic = ByteArray(8)
                    f.readFully(magic)
                    magic.contentEquals(OLE2_MAGIC)
                }
            } catch (_: Exception) {
                false
            }
        }

        fun open(file: File): Ole2CompoundFile = Ole2CompoundFile(file)
    }
}
