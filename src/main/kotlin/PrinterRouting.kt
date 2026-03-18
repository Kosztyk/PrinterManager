package com.pswidersk

import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

data class Printer(val name: String, val description: String)

fun Route.printerRouting() {
    get("/printers") {
        call.requireUserSession() ?: return@get
        val command = listOf("lpstat", "-Ev")
        val out = execCommand(command)

        if (out.success) {
            val printers = out.output.lines()
                .filter { it.isNotBlank() }
                .map {
                    val parts = it.split(" ")
                    val name = if (parts.size > 2) parts[2].substringBefore(":") else "NaN"
                    Printer(name, it)
                }
            call.respond(printers)
        } else {
            if (out.errorMessage.contains("No destinations")) {
                call.respond(HttpStatusCode.OK, emptyList<Printer>())
                return@get
            }
            call.respond(HttpStatusCode.InternalServerError, out.errorMessage)
        }
    }
}
