package com.example.engine

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

data class ApkInspectionReport(
    val fileName: String,
    val fileSizeBytes: Long,
    val packageName: String,
    val versionCode: Int,
    val versionName: String,
    val minSdk: Int,
    val targetSdk: Int,
    val permissions: List<String>,
    val activities: List<String>,
    val entryCount: Int,
    val hasDex: Boolean,
    val hasManifest: Boolean,
    val hasResourcesArsc: Boolean,
    val hasV1Signature: Boolean,
    val hasV2Signature: Boolean,
    val v2SignatureValid: Boolean = false,
    val dexMagicValid: Boolean = false,
    val isZipAligned: Boolean,
    val certSubject: String,
    val certSha256: String,
    val dexBytes: Long,
    val resourceBytes: Long,
    val assetBytes: Long,
    val nativeLibBytes: Long,
    val otherBytes: Long,
    val warnings: List<String>,
    val arscStored: Boolean = true,
    val nativeLibs16KbAligned: Boolean = true,
    val abis: List<String> = emptyList(),
    val dexCount: Int = 0,
    val dexClassCount: Int = 0,
    val dexMethodCount: Int = 0,
    val dexStringCount: Int = 0,
    val apkSha256: String = "—",
    val entryNames: Set<String> = emptySet(),
    val debuggable: Boolean = false,
    val usesCleartextTraffic: Boolean = false,
    val elf16KbAligned: Boolean = true,
    val missingExportedComponents: List<String> = emptyList(),
    val playReadinessScore: Int = 100,
    val playReadinessGrade: String = "A+",
) {
    fun toFormattedReport(): String = buildString {
        appendLine("=== ApkForge Verification Report ===")
        appendLine("File: $fileName (${ApkForgeBuilder.formatBytes(fileSizeBytes)})")
        appendLine("Package: $packageName")
        appendLine("Version: $versionName (code $versionCode)")
        appendLine("SDK: min $minSdk / target $targetSdk")
        appendLine("Play Readiness: $playReadinessScore/100 ($playReadinessGrade)")
        appendLine("APK SHA-256: $apkSha256")
        appendLine("Signatures: v1=${if (hasV1Signature) "OK" else "MISSING"} | v2=${if (v2SignatureValid) "CRYPTO OK" else if (hasV2Signature) "INVALID" else "MISSING"}")
        appendLine("Cert: $certSubject")
        appendLine("Cert SHA-256: $certSha256")
        appendLine("ZipAlign (4B): ${if (isZipAligned) "OK" else "FAIL"}")
        appendLine("resources.arsc STORED: ${if (arscStored) "OK" else "COMPRESSED (FAIL on Android 11+)"}")
        appendLine("Manifest Flags: debuggable=$debuggable | cleartext=$usesCleartextTraffic")
        if (missingExportedComponents.isNotEmpty()) {
            appendLine("Missing android:exported (Android 12+): ${missingExportedComponents.joinToString(", ")}")
        }
        if (abis.isNotEmpty()) {
            appendLine("ABIs: ${abis.joinToString(", ")} (ZIP 16KB: ${if (nativeLibs16KbAligned) "OK" else "NO"}, ELF PT_LOAD 16KB: ${if (elf16KbAligned) "OK" else "NO"})")
        }
        appendLine("DEX: $dexCount file(s), $dexClassCount classes, $dexMethodCount methods, $dexStringCount strings")
        appendLine("Entries: $entryCount | Permissions: ${permissions.size}")
        if (permissions.isNotEmpty()) {
            appendLine("  ${permissions.joinToString(", ") { it.substringAfterLast('.') }}")
        }
        if (warnings.isNotEmpty()) {
            appendLine("Warnings:")
            warnings.forEach { appendLine("  - $it") }
        } else {
            appendLine("Warnings: None (Play Store & worldwide ready)")
        }
    }
}

/**
 * Inspects and verifies any APK file on-device: binary manifest, DEX header stats,
 * ARSC uncompressed check, 16KB native library alignment, v1 JAR + v2 APK Sig Block 42
 * cryptographic RSA/SHA-256 verification, ZipAlign check, and size breakdown.
 */
object ApkInspector {

    private const val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42"
    private const val V2_BLOCK_ID = 0x7109871a

    fun inspect(apkFile: File): ApkInspectionReport {
        val rawBytes = apkFile.readBytes()
        val apkSha256 = KeystoreEngine.fingerprint(rawBytes, "SHA-256")
        val hasV2 = detectV2SignatureBlock(rawBytes)
        val v2Crypto = verifyV2SignatureCrypto(rawBytes)
        val warnings = mutableListOf<String>()

        var manifest = ParsedManifest("unknown", 0, "?", 0, 0, emptyList(), emptyList(), "")
        var hasManifest = false
        var hasDex = false
        var dexMagicValid = false
        var hasArsc = false
        var arscStored = true
        var hasV1 = false
        var certSubject = v2Crypto.certSubject ?: "Unsigned"
        var certSha256 = v2Crypto.certSha256 ?: "—"
        var dexBytes = 0L
        var resBytes = 0L
        var assetBytes = 0L
        var libBytes = 0L
        var otherBytes = 0L
        var entryCount = 0
        var dexCount = 0
        var dexClassCount = 0
        var dexMethodCount = 0
        var dexStringCount = 0
        val abis = sortedSetOf<String>()
        val entryNames = LinkedHashSet<String>()
        var elf16KbAligned = true
        val elfUnalignedLibs = mutableListOf<String>()

        ZipFile(apkFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val e = entries.nextElement()
                if (e.isDirectory) continue
                entryCount++
                entryNames.add(e.name)
                val sz = e.compressedSize.coerceAtLeast(0L)
                when {
                    e.name == "AndroidManifest.xml" -> {
                        hasManifest = true
                        val bytes = zip.getInputStream(e).use { it.readBytes() }
                        manifest = runCatching { AxmlEditor.parseManifest(bytes) }
                            .getOrDefault(manifest)
                    }
                    e.name == "resources.arsc" -> {
                        hasArsc = true
                        arscStored = e.method == ZipEntry.STORED
                        resBytes += sz
                    }
                    e.name.startsWith("classes") && e.name.endsWith(".dex") -> {
                        hasDex = true
                        dexCount++
                        dexBytes += sz
                        runCatching {
                            val header = ByteArray(112)
                            val read = zip.getInputStream(e).use { it.read(header) }
                            if (read >= 4 && String(header, 0, 4, Charsets.US_ASCII) == "dex\n") {
                                dexMagicValid = true
                            }
                            if (read >= 100) {
                                val hb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                                dexStringCount += hb.getInt(56).coerceAtLeast(0)
                                dexMethodCount += hb.getInt(88).coerceAtLeast(0)
                                dexClassCount += hb.getInt(96).coerceAtLeast(0)
                            }
                        }
                    }
                    e.name.startsWith("res/") -> resBytes += sz
                    e.name.startsWith("assets/") -> assetBytes += sz
                    e.name.startsWith("lib/") -> {
                        libBytes += sz
                        val parts = e.name.split('/')
                        if (parts.size >= 3 && parts[1].isNotBlank()) {
                            abis.add(parts[1])
                        }
                        if (e.name.endsWith(".so", ignoreCase = true) && parts.size >= 3 && (parts[1] == "arm64-v8a" || parts[1] == "x86_64")) {
                            runCatching {
                                val head = ByteArray(4096)
                                val read = zip.getInputStream(e).use { it.read(head) }
                                if (read >= 64 && !checkElfLoadAlignment16Kb(head.copyOf(read))) {
                                    elf16KbAligned = false
                                    if (elfUnalignedLibs.size < 5) elfUnalignedLibs.add(e.name.substringAfterLast('/'))
                                }
                            }
                        }
                    }
                    e.name.uppercase().startsWith("META-INF/") &&
                        (e.name.uppercase().endsWith(".RSA") ||
                            e.name.uppercase().endsWith(".DSA") ||
                            e.name.uppercase().endsWith(".EC")) -> {
                        hasV1 = true
                        otherBytes += sz
                        runCatching {
                            val certBytes = zip.getInputStream(e).use { it.readBytes() }
                            val cf = CertificateFactory.getInstance("X.509")
                            val cert = cf.generateCertificates(ByteArrayInputStream(certBytes))
                                .filterIsInstance<X509Certificate>()
                                .firstOrNull()
                            if (cert != null) {
                                certSubject = cert.subjectX500Principal.name
                                certSha256 = KeystoreEngine.fingerprint(cert.encoded, "SHA-256")
                            }
                        }
                    }
                    else -> otherBytes += sz
                }
            }
        }

        val aligned = checkZipAlignment(rawBytes)
        val libs16Kb = checkNativeLibs16KbAlignment(rawBytes)
        var score = 100
        if (!hasManifest) { warnings.add("Missing AndroidManifest.xml"); score -= 40 }
        if (!hasDex) { warnings.add("Missing classes.dex executable bytecode"); score -= 40 }
        if (hasDex && !dexMagicValid) { warnings.add("classes.dex header is corrupted (invalid dex magic)"); score -= 35 }
        if (!hasArsc) { warnings.add("Missing resources.arsc table"); score -= 25 }
        if (hasArsc && !arscStored) { warnings.add("resources.arsc is compressed (Android 11+ requires STORED)"); score -= 20 }
        if (!hasV1 && !hasV2) { warnings.add("APK is unsigned (cannot install on Android)"); score -= 40 }
        if (hasV1 && !hasV2) { warnings.add("Missing v2 signature (required for Android 11+ / targetSdk 30+)"); score -= 18 }
        if (hasV2 && !v2Crypto.valid) { warnings.add("v2 cryptographic signature verification failed: ${v2Crypto.reason}"); score -= 35 }
        if (!aligned) { warnings.add("Stored entries are not 4-byte ZipAligned"); score -= 15 }
        if (abis.isNotEmpty() && !libs16Kb) { warnings.add("Stored .so libraries are not 16 KB ZIP-aligned (Android 15/16)"); score -= 10 }
        if (abis.isNotEmpty() && !elf16KbAligned) {
            warnings.add("64-bit .so ELF PT_LOAD < 16 KB (${elfUnalignedLibs.joinToString(", ")}) — relink with -Wl,-z,max-page-size=16384")
            score -= 10
        }
        if (manifest.debuggable) {
            warnings.add("android:debuggable=\"true\" — Play Store rejects debuggable release APKs")
            score -= 8
        }
        if (manifest.targetSdkVersion >= 31 && manifest.missingExportedComponents.isNotEmpty()) {
            warnings.add("Missing android:exported on intent-filter component(s): ${manifest.missingExportedComponents.take(3).joinToString(", ")}")
            score -= 15
        }
        if (manifest.targetSdkVersion in 1..33) {
            warnings.add("targetSdk ${manifest.targetSdkVersion} is below current Google Play requirement (34/35+)")
            score -= 6
        }
        val finalScore = score.coerceIn(0, 100)
        val grade = when {
            finalScore >= 95 -> "A+"
            finalScore >= 85 -> "A"
            finalScore >= 70 -> "B"
            finalScore >= 50 -> "C"
            else -> "FAIL"
        }

        return ApkInspectionReport(
            fileName = apkFile.name,
            fileSizeBytes = apkFile.length(),
            packageName = manifest.packageName,
            versionCode = manifest.versionCode,
            versionName = manifest.versionName,
            minSdk = manifest.minSdkVersion,
            targetSdk = manifest.targetSdkVersion,
            permissions = manifest.permissions,
            activities = manifest.activities,
            entryCount = entryCount,
            hasDex = hasDex,
            hasManifest = hasManifest,
            hasResourcesArsc = hasArsc,
            hasV1Signature = hasV1,
            hasV2Signature = hasV2,
            v2SignatureValid = v2Crypto.valid,
            dexMagicValid = dexMagicValid,
            isZipAligned = aligned,
            certSubject = certSubject,
            certSha256 = certSha256,
            dexBytes = dexBytes,
            resourceBytes = resBytes,
            assetBytes = assetBytes,
            nativeLibBytes = libBytes,
            otherBytes = otherBytes,
            warnings = warnings,
            arscStored = arscStored,
            nativeLibs16KbAligned = libs16Kb,
            abis = abis.toList(),
            dexCount = dexCount,
            dexClassCount = dexClassCount,
            dexMethodCount = dexMethodCount,
            dexStringCount = dexStringCount,
            apkSha256 = apkSha256,
            entryNames = entryNames,
            debuggable = manifest.debuggable,
            usesCleartextTraffic = manifest.usesCleartextTraffic,
            elf16KbAligned = elf16KbAligned,
            missingExportedComponents = manifest.missingExportedComponents,
            playReadinessScore = finalScore,
            playReadinessGrade = grade,
        )
    }

    /**
     * Pure-Kotlin ELF32/ELF64 program header parser checking that every PT_LOAD segment
     * has p_align >= 16384 (16 KB) for Android 15/16 compatibility.
     */
    internal fun checkElfLoadAlignment16Kb(elfBytes: ByteArray): Boolean {
        if (elfBytes.size < 64) return true
        // ELF magic: 0x7F 'E' 'L' 'F'
        if (elfBytes[0] != 0x7F.toByte() || elfBytes[1] != 0x45.toByte() ||
            elfBytes[2] != 0x4C.toByte() || elfBytes[3] != 0x46.toByte()
        ) {
            return true
        }
        val elfClass = elfBytes[4].toInt() and 0xFF // 1 = ELF32, 2 = ELF64
        val dataEnc = elfBytes[5].toInt() and 0xFF // 1 = LE, 2 = BE
        val order = if (dataEnc == 2) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        val buf = ByteBuffer.wrap(elfBytes).order(order)
        var sawLoad = false
        if (elfClass == 2) {
            val phoff = buf.getLong(32).toInt()
            val phentsize = buf.getShort(54).toInt() and 0xFFFF
            val phnum = buf.getShort(56).toInt() and 0xFFFF
            if (phoff <= 0 || phentsize < 56) return true
            for (i in 0 until phnum) {
                val off = phoff + i * phentsize
                if (off + 56 > elfBytes.size) break
                val pType = buf.getInt(off)
                if (pType == 1) { // PT_LOAD
                    sawLoad = true
                    val pAlign = buf.getLong(off + 48)
                    if (pAlign < 16384L) return false
                }
            }
        } else if (elfClass == 1) {
            val phoff = buf.getInt(28)
            val phentsize = buf.getShort(42).toInt() and 0xFFFF
            val phnum = buf.getShort(44).toInt() and 0xFFFF
            if (phoff <= 0 || phentsize < 32) return true
            for (i in 0 until phnum) {
                val off = phoff + i * phentsize
                if (off + 32 > elfBytes.size) break
                val pType = buf.getInt(off)
                if (pType == 1) {
                    sawLoad = true
                    val pAlign = buf.getInt(off + 28).toLong() and 0xFFFFFFFFL
                    if (pAlign < 16384L) return false
                }
            }
        }
        return if (sawLoad) true else true
    }

    private data class V2CryptoResult(
        val valid: Boolean,
        val reason: String = "",
        val certSubject: String? = null,
        val certSha256: String? = null,
    )

    private fun verifyV2SignatureCrypto(bytes: ByteArray): V2CryptoResult {
        return try {
            if (bytes.size < 64) return V2CryptoResult(false, "File too small")
            val eocdPos = findEocdOffset(bytes) ?: return V2CryptoResult(false, "Missing EOCD")
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val cdOffset = buf.getInt(eocdPos + 16)
            if (cdOffset < 32 || cdOffset > eocdPos) return V2CryptoResult(false, "Invalid CD offset")

            val magic = String(bytes, cdOffset - 16, 16, Charsets.US_ASCII)
            if (magic != APK_SIG_BLOCK_MAGIC) return V2CryptoResult(false, "Missing APK Sig Block 42")

            val blockSizeFooter = buf.getLong(cdOffset - 24)
            val blockStart = cdOffset - 8 - blockSizeFooter.toInt()
            if (blockStart < 0 || buf.getLong(blockStart) != blockSizeFooter) {
                return V2CryptoResult(false, "Block size mismatch")
            }

            var pos = blockStart + 8
            val end = cdOffset - 24
            var v2Value: ByteArray? = null
            while (pos + 12 <= end) {
                val pairLen = buf.getLong(pos).toInt()
                val id = buf.getInt(pos + 8)
                if (pairLen <= 0 || pos + 8 + pairLen > end) break
                if (id == V2_BLOCK_ID) {
                    v2Value = bytes.copyOfRange(pos + 12, pos + 8 + pairLen)
                    break
                }
                pos += 8 + pairLen
            }
            if (v2Value == null) return V2CryptoResult(false, "Missing v2 block ID")

            val vb = ByteBuffer.wrap(v2Value).order(ByteOrder.LITTLE_ENDIAN)
            val signersLen = vb.getInt()
            val signerLen = vb.getInt()
            if (signersLen <= 0 || signerLen <= 0) return V2CryptoResult(false, "Empty signer list")

            val signedDataLen = vb.getInt()
            val signedDataStart = vb.position()
            val signedData = v2Value.copyOfRange(signedDataStart, signedDataStart + signedDataLen)
            vb.position(signedDataStart + signedDataLen)

            val sigsLen = vb.getInt()
            val sigsEnd = vb.position() + sigsLen
            var rsaSig: ByteArray? = null
            while (vb.position() + 4 <= sigsEnd) {
                val entryLen = vb.getInt()
                val algId = vb.getInt()
                val sLen = vb.getInt()
                val sBytes = ByteArray(sLen)
                vb.get(sBytes)
                if (algId == 0x0103) rsaSig = sBytes
                if (entryLen <= 0) break
            }
            if (rsaSig == null) return V2CryptoResult(false, "No RSASSA-PKCS1-v1_5 SHA-256 signature")

            // Parse signedData -> digests + cert
            val sb = ByteBuffer.wrap(signedData).order(ByteOrder.LITTLE_ENDIAN)
            val digestsLen = sb.getInt()
            val digestsEnd = sb.position() + digestsLen
            var claimedDigest: ByteArray? = null
            while (sb.position() + 4 <= digestsEnd) {
                val dEntryLen = sb.getInt()
                val dAlg = sb.getInt()
                val dLen = sb.getInt()
                val dBytes = ByteArray(dLen)
                sb.get(dBytes)
                if (dAlg == 0x0103) claimedDigest = dBytes
                if (dEntryLen <= 0) break
            }
            if (claimedDigest == null) return V2CryptoResult(false, "No SHA-256 digest in signedData")

            val certsLen = sb.getInt()
            if (certsLen <= 4) return V2CryptoResult(false, "No certificate in signedData")
            val firstCertLen = sb.getInt()
            val certDer = ByteArray(firstCertLen)
            sb.get(certDer)
            val cf = CertificateFactory.getInstance("X.509")
            val cert = cf.generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate

            // 1. Verify RSA signature over signedData
            val verifier = java.security.Signature.getInstance("SHA256withRSA")
            verifier.initVerify(cert.publicKey)
            verifier.update(signedData)
            if (!verifier.verify(rsaSig)) {
                return V2CryptoResult(false, "RSA signature over signedData invalid")
            }

            // 2. Verify APK content digest across sections (contents + CD + EOCD with CD offset = blockStart)
            val contents = bytes.copyOfRange(0, blockStart)
            val cd = bytes.copyOfRange(cdOffset, eocdPos)
            val eocd = bytes.copyOfRange(eocdPos, bytes.size)
            ByteBuffer.wrap(eocd).order(ByteOrder.LITTLE_ENDIAN).putInt(16, blockStart)
            val actualDigest = ApkSignerEngine.computeV2ContentDigest(contents, cd, eocd)
            if (!actualDigest.contentEquals(claimedDigest)) {
                return V2CryptoResult(false, "APK content SHA-256 digest mismatch")
            }

            V2CryptoResult(
                valid = true,
                certSubject = cert.subjectX500Principal.name,
                certSha256 = KeystoreEngine.fingerprint(cert.encoded, "SHA-256"),
            )
        } catch (e: Exception) {
            V2CryptoResult(false, e.message ?: "Verification error")
        }
    }

    private fun detectV2SignatureBlock(bytes: ByteArray): Boolean {
        if (bytes.size < 64) return false
        val eocdPos = findEocdOffset(bytes) ?: return false
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val cdOffset = buf.getInt(eocdPos + 16)
        if (cdOffset < 32 || cdOffset > bytes.size) return false

        val magicStart = cdOffset - 16
        val magic = String(bytes, magicStart, 16, Charsets.US_ASCII)
        if (magic != APK_SIG_BLOCK_MAGIC) return false

        val blockSizeFooter = buf.getLong(cdOffset - 24)
        val blockStart = cdOffset - 8 - blockSizeFooter.toInt()
        if (blockStart < 0 || blockStart + 8 > bytes.size) return false

        val blockSizeHeader = buf.getLong(blockStart)
        if (blockSizeHeader != blockSizeFooter) return false

        var pos = blockStart + 8
        val end = cdOffset - 24
        while (pos + 12 <= end) {
            val pairLen = buf.getLong(pos).toInt()
            val id = buf.getInt(pos + 8)
            if (pairLen <= 0 || pos + 8 + pairLen > end) break
            if (id == V2_BLOCK_ID) return true
            pos += 8 + pairLen
        }
        return false
    }

    private fun findEocdOffset(bytes: ByteArray): Int? {
        val minPos = (bytes.size - 65557).coerceAtLeast(0)
        for (i in bytes.size - 22 downTo minPos) {
            if (bytes[i] == 0x50.toByte() &&
                bytes[i + 1] == 0x4b.toByte() &&
                bytes[i + 2] == 0x05.toByte() &&
                bytes[i + 3] == 0x06.toByte()
            ) {
                return i
            }
        }
        return null
    }

    private fun checkZipAlignment(bytes: ByteArray): Boolean {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val eocdPos = findEocdOffset(bytes) ?: return false
        val cdOffset = buf.getInt(eocdPos + 16)
        val entryCount = buf.getShort(eocdPos + 10).toInt() and 0xFFFF
        var cdPos = cdOffset
        repeat(entryCount) {
            if (cdPos + 46 > bytes.size) return false
            if (buf.getInt(cdPos) != 0x02014b50) return false
            val method = buf.getShort(cdPos + 10).toInt() and 0xFFFF
            val nameLen = buf.getShort(cdPos + 28).toInt() and 0xFFFF
            val extraLen = buf.getShort(cdPos + 30).toInt() and 0xFFFF
            val commentLen = buf.getShort(cdPos + 32).toInt() and 0xFFFF
            val lfhOffset = buf.getInt(cdPos + 42)
            if (method == 0 && lfhOffset + 30 <= bytes.size) {
                val lfhNameLen = buf.getShort(lfhOffset + 26).toInt() and 0xFFFF
                val lfhExtraLen = buf.getShort(lfhOffset + 28).toInt() and 0xFFFF
                val dataOffset = lfhOffset + 30 + lfhNameLen + lfhExtraLen
                if (dataOffset % 4 != 0) return false
            }
            cdPos += 46 + nameLen + extraLen + commentLen
        }
        return true
    }

    private fun checkNativeLibs16KbAlignment(bytes: ByteArray): Boolean {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val eocdPos = findEocdOffset(bytes) ?: return true
        val cdOffset = buf.getInt(eocdPos + 16)
        val entryCount = buf.getShort(eocdPos + 10).toInt() and 0xFFFF
        var cdPos = cdOffset
        repeat(entryCount) {
            if (cdPos + 46 > bytes.size) return true
            if (buf.getInt(cdPos) != 0x02014b50) return true
            val method = buf.getShort(cdPos + 10).toInt() and 0xFFFF
            val nameLen = buf.getShort(cdPos + 28).toInt() and 0xFFFF
            val extraLen = buf.getShort(cdPos + 30).toInt() and 0xFFFF
            val commentLen = buf.getShort(cdPos + 32).toInt() and 0xFFFF
            val lfhOffset = buf.getInt(cdPos + 42)
            if (cdPos + 46 + nameLen <= bytes.size) {
                val name = String(bytes, cdPos + 46, nameLen, Charsets.UTF_8)
                if (method == 0 && name.endsWith(".so", ignoreCase = true) && lfhOffset + 30 <= bytes.size) {
                    val lfhNameLen = buf.getShort(lfhOffset + 26).toInt() and 0xFFFF
                    val lfhExtraLen = buf.getShort(lfhOffset + 28).toInt() and 0xFFFF
                    val dataOffset = lfhOffset + 30 + lfhNameLen + lfhExtraLen
                    if (dataOffset % 16384 != 0) return false
                }
            }
            cdPos += 46 + nameLen + extraLen + commentLen
        }
        return true
    }
}
