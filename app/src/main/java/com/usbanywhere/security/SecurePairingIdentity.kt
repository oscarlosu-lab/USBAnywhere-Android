package com.usbanywhere.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.Locale

data class ServerIdentity(
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
    val pinSha256: String
)

object PinFormatter {
    fun normalizePin(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
            .replace(" ", "")
            .replace(":", "")
            .replace("-", "")
            .lowercase(Locale.US)
        if (cleaned.length != 64) return null
        if (!cleaned.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return cleaned
    }

    fun formatPin(hex: String): String {
        val norm = normalizePin(hex) ?: hex.trim().lowercase(Locale.US)
        return norm.chunked(4).joinToString(" ")
    }

    fun shortPreview(hex: String): String {
        val norm = normalizePin(hex) ?: hex.trim().lowercase(Locale.US)
        return if (norm.length >= 12) norm.substring(0, 12) else norm
    }
}

object LeafCertificateVerifier {
    const val SERVER_AUTH_OID = MinimalX509DerEncoder.SERVER_AUTH_OID
    const val CLIENT_AUTH_OID = MinimalX509DerEncoder.CLIENT_AUTH_OID
    private const val ECDSA_WITH_SHA256_OID = "1.2.840.10045.4.3.2"

    fun computeSha256Pin(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
    }

    /**
     * Validates a self-signed ECDSA P-256 leaf certificate against a set of allowed SHA-256 pins.
     * Returns the matched normalized 64-hex pin on success, or null if any check fails.
     */
    fun verify(
        cert: X509Certificate?,
        allowedPins: Set<String>,
        requiredEkuOid: String,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        if (cert == null || allowedPins.isEmpty()) return null
        val actualPin = try {
            computeSha256Pin(cert)
        } catch (_: Exception) {
            return null
        }

        val actualBytes = actualPin.toByteArray(StandardCharsets.US_ASCII)
        var matchedPin: String? = null
        for (raw in allowedPins) {
            val expected = PinFormatter.normalizePin(raw) ?: continue
            val expectedBytes = expected.toByteArray(StandardCharsets.US_ASCII)
            if (MessageDigest.isEqual(actualBytes, expectedBytes)) {
                matchedPin = expected
            }
        }
        if (matchedPin == null) return null

        val now = Date(nowMs)
        if (now.before(cert.notBefore) || !now.before(cert.notAfter)) return null
        if (cert.subjectX500Principal != cert.issuerX500Principal) return null
        if (cert.basicConstraints != -1) return null
        if (cert.sigAlgOID != ECDSA_WITH_SHA256_OID) return null

        val pub = cert.publicKey as? ECPublicKey ?: return null
        if (pub.params.curve.field.fieldSize != 256) return null

        val ku = cert.keyUsage
        if (ku != null && (ku.isEmpty() || !ku[0])) return null

        val eku = try {
            cert.extendedKeyUsage
        } catch (_: Exception) {
            return null
        }
        if (eku == null || eku.size != 1 || eku[0] != requiredEkuOid) return null

        return try {
            cert.verify(pub)
            matchedPin
        } catch (_: Exception) {
            null
        }
    }
}

class AndroidServerIdentityStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "usbanywhere.mtls.server.v1"
        private const val PREFS_NAME = "usbanywhere_secure_pairing"
        private const val KEY_CERT_DER = "server_leaf_der_b64"
        private const val KEY_SECURE_ONLY = "secure_only_enabled"
        private const val KEY_APPROVED_PINS = "approved_client_pins"
        private const val VALIDITY_MS = 3L * 365L * 86_400_000L
    }

    private fun openKeyStore(): KeyStore =
        KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }

    fun isSecureOnlyEnabled(): Boolean = prefs.getBoolean(KEY_SECURE_ONLY, false)

    fun setSecureOnlyEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SECURE_ONLY, enabled).apply()
    }

    fun getApprovedClientPins(): Set<String> =
        (prefs.getStringSet(KEY_APPROVED_PINS, emptySet()) ?: emptySet())
            .mapNotNull { PinFormatter.normalizePin(it) }
            .toSet()

    fun approveClientPin(raw: String?): String? {
        val norm = PinFormatter.normalizePin(raw) ?: return null
        val updated = getApprovedClientPins().toMutableSet()
        updated.add(norm)
        prefs.edit().putStringSet(KEY_APPROVED_PINS, updated).apply()
        return norm
    }

    fun revokeClientPin(raw: String?): Boolean {
        val norm = PinFormatter.normalizePin(raw) ?: return false
        val updated = getApprovedClientPins().toMutableSet()
        val removed = updated.remove(norm)
        if (removed) {
            prefs.edit().putStringSet(KEY_APPROVED_PINS, updated).apply()
        }
        return removed
    }

    fun revokeAllClientPins() {
        prefs.edit().putStringSet(KEY_APPROVED_PINS, emptySet()).apply()
    }

    @Synchronized
    fun getOrCreateIdentity(): ServerIdentity {
        loadExistingIdentity()?.let { return it }
        return generateFreshIdentity()
    }

    @Synchronized
    fun rotateIdentity(): ServerIdentity {
        val ks = openKeyStore()
        if (ks.containsAlias(KEY_ALIAS)) {
            ks.deleteEntry(KEY_ALIAS)
        }
        prefs.edit().remove(KEY_CERT_DER).putStringSet(KEY_APPROVED_PINS, emptySet()).apply()
        return generateFreshIdentity()
    }

    private fun loadExistingIdentity(): ServerIdentity? {
        val derB64 = prefs.getString(KEY_CERT_DER, null) ?: return null
        return try {
            val ks = openKeyStore()
            if (!ks.containsAlias(KEY_ALIAS)) return null
            val priv = ks.getKey(KEY_ALIAS, null) as? PrivateKey ?: return null
            val der = Base64.decode(derB64, Base64.NO_WRAP)
            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
            val pin = LeafCertificateVerifier.computeSha256Pin(cert)
            val verified = LeafCertificateVerifier.verify(
                cert = cert,
                allowedPins = setOf(pin),
                requiredEkuOid = LeafCertificateVerifier.SERVER_AUTH_OID
            ) ?: return null
            ServerIdentity(priv, cert, verified)
        } catch (_: Exception) {
            null
        }
    }

    private fun generateFreshIdentity(): ServerIdentity {
        val ks = openKeyStore()
        if (ks.containsAlias(KEY_ALIAS)) {
            ks.deleteEntry(KEY_ALIAS)
        }
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            // Conscrypt TLS 1.3 requires DIGEST_NONE alongside DIGEST_SHA256 for ECDSA transcript signing.
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_NONE)
            .build()
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE_PROVIDER)
        kpg.initialize(spec)
        val kp = kpg.generateKeyPair()

        val now = System.currentTimeMillis()
        val cert = MinimalX509DerEncoder.issueSelfSignedLeaf(
            privateKey = kp.private,
            publicKey = kp.public,
            commonName = "USBAnywhere Android",
            ekuOid = LeafCertificateVerifier.SERVER_AUTH_OID,
            notBefore = Date(now - 300_000L),
            notAfter = Date(now + VALIDITY_MS)
        )
        val pin = LeafCertificateVerifier.computeSha256Pin(cert)
        prefs.edit()
            .putString(KEY_CERT_DER, Base64.encodeToString(cert.encoded, Base64.NO_WRAP))
            .apply()
        return ServerIdentity(kp.private, cert, pin)
    }
}
