package lol.veiled.kt

import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

public class VeiledInteractionVerifier(publicKeyHex: String) {

    private val publicKey: PublicKey

    init {
        val rawKey = decodeHex(publicKeyHex)
            ?: throw IllegalArgumentException("publicKeyHex must be valid hex")
        require(rawKey.size == 32) {
            "Ed25519 public key must be 32 bytes (64 hex chars), got ${rawKey.size} bytes"
        }
        val x509Der = ByteArray(ED25519_X509_PREFIX.size + rawKey.size)
        System.arraycopy(ED25519_X509_PREFIX, 0, x509Der, 0, ED25519_X509_PREFIX.size)
        System.arraycopy(rawKey, 0, x509Der, ED25519_X509_PREFIX.size, rawKey.size)
        publicKey = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(x509Der))
    }

    public fun verify(signatureHex: String?, timestamp: String?, rawBody: String?): Boolean {
        if (rawBody == null) return false
        return verify(signatureHex, timestamp, rawBody.toByteArray(StandardCharsets.UTF_8))
    }

    public fun verify(signatureHex: String?, timestamp: String?, rawBodyBytes: ByteArray?): Boolean {
        if (signatureHex.isNullOrBlank() || timestamp.isNullOrBlank() || rawBodyBytes == null) {
            return false
        }
        val sigBytes = decodeHex(signatureHex) ?: return false
        if (sigBytes.size != 64) {
            return false
        }
        return try {
            val sig = Signature.getInstance("Ed25519")
            sig.initVerify(publicKey)
            sig.update(timestamp.toByteArray(StandardCharsets.UTF_8))
            sig.update(rawBodyBytes)
            sig.verify(sigBytes)
        } catch (_: Exception) {
            false
        }
    }

    public companion object {
        private val ED25519_X509_PREFIX: ByteArray = byteArrayOf(
            0x30, 0x2A, 0x30, 0x05, 0x06, 0x03, 0x2B, 0x65, 0x70, 0x03, 0x21, 0x00,
        )

        public fun encodeHex(bytes: ByteArray): String {
            val chars = CharArray(bytes.size * 2)
            val alphabet = "0123456789abcdef"
            for (i in bytes.indices) {
                val v = bytes[i].toInt() and 0xFF
                chars[i * 2] = alphabet[v ushr 4]
                chars[i * 2 + 1] = alphabet[v and 0x0F]
            }
            return String(chars)
        }

        public fun decodeHex(hex: String): ByteArray? {
            val trimmed = hex.trim()
            if (trimmed.length % 2 != 0) return null
            val out = ByteArray(trimmed.length / 2)
            for (i in out.indices) {
                val hi = trimmed[i * 2].digitToIntOrNull(16) ?: return null
                val lo = trimmed[i * 2 + 1].digitToIntOrNull(16) ?: return null
                out[i] = ((hi shl 4) or lo).toByte()
            }
            return out
        }

        public fun extractRawPublicKey(publicKey: PublicKey): ByteArray {
            val encoded = publicKey.encoded
            require(encoded.size == ED25519_X509_PREFIX.size + 32) {
                "Unexpected Ed25519 X.509 key length: ${encoded.size}"
            }
            return encoded.copyOfRange(ED25519_X509_PREFIX.size, encoded.size)
        }
    }
}
