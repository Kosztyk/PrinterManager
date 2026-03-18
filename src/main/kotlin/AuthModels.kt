package com.pswidersk

data class LoginRequest(
    val username: String = "",
    val password: String = "",
)

data class ForgotPasswordRequest(
    val usernameOrEmail: String = "",
)

data class ResetPasswordRequest(
    val token: String = "",
    val newPassword: String = "",
)

data class BootstrapStatusResponse(
    val allowCreateUser: Boolean,
)

data class AuthResponse(
    val success: Boolean,
    val message: String,
    val user: UserResponse? = null,
)

data class ApiMessageResponse(
    val success: Boolean,
    val message: String,
)
