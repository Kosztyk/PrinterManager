package com.pswidersk

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.get
import io.ktor.server.sessions.set
import io.ktor.server.sessions.sessions

fun Route.authRouting(authService: AuthService, userRepository: UserRepository) {
    route("/auth") {
        get("/bootstrap-status") {
            call.respond(BootstrapStatusResponse(allowCreateUser = userRepository.countUsers() == 0))
        }

        post("/bootstrap-create-user") {
            if (userRepository.countUsers() > 0) {
                call.respond(HttpStatusCode.Conflict, ApiMessageResponse(false, "A user already exists"))
                return@post
            }
            val request = call.receive<UserCreateRequest>()
            val created = userRepository.createUser(request.copy(role = "admin", isActive = true))
            call.sessions.set(UserSession(created.id, created.username, created.role))
            call.respond(HttpStatusCode.Created, AuthResponse(true, "Admin user created", created.toResponse()))
        }

        post("/login") {
            val request = call.receive<LoginRequest>()
            val user = authService.authenticate(request.username, request.password)
            if (user == null) {
                call.respond(HttpStatusCode.Unauthorized, AuthResponse(false, "Invalid username or password"))
                return@post
            }
            call.sessions.set(UserSession(user.id, user.username, user.role))
            call.respond(AuthResponse(true, "Logged in", user.toResponse()))
        }

        post("/logout") {
            call.sessions.clear<UserSession>()
            call.respond(ApiMessageResponse(true, "Logged out"))
        }

        get("/me") {
            val session = call.sessions.get<UserSession>()
            if (session == null) {
                call.respond(HttpStatusCode.Unauthorized, AuthResponse(false, "Not authenticated"))
                return@get
            }
            val user = userRepository.findById(session.userId)
            if (user == null) {
                call.sessions.clear<UserSession>()
                call.respond(HttpStatusCode.Unauthorized, AuthResponse(false, "Not authenticated"))
                return@get
            }
            call.respond(AuthResponse(true, "Authenticated", user.toResponse()))
        }

        post("/forgot-password") {
            val request = call.receive<ForgotPasswordRequest>()
            authService.sendPasswordReset(request.usernameOrEmail)
            call.respond(ApiMessageResponse(true, "If the account exists, a reset email was sent"))
        }

        post("/reset-password") {
            val request = call.receive<ResetPasswordRequest>()
            authService.resetPassword(request.token, request.newPassword)
            call.respond(ApiMessageResponse(true, "Password updated"))
        }
    }
}
