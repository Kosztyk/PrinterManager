
package com.pswidersk

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64

class PasswordResetRepository {
    private val random = SecureRandom()

    fun createToken(userId: Long, minutesValid: Long = 15): String {
        val token = generateToken()
        val tokenHash = sha256(token)
        val expiresAt = Instant.now().plus(minutesValid, ChronoUnit.MINUTES)
        DatabaseFactory.connection().use { conn ->
            conn.prepareStatement("INSERT INTO password_reset_tokens (user_id, token_hash, expires_at) VALUES (?, ?, ?)").use { stmt ->
                stmt.setLong(1, userId)
                stmt.setString(2, tokenHash)
                stmt.setTimestamp(3, java.sql.Timestamp.from(expiresAt))
                stmt.executeUpdate()
            }
        }
        return token
    }

    fun consumeToken(rawToken: String): Long? {
        val hash = sha256(rawToken)
        return DatabaseFactory.connection().use { conn ->
            conn.prepareStatement(
                """
                SELECT id, user_id
                FROM password_reset_tokens
                WHERE token_hash = ? AND used_at IS NULL AND expires_at > NOW()
                ORDER BY created_at DESC
                LIMIT 1
                """.trimIndent()
            ).use { stmt ->
                stmt.setString(1, hash)
                stmt.executeQuery().use { rs ->
                    if (!rs.next()) return@use null
                    val id = rs.getLong("id")
                    val userId = rs.getLong("user_id")
                    conn.prepareStatement("UPDATE password_reset_tokens SET used_at = NOW() WHERE id = ?").use { update ->
                        update.setLong(1, id)
                        update.executeUpdate()
                    }
                    userId
                }
            }
        }
    }

    private fun generateToken(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}
