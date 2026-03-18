package com.pswidersk

import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

data class AppRuntimeConfigResponse(
    val cupsAdminUrl: String?,
)

fun Route.appRuntimeRouting() {
    get("/app/config") {
        call.requireUserSession() ?: return@get
        call.respond(AppRuntimeConfigResponse(cupsAdminUrl = resolveCupsAdminUrl(System.getenv("CUPS_SERVER"))))
    }
}

private fun resolveCupsAdminUrl(rawValue: String?): String? {
    val value = rawValue?.trim().orEmpty().removeSuffix("/")
    if (value.isBlank()) return null

    return if (value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)) {
        value
    } else {
        "http://$value"
    }
}
