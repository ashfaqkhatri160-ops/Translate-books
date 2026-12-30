package com.example.engine

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ParsedManifest(
    val packageName: String,
    val versionCode: Int,
    val versionName: String,
    val minSdkVersion: Int,
    val targetSdkVersion: Int,
    val permissions: List<String>,
    val activities: List<String>,
    val applicationLabel: String,
    val debuggable: Boolean = false,
    val usesCleartextTraffic: Boolean = false,
    val extractNativeLibs: Boolean? = null,
    val services: List<String> = emptyList(),
    val receivers: List<String> = emptyList(),
    val missingExportedComponents: List<String> = emptyList(),
)

/**
 * Genuine Android Binary XML (AXML) parser and rewriter.
 * Patches package name, versionCode, versionName, minSdkVersion, and targetSdkVersion
 * directly inside compiled AndroidManifest.xml with exact string pool offset recalculation.
 */
object AxmlEditor {

    private const val CHUNK_AXML_FILE = 0x0003
    private const val CHUNK_STRING_POOL = 0x0001
    private const val CHUNK_RESOURCE_IDS = 0x0180
    private const val CHUNK_START_ELEMENT = 0x0102

    private const val FLAG_UTF8 = 1 shl 8

    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11

    fun patchManifest(
        axmlBytes: ByteArray,
        newPackageName: String,
        newVersionCode: Int,
        newVersionName: String,
        newMinSdk: Int? = null,
        newTargetSdk: Int? = null,
        extraPermissions: List<String> = emptyList(),
        forceDebuggable: Boolean? = null,
        forceExtractNativeLibs: Boolean? = null,
    ): ByteArray {
        val buf = ByteBuffer.wrap(axmlBytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = buf.getShort(0).toInt() and 0xFFFF
        val fileHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        val fileSize = buf.getInt(4)
        require(fileType == CHUNK_AXML_FILE) { "Invalid AXML file header: 0x${fileType.toString(16)}" }

        // Read StringPool chunk right after file header
        val spOffset = fileHeaderSize
        val spType = buf.getShort(spOffset).toInt() and 0xFFFF
        require(spType == CHUNK_STRING_POOL) { "Expected StringPool chunk at $spOffset" }
        val spHeaderSize = buf.getShort(spOffset + 2).toInt() and 0xFFFF
        val spChunkSize = buf.getInt(spOffset + 4)
        val stringCount = buf.getInt(spOffset + 8)
        val styleCount = buf.getInt(spOffset + 12)
        val spFlags = buf.getInt(spOffset + 16)
        val stringsStart = buf.getInt(spOffset + 20)
        val stylesStart = buf.getInt(spOffset + 24)
        val isUtf8 = (spFlags and FLAG_UTF8) != 0

        val strings = MutableList(stringCount) { "" }
        val offsetsStart = spOffset + spHeaderSize
        val dataBase = spOffset + stringsStart
        for (i in 0 until stringCount) {
            val strRelOffset = buf.getInt(offsetsStart + i * 4)
            strings[i] = readPoolString(axmlBytes, dataBase + strRelOffset, isUtf8)
        }

        // Preserve any style bytes after string pool data
        val styleOffsetsBytes = if (styleCount > 0) {
            axmlBytes.copyOfRange(offsetsStart + stringCount * 4, offsetsStart + (stringCount + styleCount) * 4)
        } else {
            ByteArray(0)
        }
        val styleDataBytes = if (styleCount > 0 && stylesStart > 0) {
            axmlBytes.copyOfRange(spOffset + stylesStart, spOffset + spChunkSize)
        } else {
            ByteArray(0)
        }

        // Find old package name & versionName from manifest element attributes so replacements are exact
        val restOffset = spOffset + spChunkSize
        var rest = axmlBytes.copyOfRange(restOffset, minOf(fileSize, axmlBytes.size))
        val resIds = readResourceIds(rest)

        var oldPackageIdx = -1
        var oldVersionNameIdx = -1
        val existingPermissions = mutableSetOf<String>()
        var applicationChunkPos = -1
        var androidNsUriIdx = -1
        var nameAttrIdx = resIds.indexOfFirst { it == 0x01010003 }

        // Walk XML chunks in `rest` to locate and patch attributes in-place
        val restBuf = ByteBuffer.wrap(rest).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 0
        while (pos + 8 <= rest.size) {
            val chunkType = restBuf.getShort(pos).toInt() and 0xFFFF
            val chunkSize = restBuf.getInt(pos + 4)
            if (chunkSize <= 0 || pos + chunkSize > rest.size) break

            if (chunkType == CHUNK_START_ELEMENT && pos + 36 <= rest.size) {
                val elemNameIdx = restBuf.getInt(pos + 20)
                val elemName = strings.getOrNull(elemNameIdx) ?: ""
                val attrStart = restBuf.getShort(pos + 24).toInt() and 0xFFFF
                val attrSize = restBuf.getShort(pos + 26).toInt() and 0xFFFF
                val attrCount = restBuf.getShort(pos + 28).toInt() and 0xFFFF
                val attrBase = pos + 16 + attrStart

                if (elemName == "application" && applicationChunkPos == -1) {
                    applicationChunkPos = pos
                }

                for (i in 0 until attrCount) {
                    val ao = attrBase + i * attrSize
                    if (ao + 20 > pos + chunkSize) break
                    val attrNsIdx = restBuf.getInt(ao)
                    val attrNameIdx = restBuf.getInt(ao + 4)
                    val rawValueIdx = restBuf.getInt(ao + 8)
                    val valueType = restBuf.get(ao + 15).toInt() and 0xFF
                    val attrName = strings.getOrNull(attrNameIdx) ?: ""
                    val attrResId = resIds.getOrNull(attrNameIdx) ?: 0
                    if (androidNsUriIdx == -1 && attrNsIdx in strings.indices && strings[attrNsIdx].contains("schemas.android.com/apk/res/android")) {
                        androidNsUriIdx = attrNsIdx
                    }
                    if (nameAttrIdx == -1 && attrResId == 0x01010003) {
                        nameAttrIdx = attrNameIdx
                    }

                    when (elemName) {
                        "manifest" -> {
                            if (attrName == "package" && rawValueIdx in strings.indices) {
                                oldPackageIdx = rawValueIdx
                            } else if (attrResId == 0x0101021c || attrName == "versionName") {
                                if (rawValueIdx in strings.indices) {
                                    oldVersionNameIdx = rawValueIdx
                                }
                            } else if (attrResId == 0x0101021b || attrName == "versionCode") {
                                if (valueType == TYPE_INT_DEC || valueType == TYPE_INT_HEX) {
                                    restBuf.putInt(ao + 16, newVersionCode)
                                }
                            }
                        }
                        "uses-sdk" -> {
                            if (newMinSdk != null && (attrResId == 0x0101020c || attrName == "minSdkVersion")) {
                                if (valueType == TYPE_INT_DEC || valueType == TYPE_INT_HEX) {
                                    restBuf.putInt(ao + 16, newMinSdk)
                                }
                            }
                            if (newTargetSdk != null && (attrResId == 0x01010270 || attrName == "targetSdkVersion")) {
                                if (valueType == TYPE_INT_DEC || valueType == TYPE_INT_HEX) {
                                    restBuf.putInt(ao + 16, newTargetSdk)
                                }
                            }
                        }
                        "uses-permission" -> {
                            if ((attrResId == 0x01010003 || attrName == "name") && rawValueIdx in strings.indices) {
                                existingPermissions.add(strings[rawValueIdx])
                            }
                        }
                        "application" -> {
                            if (forceDebuggable != null && (attrResId == 0x0101000f || attrName == "debuggable") && valueType == 0x12) {
                                restBuf.putInt(ao + 16, if (forceDebuggable) -1 else 0)
                            }
                            if (forceExtractNativeLibs != null && (attrResId == 0x010104ea || attrName == "extractNativeLibs") && valueType == 0x12) {
                                restBuf.putInt(ao + 16, if (forceExtractNativeLibs) -1 else 0)
                            }
                        }
                    }
                }
            }
            pos += chunkSize
        }

        if (oldPackageIdx in strings.indices) {
            strings[oldPackageIdx] = newPackageName
        } else {
            val fallbackIdx = strings.indexOfFirst { it == "com.apkforge.runtime.app" }
            if (fallbackIdx >= 0) strings[fallbackIdx] = newPackageName
        }

        if (oldVersionNameIdx in strings.indices) {
            strings[oldVersionNameIdx] = newVersionName
        }

        // Inject any missing <uses-permission android:name="..."/> entries right before <application>
        val permsToAdd = extraPermissions
            .map { it.trim() }
            .filter { it.isNotBlank() && it !in existingPermissions }
            .distinct()
        if (permsToAdd.isNotEmpty() && applicationChunkPos >= 0 && nameAttrIdx >= 0) {
            if (androidNsUriIdx == -1) {
                val uri = "http://schemas.android.com/apk/res/android"
                androidNsUriIdx = strings.indexOf(uri).takeIf { it >= 0 } ?: run {
                    strings.add(uri)
                    strings.lastIndex
                }
            }
            val usesPermTagIdx = strings.indexOf("uses-permission").takeIf { it >= 0 } ?: run {
                strings.add("uses-permission")
                strings.lastIndex
            }
            val inserted = ByteArrayOutputStream()
            for (perm in permsToAdd) {
                val permIdx = strings.indexOf(perm).takeIf { it >= 0 } ?: run {
                    strings.add(perm)
                    strings.lastIndex
                }
                // CHUNK_START_ELEMENT (56 bytes: 16 header + 20 body + 20 attr)
                val startChunk = ByteBuffer.allocate(56).order(ByteOrder.LITTLE_ENDIAN)
                startChunk.putShort(CHUNK_START_ELEMENT.toShort())
                startChunk.putShort(16.toShort())
                startChunk.putInt(56)
                startChunk.putInt(1) // lineNumber
                startChunk.putInt(-1) // comment
                startChunk.putInt(-1) // namespace
                startChunk.putInt(usesPermTagIdx) // name
                startChunk.putShort(20.toShort()) // attrStart
                startChunk.putShort(20.toShort()) // attrSize
                startChunk.putShort(1.toShort()) // attrCount
                startChunk.putShort(0.toShort()) // idIndex
                startChunk.putShort(0.toShort()) // classIndex
                startChunk.putShort(0.toShort()) // styleIndex
                // Attribute: android:name="<perm>"
                startChunk.putInt(androidNsUriIdx)
                startChunk.putInt(nameAttrIdx)
                startChunk.putInt(permIdx)
                startChunk.putShort(8.toShort()) // typedValue size
                startChunk.put(0.toByte()) // res0
                startChunk.put(TYPE_STRING.toByte())
                startChunk.putInt(permIdx)
                inserted.write(startChunk.array())

                // CHUNK_END_ELEMENT (24 bytes)
                val endChunk = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                endChunk.putShort(0x0103.toShort())
                endChunk.putShort(16.toShort())
                endChunk.putInt(24)
                endChunk.putInt(1) // lineNumber
                endChunk.putInt(-1) // comment
                endChunk.putInt(-1) // namespace
                endChunk.putInt(usesPermTagIdx)
                inserted.write(endChunk.array())
            }
            val insertBytes = inserted.toByteArray()
            val merged = ByteArrayOutputStream(rest.size + insertBytes.size)
            merged.write(rest, 0, applicationChunkPos)
            merged.write(insertBytes)
            merged.write(rest, applicationChunkPos, rest.size - applicationChunkPos)
            rest = merged.toByteArray()
        }

        // Rebuild StringPool chunk with updated strings & exact offsets
        val newSp = buildStringPoolChunk(
            strings = strings,
            isUtf8 = isUtf8,
            flags = spFlags,
            styleCount = styleCount,
            styleOffsetsBytes = styleOffsetsBytes,
            styleDataBytes = styleDataBytes,
        )

        val totalSize = fileHeaderSize + newSp.size + rest.size
        val out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(CHUNK_AXML_FILE.toShort())
        out.putShort(fileHeaderSize.toShort())
        out.putInt(totalSize)
        out.put(newSp)
        out.put(rest)
        return out.array()
    }

    /**
     * Parses a compiled binary AndroidManifest.xml from any APK for the APK Inspector tool.
     */
    fun parseManifest(axmlBytes: ByteArray): ParsedManifest {
        val buf = ByteBuffer.wrap(axmlBytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = buf.getShort(0).toInt() and 0xFFFF
        val fileHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        val fileSize = minOf(buf.getInt(4), axmlBytes.size)
        if (fileType != CHUNK_AXML_FILE) {
            return ParsedManifest("unknown", 0, "?", 0, 0, emptyList(), emptyList(), "Unknown")
        }

        val spOffset = fileHeaderSize
        val spHeaderSize = buf.getShort(spOffset + 2).toInt() and 0xFFFF
        val spChunkSize = buf.getInt(spOffset + 4)
        val stringCount = buf.getInt(spOffset + 8)
        val spFlags = buf.getInt(spOffset + 16)
        val stringsStart = buf.getInt(spOffset + 20)
        val isUtf8 = (spFlags and FLAG_UTF8) != 0

        val strings = List(stringCount) { i ->
            val rel = buf.getInt(spOffset + spHeaderSize + i * 4)
            runCatching { readPoolString(axmlBytes, spOffset + stringsStart + rel, isUtf8) }.getOrDefault("")
        }

        val rest = axmlBytes.copyOfRange(spOffset + spChunkSize, fileSize)
        val resIds = readResourceIds(rest)
        val restBuf = ByteBuffer.wrap(rest).order(ByteOrder.LITTLE_ENDIAN)

        var pkg = ""
        var vCode = 0
        var vName = ""
        var minSdk = 0
        var targetSdk = 0
        var appLabel = ""
        var debuggable = false
        var usesCleartext = false
        var extractNativeLibs: Boolean? = null
        val permissions = mutableListOf<String>()
        val activities = mutableListOf<String>()
        val services = mutableListOf<String>()
        val receivers = mutableListOf<String>()
        val missingExported = mutableListOf<String>()

        // Stack tracks active component (tag, name, hasExported, hasIntentFilter) for Android 12+ exported check
        data class ComponentFrame(
            val tag: String,
            val name: String,
            var hasExported: Boolean,
            var hasIntentFilter: Boolean = false,
        )
        val componentStack = ArrayDeque<ComponentFrame>()

        var pos = 0
        while (pos + 8 <= rest.size) {
            val chunkType = restBuf.getShort(pos).toInt() and 0xFFFF
            val chunkSize = restBuf.getInt(pos + 4)
            if (chunkSize <= 0 || pos + chunkSize > rest.size) break

            if (chunkType == CHUNK_START_ELEMENT && pos + 36 <= rest.size) {
                val elemName = strings.getOrNull(restBuf.getInt(pos + 20)) ?: ""
                val attrStart = restBuf.getShort(pos + 24).toInt() and 0xFFFF
                val attrSize = restBuf.getShort(pos + 26).toInt() and 0xFFFF
                val attrCount = restBuf.getShort(pos + 28).toInt() and 0xFFFF
                val attrBase = pos + 16 + attrStart
                var compName = ""
                var compHasExported = false

                for (i in 0 until attrCount) {
                    val ao = attrBase + i * attrSize
                    if (ao + 20 > pos + chunkSize) break
                    val attrNameIdx = restBuf.getInt(ao + 4)
                    val rawValIdx = restBuf.getInt(ao + 8)
                    val dataType = restBuf.get(ao + 15).toInt() and 0xFF
                    val dataVal = restBuf.getInt(ao + 16)
                    val attrName = strings.getOrNull(attrNameIdx) ?: ""
                    val attrResId = resIds.getOrNull(attrNameIdx) ?: 0

                    val strVal = when {
                        rawValIdx in strings.indices -> strings[rawValIdx]
                        dataType == TYPE_STRING && dataVal in strings.indices -> strings[dataVal]
                        else -> ""
                    }

                    when (elemName) {
                        "manifest" -> when {
                            attrName == "package" -> pkg = strVal
                            attrResId == 0x0101021b || attrName == "versionCode" -> vCode = dataVal
                            attrResId == 0x0101021c || attrName == "versionName" -> vName = strVal
                        }
                        "uses-sdk" -> when {
                            attrResId == 0x0101020c || attrName == "minSdkVersion" -> minSdk = dataVal
                            attrResId == 0x01010270 || attrName == "targetSdkVersion" -> targetSdk = dataVal
                        }
                        "uses-permission" -> if (attrResId == 0x01010003 || attrName == "name") {
                            if (strVal.isNotBlank()) permissions.add(strVal)
                        }
                        "activity", "activity-alias", "service", "receiver" -> when {
                            attrResId == 0x01010003 || attrName == "name" -> {
                                compName = strVal
                                if (strVal.isNotBlank()) {
                                    when (elemName) {
                                        "activity", "activity-alias" -> activities.add(strVal)
                                        "service" -> services.add(strVal)
                                        "receiver" -> receivers.add(strVal)
                                    }
                                }
                            }
                            attrResId == 0x01010010 || attrName == "exported" -> compHasExported = true
                        }
                        "application" -> when {
                            attrResId == 0x01010001 || attrName == "label" -> if (strVal.isNotBlank()) appLabel = strVal
                            attrResId == 0x0101000f || attrName == "debuggable" -> if (dataType == 0x12) debuggable = dataVal != 0
                            attrResId == 0x010104ec || attrName == "usesCleartextTraffic" -> if (dataType == 0x12) usesCleartext = dataVal != 0
                            attrResId == 0x010104ea || attrName == "extractNativeLibs" -> if (dataType == 0x12) extractNativeLibs = dataVal != 0
                        }
                    }
                }
                if (elemName in setOf("activity", "activity-alias", "service", "receiver")) {
                    componentStack.addLast(ComponentFrame(elemName, compName.ifBlank { elemName }, compHasExported))
                } else if (elemName == "intent-filter" && componentStack.isNotEmpty()) {
                    componentStack.last().hasIntentFilter = true
                }
            } else if (chunkType == 0x0103 && pos + 24 <= rest.size) {
                val endName = strings.getOrNull(restBuf.getInt(pos + 20)) ?: ""
                if (componentStack.isNotEmpty() && componentStack.last().tag == endName) {
                    val frame = componentStack.removeLast()
                    if (frame.hasIntentFilter && !frame.hasExported) {
                        missingExported.add("${frame.tag}: ${frame.name}")
                    }
                }
            }
            pos += chunkSize
        }

        return ParsedManifest(
            packageName = pkg.ifBlank { "unknown" },
            versionCode = vCode,
            versionName = vName.ifBlank { "1.0" },
            minSdkVersion = minSdk,
            targetSdkVersion = targetSdk,
            permissions = permissions.distinct(),
            activities = activities.distinct(),
            applicationLabel = appLabel,
            debuggable = debuggable,
            usesCleartextTraffic = usesCleartext,
            extractNativeLibs = extractNativeLibs,
            services = services.distinct(),
            receivers = receivers.distinct(),
            missingExportedComponents = missingExported.distinct(),
        )
    }

    private fun readResourceIds(rest: ByteArray): IntArray {
        val buf = ByteBuffer.wrap(rest).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 0
        while (pos + 8 <= rest.size) {
            val type = buf.getShort(pos).toInt() and 0xFFFF
            val headerSize = buf.getShort(pos + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(pos + 4)
            if (chunkSize <= 0 || pos + chunkSize > rest.size) break
            if (type == CHUNK_RESOURCE_IDS) {
                val count = (chunkSize - headerSize) / 4
                return IntArray(count) { i -> buf.getInt(pos + headerSize + i * 4) }
            }
            pos += chunkSize
        }
        return IntArray(0)
    }

    internal fun readPoolString(bytes: ByteArray, offset: Int, isUtf8: Boolean): String {
        if (offset < 0 || offset >= bytes.size) return ""
        return if (isUtf8) {
            var p = offset
            // Skip char length (1 or 2 bytes) with strict bounds checks
            val c1 = bytes[p++].toInt() and 0xFF
            if ((c1 and 0x80) != 0) {
                if (p >= bytes.size) return ""
                p++
            }
            if (p >= bytes.size) return ""
            // Read byte length (1 or 2 bytes)
            val b1 = bytes[p++].toInt() and 0xFF
            val byteLen = if ((b1 and 0x80) != 0) {
                if (p >= bytes.size) return ""
                ((b1 and 0x7F) shl 8) or (bytes[p++].toInt() and 0xFF)
            } else {
                b1
            }
            val safeLen = byteLen.coerceIn(0, (bytes.size - p).coerceAtLeast(0))
            String(bytes, p, safeLen, Charsets.UTF_8)
        } else {
            if (offset + 2 > bytes.size) return ""
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            var p = offset
            val u1 = buf.getShort(p).toInt() and 0xFFFF
            p += 2
            val charLen = if ((u1 and 0x8000) != 0) {
                if (p + 2 > bytes.size) return ""
                val u2 = buf.getShort(p).toInt() and 0xFFFF
                p += 2
                ((u1 and 0x7FFF) shl 16) or u2
            } else {
                u1
            }
            val byteLen = (charLen * 2).coerceIn(0, (bytes.size - p).coerceAtLeast(0))
            String(bytes, p, byteLen, Charsets.UTF_16LE)
        }
    }

    internal fun buildStringPoolChunk(
        strings: List<String>,
        isUtf8: Boolean,
        flags: Int,
        styleCount: Int,
        styleOffsetsBytes: ByteArray,
        styleDataBytes: ByteArray,
    ): ByteArray {
        val headerSize = 28
        val offsets = IntArray(strings.size)
        val dataOut = ByteArrayOutputStream()

        for (i in strings.indices) {
            offsets[i] = dataOut.size()
            val s = strings[i]
            if (isUtf8) {
                val utf8 = s.toByteArray(Charsets.UTF_8)
                writeUtf8Length(dataOut, s.codePointCount(0, s.length))
                writeUtf8Length(dataOut, utf8.size)
                dataOut.write(utf8)
                dataOut.write(0)
            } else {
                val utf16 = s.toByteArray(Charsets.UTF_16LE)
                val charCount = utf16.size / 2
                if (charCount > 0x7FFF) {
                    val hi = (charCount ushr 16) or 0x8000
                    val lo = charCount and 0xFFFF
                    dataOut.write(hi and 0xFF)
                    dataOut.write((hi ushr 8) and 0xFF)
                    dataOut.write(lo and 0xFF)
                    dataOut.write((lo ushr 8) and 0xFF)
                } else {
                    dataOut.write(charCount and 0xFF)
                    dataOut.write((charCount ushr 8) and 0xFF)
                }
                dataOut.write(utf16)
                dataOut.write(0)
                dataOut.write(0)
            }
        }

        // Pad string data to 4-byte boundary
        while (dataOut.size() % 4 != 0) {
            dataOut.write(0)
        }
        val stringData = dataOut.toByteArray()

        val stringsStart = headerSize + strings.size * 4 + styleOffsetsBytes.size
        val stylesStart = if (styleCount > 0 && styleDataBytes.isNotEmpty()) stringsStart + stringData.size else 0
        val unpaddedSize = stringsStart + stringData.size + styleDataBytes.size
        val padNeeded = (4 - (unpaddedSize % 4)) % 4
        val chunkSize = unpaddedSize + padNeeded

        val out = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(CHUNK_STRING_POOL.toShort())
        out.putShort(headerSize.toShort())
        out.putInt(chunkSize)
        out.putInt(strings.size)
        out.putInt(styleCount)
        out.putInt(flags)
        out.putInt(stringsStart)
        out.putInt(stylesStart)
        for (off in offsets) out.putInt(off)
        out.put(styleOffsetsBytes)
        out.put(stringData)
        out.put(styleDataBytes)
        repeat(padNeeded) { out.put(0) }
        return out.array()
    }

    private fun writeUtf8Length(out: ByteArrayOutputStream, len: Int) {
        if (len > 0x7F) {
            out.write(((len ushr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        } else {
            out.write(len)
        }
    }
}
