
package com.pswidersk

import java.sql.ResultSet
import java.time.Instant

class UserRepository(private val passwordHasher: PasswordHasher) {
    fun bootstrapAdmin() {
        if (countUsers() > 0) return
        val username = System.getenv("ADMIN_USERNAME")?.trim().orEmpty()
        val email = System.getenv("ADMIN_EMAIL")?.trim().orEmpty()
        val password = System.getenv("ADMIN_PASSWORD")?.trim().orEmpty()
        if (username.isBlank() || email.isBlank() || password.isBlank()) return
        createUser(UserCreateRequest(username = username, email = email, password = password, role = "admin", isActive = true))
    }

    fun countUsers(): Int = DatabaseFactory.connection().use { conn ->
        conn.prepareStatement("SELECT COUNT(*) FROM users").use { stmt ->
            stmt.executeQuery().use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
    }

    fun listUsers(): List<User> = DatabaseFactory.connection().use { conn ->
        conn.prepareStatement("SELECT id, username, email, role, is_active, created_at, updated_at, last_login_at FROM users ORDER BY username").use { stmt ->
            stmt.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(mapUser(rs))
                }
            }
        }
    }

    fun findById(id: Long): User? = DatabaseFactory.connection().use { conn ->
        conn.prepareStatement("SELECT id, username, email, role, is_active, created_at, updated_at, last_login_at FROM users WHERE id = ?").use { stmt ->
            stmt.setLong(1, id)
            stmt.executeQuery().use { rs -> if (rs.next()) mapUser(rs) else null }
        }
    }

    fun findByUsernameOrEmail(value: String): UserWithPassword? = DatabaseFactory.connection().use { conn ->
        conn.prepareStatement("SELECT id, username, email, password_hash, role, is_active, created_at, updated_at, last_login_at FROM users WHERE lower(username) = lower(?) OR lower(email) = lower(?)").use { stmt ->
            stmt.setString(1, value)
            stmt.setString(2, value)
            stmt.executeQuery().use { rs -> if (rs.next()) mapUserWithPassword(rs) else null }
        }
    }

    fun createUser(request: UserCreateRequest): User {
        val username = request.username.trim()
        val email = request.email.trim().lowercase()
        require(username.isNotBlank()) { "Username is required" }
        require(email.isNotBlank()) { "Email is required" }
        require(request.password.length >= 8) { "Password must be at least 8 characters" }
        val role = normalizeRole(request.role)
        val passwordHash = passwordHasher.hash(request.password)

        return DatabaseFactory.connection().use { conn ->
            conn.prepareStatement(
                """
                INSERT INTO users (username, email, password_hash, role, is_active)
                VALUES (?, ?, ?, ?, ?)
                RETURNING id, username, email, role, is_active, created_at, updated_at, last_login_at
                """.trimIndent()
            ).use { stmt ->
                stmt.setString(1, username)
                stmt.setString(2, email)
                stmt.setString(3, passwordHash)
                stmt.setString(4, role)
                stmt.setBoolean(5, request.isActive)
                stmt.executeQuery().use { rs ->
                    rs.next()
                    mapUser(rs)
                }
            }
        }
    }

    fun updateUser(id: Long, request: UserUpdateRequest): User {
        val existing = findById(id) ?: throw IllegalArgumentException("User not found")
        val email = request.email?.trim()?.lowercase() ?: existing.email
        val role = request.role?.let(::normalizeRole) ?: existing.role
        val isActive = request.isActive ?: existing.isActive

        return DatabaseFactory.connection().use { conn ->
            conn.prepareStatement(
                """
                UPDATE users
                SET email = ?, role = ?, is_active = ?, updated_at = NOW()
                WHERE id = ?
                RETURNING id, username, email, role, is_active, created_at, updated_at, last_login_at
                """.trimIndent()
            ).use { stmt ->
                stmt.setString(1, email)
                stmt.setString(2, role)
                stmt.setBoolean(3, isActive)
                stmt.setLong(4, id)
                stmt.executeQuery().use { rs ->
                    rs.next()
                    mapUser(rs)
                }
            }
        }
    }

    fun updatePassword(id: Long, newPassword: String) {
        require(newPassword.length >= 8) { "Password must be at least 8 characters" }
        val hash = passwordHasher.hash(newPassword)
        DatabaseFactory.connection().use { conn ->
            conn.prepareStatement("UPDATE users SET password_hash = ?, updated_at = NOW() WHERE id = ?").use { stmt ->
                stmt.setString(1, hash)
                stmt.setLong(2, id)
                stmt.executeUpdate()
            }
        }
    }

    fun deleteUser(id: Long) {
        DatabaseFactory.connection().use { conn ->
            conn.prepareStatement("DELETE FROM users WHERE id = ?").use { stmt ->
                stmt.setLong(1, id)
                stmt.executeUpdate()
            }
        }
    }

    fun recordLogin(id: Long) {
        DatabaseFactory.connection().use { conn ->
            conn.prepareStatement("UPDATE users SET last_login_at = NOW(), updated_at = NOW() WHERE id = ?").use { stmt ->
                stmt.setLong(1, id)
                stmt.executeUpdate()
            }
        }
    }

    private fun normalizeRole(role: String): String = when (role.trim().lowercase()) {
        "admin" -> "admin"
        else -> "user"
    }

    private fun mapUser(rs: ResultSet): User = User(
        id = rs.getLong("id"),
        username = rs.getString("username"),
        email = rs.getString("email"),
        role = rs.getString("role"),
        isActive = rs.getBoolean("is_active"),
        createdAt = rs.getTimestamp("created_at").toInstant(),
        updatedAt = rs.getTimestamp("updated_at").toInstant(),
        lastLoginAt = rs.getTimestamp("last_login_at")?.toInstant(),
    )

    private fun mapUserWithPassword(rs: ResultSet): UserWithPassword = UserWithPassword(
        user = User(
            id = rs.getLong("id"),
            username = rs.getString("username"),
            email = rs.getString("email"),
            role = rs.getString("role"),
            isActive = rs.getBoolean("is_active"),
            createdAt = rs.getTimestamp("created_at").toInstant(),
            updatedAt = rs.getTimestamp("updated_at").toInstant(),
            lastLoginAt = rs.getTimestamp("last_login_at")?.toInstant(),
        ),
        passwordHash = rs.getString("password_hash"),
    )
}

data class UserWithPassword(val user: User, val passwordHash: String)
