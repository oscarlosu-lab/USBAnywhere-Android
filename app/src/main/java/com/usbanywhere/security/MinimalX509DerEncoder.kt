package com.usbanywhere.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Clean-room ASN.1 DER encoder for minimal self-signed X.509v3 ECDSA P-256 leaf certificates.
 * Uses only platform JCA classes (no external crypto dependencies).
 *
 * Signature algorithm: ecdsa-with-SHA256 (RFC 5758 — AlgorithmIdentifier omits NULL parameters).
 */
object MinimalX509DerEncoder {
    private val OID_ECDSA_WITH_SHA256 = intArrayOf(1, 2, 840, 10045, 4, 3, 2)
    private val OID_COMMON_NAME = intArrayOf(2, 5, 4, 3)
    private val OID_BASIC_CONSTRAINTS = intArrayOf(2, 5, 29, 19)
    private val OID_KEY_USAGE = intArrayOf(2, 5, 29, 15)
    private val OID_EXT_KEY_USAGE = intArrayOf(2, 5, 29, 37)

    const val SERVER_AUTH_OID = "1.3.6.1.5.5.7.3.1"
    const val CLIENT_AUTH_OID = "1.3.6.1.5.5.7.3.2"

    fun issueSelfSignedLeaf(
        privateKey: PrivateKey,
        publicKey: PublicKey,
        commonName: String,
        ekuOid: String,
        notBefore: Date,
        notAfter: Date,
        serialNumber: BigInteger? = null
    ): X509Certificate {
        val serial = (serialNumber ?: BigInteger(159, SecureRandom()).setBit(158)).abs().let {
            if (it == BigInteger.ZERO) BigInteger.ONE else it
        }
        val sigAlgId = derSequence(derOid(OID_ECDSA_WITH_SHA256))
        val name = derNameCn(commonName)
        val validity = derSequence(derTime(notBefore), derTime(notAfter))
        val spki = publicKey.encoded
        val ekuInts = ekuOid.split('.').map { it.toInt() }.toIntArray()

        val extBasicConstraints = derExtension(OID_BASIC_CONSTRAINTS, critical = true, value = derSequence())
        val extKeyUsage = derExtension(OID_KEY_USAGE, critical = true, value = derBitString(byteArrayOf(0x80.toByte()), unusedBits = 7))
        val extEku = derExtension(OID_EXT_KEY_USAGE, critical = false, value = derSequence(derOid(ekuInts)))

        val extensions = derTagged(0xA3, derSequence(extBasicConstraints, extKeyUsage, extEku))

        val tbs = derSequence(
            derTagged(0xA0, derInteger(BigInteger.valueOf(2))), // v3
            derInteger(serial),
            sigAlgId,
            name, // issuer
            validity,
            name, // subject
            spki,
            extensions
        )

        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(privateKey)
            update(tbs)
            sign()
        }

        val certDer = derSequence(
            tbs,
            sigAlgId,
            derBitString(sig, unusedBits = 0)
        )

        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
        cert.verify(publicKey)
        return cert
    }

    private fun derNameCn(cn: String): ByteArray {
        val atv = derSequence(derOid(OID_COMMON_NAME), derUtf8String(cn))
        val rdn = derSet(atv)
        return derSequence(rdn)
    }

    private fun derExtension(oid: IntArray, critical: Boolean, value: ByteArray): ByteArray {
        val parts = mutableListOf<ByteArray>()
        parts += derOid(oid)
        if (critical) parts += derBoolean(true)
        parts += derOctetString(value)
        return derSequence(*parts.toTypedArray())
    }

    private fun derTime(date: Date): ByteArray {
        val utc = TimeZone.getTimeZone("UTC")
        val yearFmt = SimpleDateFormat("yyyy", Locale.US).apply { timeZone = utc }
        val year = yearFmt.format(date).toInt()
        return if (year < 2050) {
            val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = utc }
            derTlv(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII))
        } else {
            val fmt = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply { timeZone = utc }
            derTlv(0x18, fmt.format(date).toByteArray(Charsets.US_ASCII))
        }
    }

    private fun derSequence(vararg elements: ByteArray): ByteArray = derTlv(0x30, concat(*elements))
    private fun derSet(vararg elements: ByteArray): ByteArray = derTlv(0x31, concat(*elements))
    private fun derTagged(tag: Int, content: ByteArray): ByteArray = derTlv(tag, content)
    private fun derOctetString(content: ByteArray): ByteArray = derTlv(0x04, content)
    private fun derUtf8String(text: String): ByteArray = derTlv(0x0C, text.toByteArray(Charsets.UTF_8))
    private fun derBoolean(value: Boolean): ByteArray = derTlv(0x01, byteArrayOf(if (value) 0xFF.toByte() else 0x00))

    private fun derInteger(value: BigInteger): ByteArray {
        var bytes = value.toByteArray()
        // BigInteger.toByteArray() already guarantees minimal two's-complement with leading 0x00 when sign bit is set.
        if (bytes.isEmpty()) bytes = byteArrayOf(0)
        return derTlv(0x02, bytes)
    }

    private fun derBitString(bytes: ByteArray, unusedBits: Int): ByteArray {
        val body = ByteArray(bytes.size + 1)
        body[0] = (unusedBits and 0xFF).toByte()
        System.arraycopy(bytes, 0, body, 1, bytes.size)
        return derTlv(0x03, body)
    }

    private fun derOid(arcs: IntArray): ByteArray {
        require(arcs.size >= 2) { "OID requires at least 2 arcs" }
        val out = ByteArrayOutputStream()
        out.write(arcs[0] * 40 + arcs[1])
        for (i in 2 until arcs.size) {
            writeBase128(out, arcs[i])
        }
        return derTlv(0x06, out.toByteArray())
    }

    private fun writeBase128(out: ByteArrayOutputStream, value: Int) {
        require(value >= 0) { "OID arc must be non-negative" }
        val buf = IntArray(6)
        var n = 0
        var v = value
        buf[n++] = v and 0x7F
        v = v ushr 7
        while (v > 0) {
            buf[n++] = (v and 0x7F) or 0x80
            v = v ushr 7
        }
        for (i in n - 1 downTo 0) {
            out.write(buf[i])
        }
    }

    private fun derTlv(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        when {
            len < 0x80 -> out.write(len)
            len <= 0xFF -> {
                out.write(0x81)
                out.write(len)
            }
            len <= 0xFFFF -> {
                out.write(0x82)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x83)
                out.write((len ushr 16) and 0xFF)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (p in parts) out.write(p)
        return out.toByteArray()
    }
}
