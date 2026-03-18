package com.pswidersk

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.response.respond
import io.ktor.server.sessions.Sessions
import io.ktor.server.sessions.cookie
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import kotlinx.serialization.Serializable
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Serializable
data class UserSession(val userId: Long, val username: String, val role: String)

fun Application.configureSessionSecurity() {
    val secret = (System.getenv("SESSION_SECRET") ?: error("SESSION_SECRET is required")).toByteArray()
    install(Sessions) {
        cookie<UserSession>("PRINTAMOS_SESSION") {
            cookie.path = "/"
            cookie.httpOnly = true
            cookie.secure = false
            cookie.maxAgeInSeconds = 60 * 60 * 24 * 7L
            cookie.extensions["SameSite"] = "Lax"
            transform(io.ktor.server.sessions.SessionTransportTransformerEncrypt(secret.hash("enc").copyOf(16), secret.hash("sig")))
        }
    }
}

private fun ByteArray.hash(purpose: String): ByteArray {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(this, "HmacSHA256"))
    return mac.doFinal(purpose.toByteArray()).copyOf(32)
}

suspend fun ApplicationCall.requireUserSession(): UserSession? {
    val session = sessions.get<UserSession>()
    if (session == null) {
        respond(HttpStatusCode.Unauthorized, mapOf("error" to "Authentication required"))
        return null
    }
    return session
}

suspend fun ApplicationCall.requireAdminSession(): UserSession? {
    val session = sessions.get<UserSession>()
    if (session == null) {
        respond(HttpStatusCode.Unauthorized, mapOf("error" to "Authentication required"))
        return null
    }
    if (session.role.lowercase() != "admin") {
        respond(HttpStatusCode.Forbidden, mapOf("error" to "Forbidden"))
        return null
    }
    return session
}
