package com.pswidersk

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class Email2PrintConfigStore(
    private val repository: Email2PrintSettingsRepository,
    private val bootstrapConfigPath: Path = Paths.get("/app/config/email2print.json"),
    private val objectMapper: ObjectMapper = ObjectMapper(),
) {
    private val log = LoggerFactory.getLogger(Email2PrintConfigStore::class.java)
    private val lock = Any()

    init {
        bootstrapFromLegacyJsonIfNeeded()
    }

    fun read(): Email2PrintConfig = synchronized(lock) { repository.get() }

    fun update(request: Email2PrintConfigUpdateRequest, updatedBy: Long? = null): Email2PrintConfig = synchronized(lock) {
        val current = read()
        val merged = merge(current, request)
        validate(merged)
        return repository.save(merged, updatedBy)
    }

    fun statusSnapshot(running: Boolean, pid: Long?, stateNode: JsonNode?): Email2PrintStatus {
        val config = read()
        return Email2PrintStatus(
            enabled = config.enabled,
            running = running,
            pid = pid ?: stateNode?.path("pid")?.takeIf { !it.isMissingNode && !it.isNull }?.asLong(),
            lastStartedAt = textOrNull(stateNode, "lastStartedAt"),
            lastMailboxCheckAt = textOrNull(stateNode, "lastMailboxCheckAt"),
            lastSuccessfulPrintAt = textOrNull(stateNode, "lastSuccessfulPrintAt"),
            lastError = textOrNull(stateNode, "lastError"),
            lastSeenMessageCount = stateNode?.path("lastSeenMessageCount")?.asInt(0) ?: 0,
            lastProcessedFrom = textOrNull(stateNode, "lastProcessedFrom"),
            lastPrintedFiles = stringList(stateNode?.path("lastPrintedFiles")),
        )
    }

    private fun bootstrapFromLegacyJsonIfNeeded() {
        synchronized(lock) {
            val current = repository.get()
            if (current != Email2PrintConfig()) return
            if (!Files.exists(bootstrapConfigPath)) return
            try {
                val node = objectMapper.readTree(Files.readString(bootstrapConfigPath))
                val legacyAllowedRecipients = stringList(node.path("allowedRecipients"))
                val config = Email2PrintConfig(
                    enabled = node.path("enabled").asBoolean(false),
                    emailAccount = node.path("emailAccount").asText(""),
                    emailPassword = node.path("emailPassword").asText(""),
                    smtpUsername = node.path("smtpUsername").asText(node.path("emailAccount").asText("")),
                    smtpPassword = node.path("smtpPassword").asText(node.path("emailPassword").asText("")),
                    fromAddress = node.path("fromAddress").asText(node.path("emailAccount").asText("")),
                    imapServer = node.path("imapServer").asText(""),
                    imapPort = node.path("imapPort").asInt(993).coerceIn(1, 65535),
                    smtpServer = node.path("smtpServer").asText(""),
                    smtpPort = node.path("smtpPort").asInt(587).coerceIn(1, 65535),
                    printerName = node.path("printerName").asText(""),
                    sleepTime = node.path("sleepTime").asInt(60).coerceAtLeast(5),
                    confirmSubject = node.path("confirmSubject").asText("Your Print Job Confirmation"),
                    printEmailBody = node.path("printEmailBody").asBoolean(false),
                    securityWord = node.path("securityWord").asText(""),
                    allowedSenders = normalizeSenders(stringList(node.path("allowedSenders")).ifEmpty { legacyAllowedRecipients }),
                    allowedAttachmentTypes = normalizeAttachmentTypes(stringList(node.path("allowedAttachmentTypes"))),
                    detailedConfirmation = node.path("detailedConfirmation").asBoolean(false),
                )
                repository.save(config)
                log.info("Imported legacy email2print config from {} into PostgreSQL", bootstrapConfigPath)
            } catch (e: Exception) {
                log.warn("Failed to import legacy email2print config from {}: {}", bootstrapConfigPath, e.message)
            }
        }
    }

    private fun merge(current: Email2PrintConfig, request: Email2PrintConfigUpdateRequest): Email2PrintConfig {
        val normalizedAllowedSenders = request.allowedSenders?.let(::normalizeSenders)
        val normalizedAllowedAttachmentTypes = request.allowedAttachmentTypes?.let(::normalizeAttachmentTypes)

        return current.copy(
            enabled = request.enabled ?: current.enabled,
            emailAccount = request.emailAccount?.trim() ?: current.emailAccount,
            emailPassword = request.emailPassword?.takeUnless { it.isBlank() } ?: current.emailPassword,
            smtpUsername = request.smtpUsername?.trim() ?: current.smtpUsername,
            smtpPassword = request.smtpPassword?.takeUnless { it.isBlank() } ?: current.smtpPassword,
            fromAddress = request.fromAddress?.trim() ?: current.fromAddress,
            imapServer = request.imapServer?.trim() ?: current.imapServer,
            imapPort = (request.imapPort ?: current.imapPort).coerceIn(1, 65535),
            smtpServer = request.smtpServer?.trim() ?: current.smtpServer,
            smtpPort = (request.smtpPort ?: current.smtpPort).coerceIn(1, 65535),
            printerName = request.printerName?.trim() ?: current.printerName,
            sleepTime = (request.sleepTime ?: current.sleepTime).coerceAtLeast(5),
            confirmSubject = request.confirmSubject?.trim()?.ifBlank { "Your Print Job Confirmation" } ?: current.confirmSubject,
            printEmailBody = request.printEmailBody ?: current.printEmailBody,
            securityWord = request.securityWord?.trim() ?: current.securityWord,
            allowedSenders = normalizedAllowedSenders ?: current.allowedSenders,
            allowedAttachmentTypes = normalizedAllowedAttachmentTypes ?: current.allowedAttachmentTypes,
            detailedConfirmation = request.detailedConfirmation ?: current.detailedConfirmation,
        )
    }

    private fun validate(config: Email2PrintConfig) {
        if (!config.enabled) return
        val missing = mutableListOf<String>()
        fun requireField(name: String, value: String) { if (value.isBlank()) missing += name }
        requireField("emailAccount", config.emailAccount)
        requireField("emailPassword", config.emailPassword)
        requireField("imapServer", config.imapServer)
        requireField("smtpServer", config.smtpServer)
        requireField("smtpUsername", config.smtpUsername)
        requireField("smtpPassword", config.smtpPassword)
        requireField("fromAddress", config.fromAddress)
        requireField("printerName", config.printerName)
        if (missing.isNotEmpty()) throw IllegalArgumentException("Cannot enable email2print; missing required fields: ${missing.joinToString(", ")}")
    }

    private fun stringList(node: JsonNode?): List<String> {
        if (node == null || node.isMissingNode || node.isNull) return emptyList()
        return when {
            node.isArray -> node.mapNotNull { child -> child?.asText()?.trim() }.filter { it.isNotBlank() }
            node.isTextual -> node.asText().splitByCommas()
            else -> emptyList()
        }
    }

    private fun normalizeSenders(values: List<String>): List<String> =
        values.map { it.trim().lowercase() }.filter { it.isNotBlank() }.distinct().sorted()

    private fun normalizeAttachmentTypes(values: List<String>): List<String> =
        values.map { it.trim().trimStart('.').lowercase() }
            .map { if (it == "xmlx") "xmlx" else it }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
}

private fun textOrNull(node: JsonNode?, field: String): String? {
    val child = node?.path(field) ?: return null
    return if (child.isMissingNode || child.isNull) null else child.asText()
}
