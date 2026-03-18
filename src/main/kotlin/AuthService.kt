
package com.pswidersk

class AuthService(
    private val userRepository: UserRepository,
    private val passwordHasher: PasswordHasher,
    private val passwordResetRepository: PasswordResetRepository,
    private val email2PrintSettingsRepository: Email2PrintSettingsRepository,
    private val mailService: MailService,
) {
    fun authenticate(username: String, password: String): User? {
        val candidate = userRepository.findByUsernameOrEmail(username.trim()) ?: return null
        if (!candidate.user.isActive) return null
        if (!passwordHasher.verify(password, candidate.passwordHash)) return null
        userRepository.recordLogin(candidate.user.id)
        return userRepository.findById(candidate.user.id)
    }

    fun sendPasswordReset(usernameOrEmail: String) {
        val candidate = userRepository.findByUsernameOrEmail(usernameOrEmail.trim()) ?: return
        if (!candidate.user.isActive) return
        val token = passwordResetRepository.createToken(candidate.user.id)
        val mailConfig = email2PrintSettingsRepository.get()
        val baseUrl = System.getenv("APP_BASE_URL")?.trim().orEmpty()
        val resetLink = if (baseUrl.isNotBlank()) "$baseUrl/reset-password.html?token=$token" else token
        val body = buildString {
            appendLine("A password reset was requested for your Printamos account.")
            appendLine()
            appendLine("Reset link or token:")
            appendLine(resetLink)
            appendLine()
            appendLine("This reset expires in 15 minutes.")
        }
        mailService.sendEmail(mailConfig, candidate.user.email, "Printamos password reset", body)
    }

    fun resetPassword(token: String, newPassword: String) {
        val userId = passwordResetRepository.consumeToken(token.trim())
            ?: throw IllegalArgumentException("Invalid or expired reset token")
        userRepository.updatePassword(userId, newPassword)
    }
}
