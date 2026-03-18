
package com.pswidersk

import io.ktor.server.application.*

fun main(args: Array<String>) {
    io.ktor.server.netty.EngineMain.main(args)
}

fun Application.module() {
    DatabaseFactory.init()

    val passwordHasher = PasswordHasher()
    val cryptoService = CryptoService()
    val userRepository = UserRepository(passwordHasher)
    userRepository.bootstrapAdmin()
    val passwordResetRepository = PasswordResetRepository()
    val email2PrintSettingsRepository = Email2PrintSettingsRepository(cryptoService)
    val mailService = MailService()
    val authService = AuthService(userRepository, passwordHasher, passwordResetRepository, email2PrintSettingsRepository, mailService)

    configureSerialization()
    configureSessionSecurity()
    configureSecurity()

    val email2PrintConfigStore = Email2PrintConfigStore(email2PrintSettingsRepository)
    val email2PrintProcessManager = Email2PrintProcessManager(email2PrintConfigStore, environment.log)

    configureRouting(email2PrintConfigStore, email2PrintProcessManager, authService, userRepository)
    configureExceptionHandling()

    environment.monitor.subscribe(ApplicationStarted) { email2PrintProcessManager.startIfEnabled() }
    environment.monitor.subscribe(ApplicationStopping) { email2PrintProcessManager.stop() }
}
