package com.example.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Edits compiled Android `resources.arsc` tables to replace the app display name
 * and package name string cleanly with recalculated string pool offsets & chunk sizes.
 */
object ArscEditor {

    private const val RES_TABLE_TYPE = 0x0002
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_TABLE_PACKAGE_TYPE = 0x0200
    private const val FLAG_UTF8 = 1 shl 8

    fun patchResources(
        arscBytes: ByteArray,
        newAppName: String,
        newPackageName: String,
        oldAppNamePlaceholder: String = "ApkForgeApp",
    ): ByteArray {
        val buf = ByteBuffer.wrap(arscBytes).order(ByteOrder.LITTLE_ENDIAN)
        val tableType = buf.getShort(0).toInt() and 0xFFFF
        val tableHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        val tableSize = minOf(buf.getInt(4), arscBytes.size)
        require(tableType == RES_TABLE_TYPE) { "Invalid resources.arsc header: 0x${tableType.toString(16)}" }

        // Global StringPool starts directly after table header
        val spOffset = tableHeaderSize
        val spType = buf.getShort(spOffset).toInt() and 0xFFFF
        require(spType == RES_STRING_POOL_TYPE) { "Missing global StringPool in resources.arsc" }
        val spHeaderSize = buf.getShort(spOffset + 2).toInt() and 0xFFFF
        val spChunkSize = buf.getInt(spOffset + 4)
        val stringCount = buf.getInt(spOffset + 8)
        val styleCount = buf.getInt(spOffset + 12)
        val spFlags = buf.getInt(spOffset + 16)
        val stringsStart = buf.getInt(spOffset + 20)
        val stylesStart = buf.getInt(spOffset + 24)
        val isUtf8 = (spFlags and FLAG_UTF8) != 0

        val strings = MutableList(stringCount) { i ->
            val rel = buf.getInt(spOffset + spHeaderSize + i * 4)
            AxmlEditor.readPoolString(arscBytes, spOffset + stringsStart + rel, isUtf8)
        }

        val labelIndex = strings.indexOfFirst { it == oldAppNamePlaceholder }
        if (labelIndex >= 0) {
            strings[labelIndex] = newAppName.ifBlank { "My App" }
        }

        val styleOffsetsBytes = if (styleCount > 0) {
            arscBytes.copyOfRange(
                spOffset + spHeaderSize + stringCount * 4,
                spOffset + spHeaderSize + (stringCount + styleCount) * 4
            )
        } else {
            ByteArray(0)
        }
        val styleDataBytes = if (styleCount > 0 && stylesStart > 0) {
            arscBytes.copyOfRange(spOffset + stylesStart, spOffset + spChunkSize)
        } else {
            ByteArray(0)
        }

        val newSp = AxmlEditor.buildStringPoolChunk(
            strings = strings,
            isUtf8 = isUtf8,
            flags = spFlags,
            styleCount = styleCount,
            styleOffsetsBytes = styleOffsetsBytes,
            styleDataBytes = styleDataBytes,
        )

        val rest = arscBytes.copyOfRange(spOffset + spChunkSize, tableSize)

        // Patch ResTable_package.name (fixed 128 UTF-16LE chars = 256 bytes at offset +12)
        val restBuf = ByteBuffer.wrap(rest).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 0
        while (pos + 268 <= rest.size) {
            val cType = restBuf.getShort(pos).toInt() and 0xFFFF
            val cSize = restBuf.getInt(pos + 4)
            if (cSize <= 0 || pos + cSize > rest.size) break
            if (cType == RES_TABLE_PACKAGE_TYPE) {
                val pkgBytes = newPackageName.take(127).toByteArray(Charsets.UTF_16LE)
                for (i in 0 until 256) {
                    rest[pos + 12 + i] = if (i < pkgBytes.size) pkgBytes[i] else 0
                }
            }
            pos += cSize
        }

        val newTotalSize = tableHeaderSize + newSp.size + rest.size
        val out = ByteBuffer.allocate(newTotalSize).order(ByteOrder.LITTLE_ENDIAN)
        // Copy original table header (usually 12 bytes) and update totalSize
        out.put(arscBytes, 0, tableHeaderSize)
        out.putInt(4, newTotalSize)
        out.put(newSp)
        out.put(rest)
        return out.array()
    }
}
