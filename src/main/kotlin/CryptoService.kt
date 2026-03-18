
package com.pswidersk

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class CryptoService(secret: String = System.getenv("APP_ENCRYPTION_KEY") ?: "") {
    private val keyBytes: ByteArray = normalizeKey(secret)
    private val secureRandom = SecureRandom()

    fun encrypt(value: String): String {
        if (value.isBlank()) return ""
        val iv = ByteArray(12)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val combined = ByteBuffer.allocate(iv.size + encrypted.size).put(iv).put(encrypted).array()
        return Base64.getEncoder().encodeToString(combined)
    }

    fun decrypt(value: String): String {
        if (value.isBlank()) return ""
        val decoded = Base64.getDecoder().decode(value)
        require(decoded.size > 12) { "Invalid encrypted value" }
        val iv = decoded.copyOfRange(0, 12)
        val encrypted = decoded.copyOfRange(12, decoded.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    private fun normalizeKey(secret: String): ByteArray {
        require(secret.isNotBlank()) { "APP_ENCRYPTION_KEY is required" }
        val raw = secret.toByteArray(Charsets.UTF_8)
        return when {
            raw.size >= 32 -> raw.copyOf(32)
            else -> ByteArray(32).also { bytes -> raw.copyInto(bytes) }
        }
    }
}
