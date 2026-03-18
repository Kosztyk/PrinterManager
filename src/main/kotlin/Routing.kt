
package com.pswidersk

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.http.content.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.plugins.swagger.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Application.configureRouting(
    email2PrintConfigStore: Email2PrintConfigStore,
    email2PrintProcessManager: Email2PrintProcessManager,
    authService: AuthService,
    userRepository: UserRepository,
) {
    routing {
        staticResources("/", "static")
        staticResources("/docs", "openapi")
        authRouting(authService, userRepository)
        userRouting(userRepository)
        route("/api/v1") {
            appRuntimeRouting()
            printerRouting()
            printJobRouting()
            email2PrintRouting(email2PrintConfigStore, email2PrintProcessManager)
        }
        swaggerUI(path = "openapi", swaggerFile = "openapi/documentation.yaml")
    }
}

fun Application.configureExceptionHandling() {
    install(StatusPages) {
        exception<Throwable> { call, cause ->
            call.application.environment.log.error("Routing exception", cause)
            call.respond(HttpStatusCode.InternalServerError, mapOf("error" to (cause.message ?: "Internal server error")))
        }

        status(HttpStatusCode.NotFound) { call, status ->
            call.application.environment.log.warn("No page found at: {}", call.request.uri)
            call.respondText(text = "404: Page Not Found", status = status)
        }
    }
}
