package com.pswidersk

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.UUID

data class AntivirusScanConfig(
    val url: String,
    val timeoutSeconds: Long,
    val rejectOnError: Boolean,
    val formField: String,
)

sealed class AntivirusScanException(message: String) : RuntimeException(message)
class AntivirusFileRejectedException(message: String) : AntivirusScanException(message)
class AntivirusScannerUnavailableException(message: String) : AntivirusScanException(message)

data class AntivirusVerdict(
    val isClean: Boolean,
    val isInfected: Boolean,
    val message: String,
)

class ClamAvScanner(
    private val config: AntivirusScanConfig? = antivirusConfigFromEnvironment(),
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(config?.timeoutSeconds ?: 30L))
        .build(),
    private val objectMapper: ObjectMapper = ObjectMapper(),
) {
    private val logger = LoggerFactory.getLogger(ClamAvScanner::class.java)

    fun scanOrThrow(fileBytes: ByteArray, fileName: String) {
        val activeConfig = config ?: return

        val verdict = try {
            scan(fileBytes, fileName, activeConfig)
        } catch (e: AntivirusScanException) {
            throw e
        } catch (e: Exception) {
            handleScannerFailure(activeConfig, fileName, e.message ?: "Unknown antivirus scanner error")
            return
        }

        when {
            verdict.isInfected -> {
                logger.warn("ClamAV rejected {}: {}", fileName, verdict.message)
                throw AntivirusFileRejectedException(verdict.message)
            }
            verdict.isClean -> {
                logger.info("ClamAV accepted {}: {}", fileName, verdict.message)
            }
            else -> {
                handleScannerFailure(activeConfig, fileName, verdict.message)
            }
        }
    }

    private fun handleScannerFailure(activeConfig: AntivirusScanConfig, fileName: String, reason: String) {
        logger.warn("ClamAV scan failed for {}: {}", fileName, reason)
        if (activeConfig.rejectOnError) {
            throw AntivirusScannerUnavailableException(
                "Antivirus scan could not confirm this file is safe. $reason"
            )
        }
        logger.warn("Continuing without blocking {} because CLAMAV_REJECT_ON_ERROR=false", fileName)
    }

    private fun scan(fileBytes: ByteArray, fileName: String, activeConfig: AntivirusScanConfig): AntivirusVerdict {
        val boundary = "----PrintamosBoundary${UUID.randomUUID()}"
        val body = buildMultipartBody(boundary, activeConfig.formField, fileName, fileBytes)
        val request = HttpRequest.newBuilder()
            .uri(URI.create(activeConfig.url))
            .timeout(Duration.ofSeconds(activeConfig.timeoutSeconds))
            .header("Content-Type", "multipart/form-data; boundary=$boundary")
            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
            .build()

        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        val responseBody = response.body()?.trim().orEmpty()

        if (response.statusCode() !in 200..299) {
            return AntivirusVerdict(
                isClean = false,
                isInfected = false,
                message = extractScannerError(responseBody, activeConfig.formField),
            )
        }

        return parseVerdict(responseBody, fileName)
    }

    private fun parseVerdict(responseBody: String, fileName: String): AntivirusVerdict {
        if (responseBody.isBlank()) {
            return AntivirusVerdict(false, false, "The antivirus service returned an empty response.")
        }

        val root = try {
            objectMapper.readTree(responseBody)
        } catch (_: Exception) {
            return AntivirusVerdict(false, false, "The antivirus service returned an unreadable response.")
        }

        if (root.path("success").isBoolean && !root.path("success").asBoolean()) {
            return AntivirusVerdict(false, false, extractScannerError(root, null))
        }

        val results = sequenceOf(
            root.path("data").path("result"),
            root.path("result"),
            root.path("data").path("results"),
            root.path("results"),
        ).firstOrNull { it.isArray && it.size() > 0 }

        if (results != null) {
            val infectedFindings = mutableListOf<String>()
            var sawExplicitClean = false

            for (result in results) {
                val infectedNode = firstExisting(result, "is_infected", "isInfected", "infected")
                val cleanNode = firstExisting(result, "is_clean", "isClean", "clean")
                val viruses = result.path("viruses")
                    .takeIf { it.isArray }
                    ?.mapNotNull { entry -> entry.asText(null)?.trim()?.takeIf(String::isNotBlank) }
                    .orEmpty()
                val resultName = firstExisting(result, "name", "file", "filename")
                    ?.asText(null)
                    ?.takeIf(String::isNotBlank)
                    ?: fileName

                if ((infectedNode?.asBoolean(false) == true) || viruses.isNotEmpty()) {
                    val details = if (viruses.isNotEmpty()) viruses.joinToString(", ") else "malware detected"
                    infectedFindings += "$resultName ($details)"
                    continue
                }

                if (infectedNode?.asBoolean(false) == false || cleanNode?.asBoolean(false) == true) {
                    sawExplicitClean = true
                }
            }

            if (infectedFindings.isNotEmpty()) {
                return AntivirusVerdict(
                    isClean = false,
                    isInfected = true,
                    message = "Antivirus blocked this file because malware was detected: ${infectedFindings.joinToString("; ")}",
                )
            }

            if (sawExplicitClean) {
                return AntivirusVerdict(
                    isClean = true,
                    isInfected = false,
                    message = "The file passed the antivirus scan and is safe to print.",
                )
            }
        }

        val topLevelInfected = firstExisting(root, "is_infected", "isInfected", "infected")
        val topLevelClean = firstExisting(root, "is_clean", "isClean", "clean")

        if (topLevelInfected?.asBoolean(false) == true) {
            return AntivirusVerdict(false, true, "Antivirus blocked this file because malware was detected.")
        }
        if (topLevelInfected?.asBoolean(false) == false || topLevelClean?.asBoolean(false) == true) {
            return AntivirusVerdict(true, false, "The file passed the antivirus scan and is safe to print.")
        }

        return AntivirusVerdict(false, false, "The antivirus service returned a response that could not be verified.")
    }

    private fun extractScannerError(responseBody: String, formField: String?): String {
        return try {
            extractScannerError(objectMapper.readTree(responseBody), formField)
        } catch (_: Exception) {
            "The antivirus service rejected the scan request."
        }
    }

    private fun extractScannerError(root: JsonNode, formField: String?): String {
        val raw = sequenceOf(
            root.path("data").path("error").asText(null),
            root.path("error").asText(null),
            root.path("message").asText(null),
            root.path("data").path("message").asText(null),
        ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

        if (raw.contains("only FILES key", ignoreCase = true)) {
            return "The antivirus service rejected the upload format. Configure CLAMAV_FORM_FIELD=FILES."
        }
        if (raw.contains("only", ignoreCase = true) && raw.contains("key", ignoreCase = true) && formField != null) {
            return "The antivirus service rejected the upload format. Configure CLAMAV_FORM_FIELD to match the scanner API."
        }
        if (raw.isNotBlank()) {
            return "The antivirus service returned an error: $raw"
        }
        return "The antivirus service rejected the scan request."
    }

    private fun buildMultipartBody(boundary: String, formField: String, fileName: String, fileBytes: ByteArray): ByteArray {
        val header = buildString {
            append("--").append(boundary).append("\r\n")
            append("Content-Disposition: form-data; name=\"")
            append(escapeQuotes(formField))
            append("\"; filename=\"")
            append(escapeQuotes(fileName))
            append("\"\r\n")
            append("Content-Type: application/octet-stream\r\n\r\n")
        }.toByteArray(StandardCharsets.UTF_8)
        val footer = "\r\n--$boundary--\r\n".toByteArray(StandardCharsets.UTF_8)
        return header + fileBytes + footer
    }

    private fun escapeQuotes(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun firstExisting(node: JsonNode, vararg fieldNames: String): JsonNode? {
        return fieldNames.firstNotNullOfOrNull { fieldName -> node.get(fieldName) }
    }
}

private fun antivirusConfigFromEnvironment(): AntivirusScanConfig? {
    val url = System.getenv("CLAMAV_URL")?.trim().orEmpty()
    if (url.isBlank()) return null

    val timeout = System.getenv("CLAMAV_TIMEOUT_SECONDS")?.trim()?.toLongOrNull()?.coerceAtLeast(1L) ?: 30L
    val rejectOnError = System.getenv("CLAMAV_REJECT_ON_ERROR")?.trim()?.lowercase() != "false"
    val formField = System.getenv("CLAMAV_FORM_FIELD")?.trim().takeUnless { it.isNullOrBlank() } ?: "FILES"

    return AntivirusScanConfig(
        url = url,
        timeoutSeconds = timeout,
        rejectOnError = rejectOnError,
        formField = formField,
    )
}
