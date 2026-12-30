package com.example.engine

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure-Kotlin ASN.1 DER encoder for generating real RFC 5280 X.509 v3 self-signed
 * certificates and PKCS#7 / CMS SignedData blocks (for APK Signature Scheme v1)
 * with zero third-party crypto bloat.
 */
object DerEncoder {

    private val OID_RSA_ENCRYPTION = oid(1, 2, 840, 113549, 1, 1, 1)
    private val OID_SHA256_WITH_RSA = oid(1, 2, 840, 113549, 1, 1, 11)
    private val OID_SHA256 = oid(2, 16, 840, 1, 101, 3, 4, 2, 1)
    private val OID_PKCS7_DATA = oid(1, 2, 840, 113549, 1, 7, 1)
    private val OID_PKCS7_SIGNED_DATA = oid(1, 2, 840, 113549, 1, 7, 2)

    private val OID_CN = oid(2, 5, 4, 3)
    private val OID_C = oid(2, 5, 4, 6)
    private val OID_L = oid(2, 5, 4, 7)
    private val OID_ST = oid(2, 5, 4, 8)
    private val OID_O = oid(2, 5, 4, 10)
    private val OID_OU = oid(2, 5, 4, 11)

    private val OID_BASIC_CONSTRAINTS = oid(2, 5, 29, 19)
    private val OID_KEY_USAGE = oid(2, 5, 29, 15)

    fun tag(tagByte: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tagByte)
        writeLength(out, content.size)
        out.write(content)
        return out.toByteArray()
    }

    private fun writeLength(out: ByteArrayOutputStream, len: Int) {
        if (len < 128) {
            out.write(len)
        } else {
            val bytes = mutableListOf<Int>()
            var n = len
            while (n > 0) {
                bytes.add(n and 0xFF)
                n = n ushr 8
            }
            out.write(0x80 or bytes.size)
            for (i in bytes.size - 1 downTo 0) {
                out.write(bytes[i])
            }
        }
    }

    fun sequence(vararg items: ByteArray): ByteArray = tag(0x30, concat(*items))
    fun set(vararg items: ByteArray): ByteArray = tag(0x31, concat(*items))
    fun explicit(num: Int, content: ByteArray): ByteArray = tag(0xA0 or num, content)
    fun implicitConstructed(num: Int, content: ByteArray): ByteArray = tag(0xA0 or num, content)
    fun octetString(data: ByteArray): ByteArray = tag(0x04, data)
    fun utf8String(s: String): ByteArray = tag(0x0C, s.toByteArray(Charsets.UTF_8))
    fun printableString(s: String): ByteArray = tag(0x13, s.toByteArray(Charsets.US_ASCII))
    fun nullValue(): ByteArray = byteArrayOf(0x05, 0x00)
    fun booleanTrue(): ByteArray = byteArrayOf(0x01, 0x01, 0xFF.toByte())

    fun integer(value: BigInteger): ByteArray = tag(0x02, value.toByteArray())
    fun integer(value: Long): ByteArray = integer(BigInteger.valueOf(value))

    fun bitString(data: ByteArray, unusedBits: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(unusedBits)
        out.write(data)
        return tag(0x03, out.toByteArray())
    }

    fun oid(vararg arcs: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(arcs[0] * 40 + arcs[1])
        for (i in 2 until arcs.size) {
            encodeBase128(out, arcs[i])
        }
        return tag(0x06, out.toByteArray())
    }

    private fun encodeBase128(out: ByteArrayOutputStream, value: Int) {
        if (value == 0) {
            out.write(0)
            return
        }
        val tmp = IntArray(5)
        var n = value
        var idx = 0
        while (n > 0) {
            tmp[idx++] = n and 0x7F
            n = n ushr 7
        }
        for (i in idx - 1 downTo 0) {
            out.write(if (i > 0) tmp[i] or 0x80 else tmp[i])
        }
    }

    private fun derTime(date: Date): ByteArray {
        val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.time = date
        val year = cal.get(java.util.Calendar.YEAR)
        return if (year in 1950..2049) {
            val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            tag(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII)) // UTCTime
        } else {
            val fmt = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            tag(0x18, fmt.format(date).toByteArray(Charsets.US_ASCII)) // GeneralizedTime
        }
    }

    fun concat(vararg arrays: ByteArray): ByteArray {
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

    private fun buildRdn(attrOid: ByteArray, value: String, printable: Boolean = false): ByteArray {
        val str = if (printable) printableString(value) else utf8String(value)
        return set(sequence(attrOid, str))
    }

    private fun buildName(
        commonName: String,
        orgUnit: String,
        org: String,
        locality: String,
        state: String,
        country: String,
    ): ByteArray {
        val rdns = mutableListOf<ByteArray>()
        if (country.isNotBlank()) rdns.add(buildRdn(OID_C, country.take(2).uppercase(Locale.US), printable = true))
        if (state.isNotBlank()) rdns.add(buildRdn(OID_ST, state))
        if (locality.isNotBlank()) rdns.add(buildRdn(OID_L, locality))
        if (org.isNotBlank()) rdns.add(buildRdn(OID_O, org))
        if (orgUnit.isNotBlank()) rdns.add(buildRdn(OID_OU, orgUnit))
        rdns.add(buildRdn(OID_CN, commonName.ifBlank { "ApkForge User" }))
        return sequence(*rdns.toTypedArray())
    }

    /**
     * Generates a genuine RFC 5280 X.509 v3 self-signed certificate signed with SHA256withRSA.
     */
    fun generateSelfSignedX509Certificate(
        publicKey: PublicKey,
        privateKey: PrivateKey,
        commonName: String,
        orgUnit: String = "",
        org: String = "",
        locality: String = "",
        state: String = "",
        country: String = "US",
        validityYears: Int = 25,
        serialNumber: BigInteger = BigInteger(63, java.security.SecureRandom()).add(BigInteger.ONE),
    ): X509Certificate {
        val now = System.currentTimeMillis() - 60_000L // small backdate for clock skew
        val notBefore = Date(now)
        val notAfter = Date(now + validityYears.toLong() * 365L * 24L * 60L * 60L * 1000L)

        val version = explicit(0, integer(2)) // v3
        val serial = integer(serialNumber)
        val sigAlg = sequence(OID_SHA256_WITH_RSA, nullValue())
        val dn = buildName(commonName, orgUnit, org, locality, state, country)
        val validity = sequence(derTime(notBefore), derTime(notAfter))
        val spki = publicKey.encoded

        // Extensions: BasicConstraints (CA:false) + KeyUsage (digitalSignature)
        val basicConstraintsExt = sequence(
            OID_BASIC_CONSTRAINTS,
            octetString(sequence()) // empty SEQUENCE = CA:FALSE
        )
        // digitalSignature bit (bit 0 = 0x80, 7 unused bits)
        val keyUsageExt = sequence(
            OID_KEY_USAGE,
            booleanTrue(),
            octetString(bitString(byteArrayOf(0x80.toByte()), unusedBits = 7))
        )
        val extensions = explicit(3, sequence(basicConstraintsExt, keyUsageExt))

        val tbsCertificate = sequence(version, serial, sigAlg, dn, validity, dn, spki, extensions)

        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(privateKey)
        signer.update(tbsCertificate)
        val signatureBytes = signer.sign()

        val certDer = sequence(
            tbsCertificate,
            sigAlg,
            bitString(signatureBytes, unusedBits = 0)
        )

        val cf = CertificateFactory.getInstance("X.509")
        return cf.generateCertificate(certDer.inputStream()) as X509Certificate
    }

    /**
     * Generates a genuine PKCS#7 / CMS SignedData signature block (`META-INF/CERT.RSA`)
     * for APK Signature Scheme v1 JAR signing.
     */
    fun buildPkcs7SignedData(
        cert: X509Certificate,
        privateKey: PrivateKey,
        contentToSign: ByteArray,
    ): ByteArray {
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(privateKey)
        signer.update(contentToSign)
        val signatureBytes = signer.sign()

        val sha256AlgId = sequence(OID_SHA256, nullValue())
        val rsaAlgId = sequence(OID_RSA_ENCRYPTION, nullValue())

        val digestAlgorithms = set(sha256AlgId)
        val contentInfo = sequence(OID_PKCS7_DATA)
        val certificates = implicitConstructed(0, cert.encoded)

        val issuerAndSerial = sequence(
            cert.issuerX500Principal.encoded,
            integer(cert.serialNumber)
        )

        val signerInfo = sequence(
            integer(1),
            issuerAndSerial,
            sha256AlgId,
            rsaAlgId,
            octetString(signatureBytes)
        )

        val signedData = sequence(
            integer(1),
            digestAlgorithms,
            contentInfo,
            certificates,
            set(signerInfo)
        )

        return sequence(
            OID_PKCS7_SIGNED_DATA,
            explicit(0, signedData)
        )
    }
}
