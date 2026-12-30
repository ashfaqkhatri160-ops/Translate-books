package com.example.engine

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.Signature
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ApkEntryInput(
    val name: String,
    val data: ByteArray,
    val stored: Boolean = false,
)

/**
 * Complete on-device APK packager, ZipAligner (4-byte + 4096-byte for .so),
 * APK Signature Scheme v1 (JAR MANIFEST.MF / CERT.SF / CERT.RSA) and
 * APK Signature Scheme v2 (`APK Sig Block 42` with RSA-PKCS1-v1_5 SHA-256 0x0103).
 */
object ApkSignerEngine {

    private const val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42"
    private const val APK_SIGNATURE_SCHEME_V2_BLOCK_ID = 0x7109871a
    private const val APK_SIGNATURE_SCHEME_V3_BLOCK_ID = 0xf05368c0.toInt()
    private const val VERITY_PADDING_BLOCK_ID = 0x42726577
    private const val SIG_ALG_RSASSA_PKCS1_V1_5_SHA256 = 0x0103
    private const val CHUNK_SIZE = 1024 * 1024 // 1 MiB

    private const val LOCAL_FILE_HEADER_SIG = 0x04034b50
    private const val CENTRAL_DIR_HEADER_SIG = 0x02014b50
    private const val EOCD_SIG = 0x06054b50

    /**
     * Packages entries, applies v1 JAR signature, writes 4-byte/4KB ZipAligned ZIP,
     * and injects a real APK Signature Scheme v2 Signing Block.
     */
    fun buildAndSignApk(
        entries: List<ApkEntryInput>,
        credentials: SigningCredentials,
        outputFile: File,
    ) {
        // 1. Normalize paths, guard against Zip-Slip, and strip any previous META-INF signatures
        val cleanEntries = entries
            .mapNotNull { e ->
                val norm = e.name.replace('\\', '/').trimStart('/')
                if (norm.isBlank() || norm.contains("..") || norm.endsWith("/")) null
                else e.copy(name = norm)
            }
            .filter { e ->
                val upper = e.name.uppercase()
                !upper.startsWith("META-INF/") ||
                    !(upper.endsWith(".SF") || upper.endsWith(".RSA") || upper.endsWith(".DSA") ||
                        upper.endsWith(".EC") || upper == "META-INF/MANIFEST.MF")
            }
            .distinctBy { it.name }
            .sortedBy { it.name }

        require(cleanEntries.size + 3 <= 65535) {
            "APK exceeds standard ZIP 65,535 entry limit (${cleanEntries.size} entries)."
        }

        // 2. Build APK v1 JAR signature files
        val v1Entries = createV1SignatureEntries(cleanEntries, credentials)
        val allEntries = cleanEntries + v1Entries

        // 3. Build 4-byte / 4096-byte ZipAligned unsigned+v1 ZIP byte structure
        val aligned = buildAlignedZipParts(allEntries)

        // 4. Compute exact APK Signature Scheme v2 digests & signature
        val v2Block = buildV2SigningBlock(
            contents = aligned.contents,
            centralDirectory = aligned.centralDirectory,
            eocd = aligned.eocd,
            credentials = credentials,
        )

        // 5. Patch EOCD central directory offset to account for injected APK Signing Block
        val patchedEocd = aligned.eocd.copyOf()
        val newCdOffset = aligned.contents.size + v2Block.size
        ByteBuffer.wrap(patchedEocd).order(ByteOrder.LITTLE_ENDIAN).putInt(16, newCdOffset)

        // 6. Write final signed APK
        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { fos ->
            fos.write(aligned.contents)
            fos.write(v2Block)
            fos.write(aligned.centralDirectory)
            fos.write(patchedEocd)
        }
    }

    private fun createV1SignatureEntries(
        entries: List<ApkEntryInput>,
        credentials: SigningCredentials,
    ): List<ApkEntryInput> {
        val manifestSections = LinkedHashMap<String, String>()
        val manifestBuf = StringBuilder()
        manifestBuf.append("Manifest-Version: 1.0\r\n")
        manifestBuf.append("Created-By: ApkForge Engine 1.0\r\n")
        manifestBuf.append("\r\n")

        for (entry in entries) {
            val digestB64 = sha256Base64(entry.data)
            val section = buildString {
                append(wrapManifestLine72("Name: ${entry.name}"))
                append(wrapManifestLine72("SHA-256-Digest: $digestB64"))
                append("\r\n")
            }
            manifestSections[entry.name] = section
            manifestBuf.append(section)
        }

        val manifestBytes = manifestBuf.toString().toByteArray(Charsets.UTF_8)

        val sfBuf = StringBuilder()
        sfBuf.append("Signature-Version: 1.0\r\n")
        sfBuf.append("Created-By: ApkForge Engine 1.0\r\n")
        sfBuf.append(wrapManifestLine72("SHA-256-Digest-Manifest: ${sha256Base64(manifestBytes)}"))
        sfBuf.append("X-Android-APK-Signed: 2\r\n")
        sfBuf.append("\r\n")

        for ((name, section) in manifestSections) {
            val secDigest = sha256Base64(section.toByteArray(Charsets.UTF_8))
            sfBuf.append(wrapManifestLine72("Name: $name"))
            sfBuf.append(wrapManifestLine72("SHA-256-Digest: $secDigest"))
            sfBuf.append("\r\n")
        }

        val sfBytes = sfBuf.toString().toByteArray(Charsets.UTF_8)
        val rsaBytes = DerEncoder.buildPkcs7SignedData(
            cert = credentials.certificate,
            privateKey = credentials.privateKey,
            contentToSign = sfBytes,
        )

        return listOf(
            ApkEntryInput("META-INF/MANIFEST.MF", manifestBytes, stored = false),
            ApkEntryInput("META-INF/CERT.SF", sfBytes, stored = false),
            ApkEntryInput("META-INF/CERT.RSA", rsaBytes, stored = false),
        )
    }

    private data class AlignedZipParts(
        val contents: ByteArray,
        val centralDirectory: ByteArray,
        val eocd: ByteArray,
    )

    private fun buildAlignedZipParts(entries: List<ApkEntryInput>): AlignedZipParts {
        val contentsOut = ByteArrayOutputStream()
        val cdOut = ByteArrayOutputStream()

        for (entry in entries) {
            val nameBytes = entry.name.toByteArray(Charsets.UTF_8)
            val crc = CRC32().apply { update(entry.data) }.value

            val method: Int
            val compressedData: ByteArray
            if (entry.stored) {
                method = ZipEntry.STORED
                compressedData = entry.data
            } else {
                val deflated = deflateRaw(entry.data)
                if (deflated.size < entry.data.size) {
                    method = ZipEntry.DEFLATED
                    compressedData = deflated
                } else {
                    method = ZipEntry.STORED
                    compressedData = entry.data
                }
            }

            // Compute ZipAlign padding for STORED entries (16384 for Android 15/16 16KB .so page size, 4 for others)
            val alignment = when {
                method != ZipEntry.STORED -> 1
                entry.name.endsWith(".so", ignoreCase = true) -> 16384
                else -> 4
            }

            val localHeaderOffset = contentsOut.size()
            val headerWithoutExtra = 30 + nameBytes.size
            val extraPad = if (alignment > 1) {
                val dataPos = localHeaderOffset + headerWithoutExtra
                val rem = dataPos % alignment
                if (rem == 0) 0 else alignment - rem
            } else {
                0
            }
            val extraBytes = ByteArray(extraPad)

            // Write Local File Header
            val lfh = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN)
            lfh.putInt(LOCAL_FILE_HEADER_SIG)
            lfh.putShort(20) // version needed
            lfh.putShort(0x0800.toShort()) // UTF-8 flag
            lfh.putShort(method.toShort())
            lfh.putShort(0) // mod time
            lfh.putShort(0x5421.toShort()) // mod date (2022-01-01)
            lfh.putInt(crc.toInt())
            lfh.putInt(compressedData.size)
            lfh.putInt(entry.data.size)
            lfh.putShort(nameBytes.size.toShort())
            lfh.putShort(extraBytes.size.toShort())
            contentsOut.write(lfh.array())
            contentsOut.write(nameBytes)
            contentsOut.write(extraBytes)
            contentsOut.write(compressedData)

            // Write Central Directory Header
            val cdh = ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN)
            cdh.putInt(CENTRAL_DIR_HEADER_SIG)
            cdh.putShort(20) // version made by
            cdh.putShort(20) // version needed
            cdh.putShort(0x0800.toShort()) // UTF-8 flag
            cdh.putShort(method.toShort())
            cdh.putShort(0) // mod time
            cdh.putShort(0x5421.toShort()) // mod date
            cdh.putInt(crc.toInt())
            cdh.putInt(compressedData.size)
            cdh.putInt(entry.data.size)
            cdh.putShort(nameBytes.size.toShort())
            cdh.putShort(0) // extra len
            cdh.putShort(0) // comment len
            cdh.putShort(0) // disk start
            cdh.putShort(0) // internal attrs
            cdh.putInt(0) // external attrs
            cdh.putInt(localHeaderOffset)
            cdOut.write(cdh.array())
            cdOut.write(nameBytes)
        }

        val contents = contentsOut.toByteArray()
        val cd = cdOut.toByteArray()

        val eocd = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
        eocd.putInt(EOCD_SIG)
        eocd.putShort(0)
        eocd.putShort(0)
        eocd.putShort(entries.size.toShort())
        eocd.putShort(entries.size.toShort())
        eocd.putInt(cd.size)
        eocd.putInt(contents.size) // will be patched after APK Signing Block insertion
        eocd.putShort(0)

        return AlignedZipParts(contents, cd, eocd.array())
    }

    private fun buildV2SigningBlock(
        contents: ByteArray,
        centralDirectory: ByteArray,
        eocd: ByteArray,
        credentials: SigningCredentials,
    ): ByteArray {
        // Compute APK v2 top-level content digest with EOCD's CD offset set to contents.size
        val eocdForDigest = eocd.copyOf()
        ByteBuffer.wrap(eocdForDigest).order(ByteOrder.LITTLE_ENDIAN).putInt(16, contents.size)
        val digestBytes = computeV2ContentDigest(contents, centralDirectory, eocdForDigest)

        val certDer = credentials.certificate.encoded
        val pubKeyDer = credentials.certificate.publicKey.encoded

        // signedData = digests + certificates + additionalAttributes
        val digestEntry = lengthPrefixed(
            ByteBuffer.allocate(4 + 4 + digestBytes.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(SIG_ALG_RSASSA_PKCS1_V1_5_SHA256)
                .putInt(digestBytes.size)
                .put(digestBytes)
                .array()
        )
        val digests = lengthPrefixed(digestEntry)
        val certs = lengthPrefixed(lengthPrefixed(certDer))
        val attrs = lengthPrefixed(ByteArray(0))

        val signedDataBytes = concat(digests, certs, attrs)

        // Sign signedDataBytes with RSASSA-PKCS1-v1_5 SHA-256
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(credentials.privateKey)
        signer.update(signedDataBytes)
        val signatureBytes = signer.sign()

        val sigEntry = lengthPrefixed(
            ByteBuffer.allocate(4 + 4 + signatureBytes.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(SIG_ALG_RSASSA_PKCS1_V1_5_SHA256)
                .putInt(signatureBytes.size)
                .put(signatureBytes)
                .array()
        )
        val signatures = lengthPrefixed(sigEntry)
        val signerStruct = concat(
            lengthPrefixed(signedDataBytes),
            signatures,
            lengthPrefixed(pubKeyDer),
        )
        val v2SchemeValue = lengthPrefixed(lengthPrefixed(signerStruct))

        // Build ID-value pair for v2 scheme
        val v2Pair = ByteBuffer.allocate(8 + 4 + v2SchemeValue.size).order(ByteOrder.LITTLE_ENDIAN)
            .putLong((4 + v2SchemeValue.size).toLong())
            .putInt(APK_SIGNATURE_SCHEME_V2_BLOCK_ID)
            .put(v2SchemeValue)
            .array()

        // Build real APK Signature Scheme v3 block (Android 9+ / API 28+, supports key rotation spec)
        val v3SignedData = concat(
            digests,
            certs,
            ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(28).putInt(Int.MAX_VALUE).array(),
            attrs,
        )
        val v3Signer = Signature.getInstance("SHA256withRSA")
        v3Signer.initSign(credentials.privateKey)
        v3Signer.update(v3SignedData)
        val v3SigBytes = v3Signer.sign()
        val v3SigEntry = lengthPrefixed(
            ByteBuffer.allocate(4 + 4 + v3SigBytes.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(SIG_ALG_RSASSA_PKCS1_V1_5_SHA256)
                .putInt(v3SigBytes.size)
                .put(v3SigBytes)
                .array()
        )
        val v3SignerStruct = concat(
            lengthPrefixed(v3SignedData),
            ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(28).putInt(Int.MAX_VALUE).array(),
            lengthPrefixed(v3SigEntry),
            lengthPrefixed(pubKeyDer),
        )
        val v3SchemeValue = lengthPrefixed(lengthPrefixed(v3SignerStruct))
        val v3Pair = ByteBuffer.allocate(8 + 4 + v3SchemeValue.size).order(ByteOrder.LITTLE_ENDIAN)
            .putLong((4 + v3SchemeValue.size).toLong())
            .putInt(APK_SIGNATURE_SCHEME_V3_BLOCK_ID)
            .put(v3SchemeValue)
            .array()

        // Ensure total APK Signing Block size is an exact multiple of 4096 bytes per Android spec
        val rawSize = 8 + v2Pair.size + v3Pair.size + 8 + 16
        val rem = rawSize % 4096
        val paddingPair = if (rem != 0) {
            var need = 4096 - rem
            if (need < 12) need += 4096
            val padValLen = need - 12
            ByteBuffer.allocate(8 + 4 + padValLen).order(ByteOrder.LITTLE_ENDIAN)
                .putLong((4 + padValLen).toLong())
                .putInt(VERITY_PADDING_BLOCK_ID)
                .put(ByteArray(padValLen))
                .array()
        } else {
            ByteArray(0)
        }

        val pairs = concat(v2Pair, v3Pair, paddingPair)
        val sizeOfBlock = (pairs.size + 8 + 16).toLong()

        val block = ByteBuffer.allocate(8 + pairs.size + 8 + 16).order(ByteOrder.LITTLE_ENDIAN)
        block.putLong(sizeOfBlock)
        block.put(pairs)
        block.putLong(sizeOfBlock)
        block.put(APK_SIG_BLOCK_MAGIC.toByteArray(Charsets.US_ASCII))
        return block.array()
    }

    internal fun computeV2ContentDigest(vararg sections: ByteArray): ByteArray {
        val chunkDigests = mutableListOf<ByteArray>()
        val md = MessageDigest.getInstance("SHA-256")
        val prefix = ByteArray(5)
        prefix[0] = 0xa5.toByte()

        for (section in sections) {
            var offset = 0
            while (offset < section.size) {
                val chunkLen = minOf(CHUNK_SIZE, section.size - offset)
                md.reset()
                ByteBuffer.wrap(prefix).order(ByteOrder.LITTLE_ENDIAN).putInt(1, chunkLen)
                md.update(prefix)
                md.update(section, offset, chunkLen)
                chunkDigests.add(md.digest())
                offset += chunkLen
            }
        }

        md.reset()
        val topPrefix = ByteArray(5)
        topPrefix[0] = 0x5a.toByte()
        ByteBuffer.wrap(topPrefix).order(ByteOrder.LITTLE_ENDIAN).putInt(1, chunkDigests.size)
        md.update(topPrefix)
        for (cd in chunkDigests) {
            md.update(cd)
        }
        return md.digest()
    }

    private fun lengthPrefixed(data: ByteArray): ByteArray {
        return ByteBuffer.allocate(4 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(data.size)
            .put(data)
            .array()
    }

    private fun deflateRaw(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArrayOutputStream(data.size)
        val buf = ByteArray(8192)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            out.write(buf, 0, count)
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun sha256Base64(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        return try {
            Base64.encodeToString(digest, Base64.NO_WRAP)
        } catch (_: Throwable) {
            // JVM unit test fallback
            java.util.Base64.getEncoder().encodeToString(digest)
        }
    }

    private fun concat(vararg arrays: ByteArray): ByteArray {
        var total = 0
        for (a in arrays) total += a.size
        val result = ByteArray(total)
        var pos = 0
        for (a in arrays) {
            System.arraycopy(a, 0, result, pos, a.size)
            pos += a.size
        }
        return result
    }

    /**
     * Folds a JAR MANIFEST.MF / CERT.SF header line to <= 72 UTF-8 bytes per the JAR specification
     * (continuation lines start with a single space, never splitting a UTF-8 multibyte codepoint).
     */
    internal fun wrapManifestLine72(line: String): String {
        val utf8 = line.toByteArray(Charsets.UTF_8)
        if (utf8.size <= 70) return "$line\r\n"
        val out = StringBuilder(line.length + 16)
        var lineBytes = 0
        var isFirstLine = true
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val chStr = String(Character.toChars(cp))
            val chBytes = chStr.toByteArray(Charsets.UTF_8).size
            val limit = if (isFirstLine) 70 else 69
            if (lineBytes + chBytes > limit) {
                out.append("\r\n ")
                lineBytes = 0
                isFirstLine = false
            }
            out.append(chStr)
            lineBytes += chBytes
            i += Character.charCount(cp)
        }
        out.append("\r\n")
        return out.toString()
    }

    /**
     * Convenience helper for writing a standard ZIP archive (used for exporting repaired Android projects
     * and sample ZIPs) with Zip-Slip and duplicate-entry protection.
     */
    fun writeStandardZip(entries: List<Pair<String, ByteArray>>, outputFile: File) {
        outputFile.parentFile?.mkdirs()
        val seen = HashSet<String>()
        ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
            for ((rawPath, content) in entries) {
                val norm = rawPath.replace('\\', '/').trimStart('/')
                if (norm.isBlank() || norm.contains("..") || norm.endsWith("/")) continue
                if (!seen.add(norm)) continue
                val entry = ZipEntry(norm)
                zos.putNextEntry(entry)
                zos.write(content)
                zos.closeEntry()
            }
        }
    }
}
