package com.pswidersk

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

fun Route.email2PrintRouting(
    configStore: Email2PrintConfigStore,
    processManager: Email2PrintProcessManager,
) {
    val mapper = ObjectMapper()

    route("/email2print") {
        get("/config") {
            call.requireAdminSession() ?: return@get
            call.respond(configStore.read().toResponse())
        }

        put("/config") {
            val session = call.requireAdminSession() ?: return@put
            val body = call.receiveText()
            val request = parseUpdateRequest(body, mapper)
            val updated = configStore.update(request, updatedBy = session.userId)
            processManager.syncConfig()
            call.respond(updated.toResponse())
        }

        get("/status") {
            call.requireUserSession() ?: return@get
            call.respond(processManager.currentStatus())
        }

        get("/logs") {
            call.requireUserSession() ?: return@get
            val lines = call.request.queryParameters["lines"]?.toIntOrNull() ?: 200
            call.respond(mapOf("logs" to processManager.readLogs(lines)))
        }

        post("/start") {
            call.requireAdminSession() ?: return@post
            val status = processManager.start()
            call.respond(HttpStatusCode.OK, Email2PrintActionResponse(true, "start", "email2print worker started", status))
        }

        post("/stop") {
            call.requireAdminSession() ?: return@post
            val status = processManager.stop()
            call.respond(HttpStatusCode.OK, Email2PrintActionResponse(true, "stop", "email2print worker stopped", status))
        }

        post("/restart") {
            call.requireAdminSession() ?: return@post
            val status = processManager.restart()
            val message = if (status.running) "email2print worker restarted" else "email2print configuration saved; worker remains stopped because the service is disabled"
            call.respond(HttpStatusCode.OK, Email2PrintActionResponse(true, "restart", message, status))
        }

        post("/check-now") {
            call.requireAdminSession() ?: return@post
            val status = processManager.runCheckNow()
            call.respond(HttpStatusCode.OK, Email2PrintActionResponse(true, "check-now", "email2print mailbox check completed", status))
        }
    }
}

private fun parseUpdateRequest(json: String, mapper: ObjectMapper): Email2PrintConfigUpdateRequest {
    val root = if (json.isBlank()) mapper.createObjectNode() else mapper.readTree(json)

    fun stringOrNull(field: String): String? {
        val node = root.path(field)
        return if (node.isMissingNode || node.isNull) null else node.asText()
    }

    fun intOrNull(field: String): Int? {
        val node = root.path(field)
        return if (node.isMissingNode || node.isNull) null else node.asInt()
    }

    fun boolOrNull(field: String): Boolean? {
        val node = root.path(field)
        return if (node.isMissingNode || node.isNull) null else node.asBoolean()
    }

    fun stringListOrNull(field: String, legacyAlias: String? = null): List<String>? {
        val node = when {
            root.has(field) -> root.path(field)
            legacyAlias != null && root.has(legacyAlias) -> root.path(legacyAlias)
            else -> null
        } ?: return null
        return when {
            node.isArray -> node.mapNotNull(JsonNode::asText).map(String::trim).filter(String::isNotBlank)
            node.isTextual -> node.asText().splitByCommas()
            else -> emptyList()
        }
    }

    return Email2PrintConfigUpdateRequest(
        enabled = boolOrNull("enabled"),
        emailAccount = stringOrNull("emailAccount"),
        emailPassword = stringOrNull("emailPassword"),
        smtpUsername = stringOrNull("smtpUsername"),
        smtpPassword = stringOrNull("smtpPassword"),
        fromAddress = stringOrNull("fromAddress"),
        imapServer = stringOrNull("imapServer"),
        imapPort = intOrNull("imapPort"),
        smtpServer = stringOrNull("smtpServer"),
        smtpPort = intOrNull("smtpPort"),
        printerName = stringOrNull("printerName"),
        sleepTime = intOrNull("sleepTime"),
        confirmSubject = stringOrNull("confirmSubject"),
        printEmailBody = boolOrNull("printEmailBody"),
        securityWord = stringOrNull("securityWord"),
        allowedSenders = stringListOrNull("allowedSenders", legacyAlias = "allowedRecipients"),
        allowedAttachmentTypes = stringListOrNull("allowedAttachmentTypes"),
        detailedConfirmation = boolOrNull("detailedConfirmation"),
    )
}
