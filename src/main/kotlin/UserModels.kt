
package com.pswidersk

import java.time.Instant

data class User(
    val id: Long,
    val username: String,
    val email: String,
    val role: String,
    val isActive: Boolean,
    val createdAt: Instant,
    val updatedAt: Instant,
    val lastLoginAt: Instant? = null,
)

data class UserCreateRequest(
    val username: String,
    val email: String,
    val password: String,
    val role: String = "user",
    val isActive: Boolean = true,
)

data class UserUpdateRequest(
    val email: String? = null,
    val role: String? = null,
    val isActive: Boolean? = null,
)

data class PasswordChangeRequest(
    val password: String,
)

data class UserResponse(
    val id: Long,
    val username: String,
    val email: String,
    val role: String,
    val isActive: Boolean,
    val createdAt: String,
    val updatedAt: String,
    val lastLoginAt: String? = null,
)

fun User.toResponse(): UserResponse = UserResponse(
    id = id,
    username = username,
    email = email,
    role = role,
    isActive = isActive,
    createdAt = createdAt.toString(),
    updatedAt = updatedAt.toString(),
    lastLoginAt = lastLoginAt?.toString(),
)
