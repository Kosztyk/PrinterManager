
package com.pswidersk

import io.ktor.http.Url
import io.ktor.server.application.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.plugins.csrf.*

fun Application.configureSecurity() {
    val publicHost = System.getenv("PUBLIC_HOSTNAME")
    val extraOrigins = System.getenv("EXTRA_ALLOWED_ORIGINS")?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList()

    install(CSRF) {
        allowOrigin("http://localhost")
        allowOrigin("http://127.0.0.1")
        allowOrigin("http://localhost:8080")
        allowOrigin("http://127.0.0.1:8080")
        allowOrigin("http://127.0.0.1:5500")
        publicHost?.let { allowOrigin("https://$it") }
        extraOrigins.forEach { allowOrigin(it) }
    }

    install(CORS) {
        allowHost("localhost", schemes = listOf("http", "https"))
        allowHost("127.0.0.1", schemes = listOf("http", "https"))
        publicHost?.let { allowHost(it, schemes = listOf("https", "http")) }
        extraOrigins.forEach { origin ->
            val url = Url(origin)
            allowHost(url.host, schemes = listOf(url.protocol.name))
        }
        anyMethod()
        allowHeaders { true }
        allowCredentials = true
        maxAgeInSeconds = 24 * 60 * 60
    }
}
