package com.pswidersk

import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import java.io.File
import kotlin.io.path.createTempDirectory

private val DIRECT_PRINT_EXTENSIONS = setOf("pdf", "jpg", "jpeg", "gif", "png", "txt")
private val TEXT_AS_TXT_EXTENSIONS = setOf("xml")
private val OFFICE_TO_PDF_EXTENSIONS = setOf("doc", "docx", "odt", "rtf", "xls", "xlsx", "ods", "csv", "ppt", "pptx", "odp", "html", "htm", "xmlx")

fun Route.printJobRouting() {
    val clamAvScanner = ClamAvScanner()

    post("/print-job") {
        call.requireUserSession() ?: return@post

        val multipart = call.receiveMultipart()
        var fileContent: ByteArray? = null
        var originalFileName = ""
        var printerName = ""
        var copies = 1
        val options = mutableListOf<String>()

        while (true) {
            val part = multipart.readPart() ?: break
            try {
                when (part) {
                    is PartData.FormItem -> when (part.name) {
                        "printerName", "printer_name" -> printerName = part.value
                        "copies" -> copies = part.value.toIntOrNull() ?: 1
                        "options" -> options += part.value.splitByCommas()
                    }
                    is PartData.FileItem -> {
                        originalFileName = part.originalFileName ?: "uploaded_file"
                        fileContent = part.provider().readRemaining().readByteArray()
                    }
                    else -> Unit
                }
            } finally {
                part.dispose()
            }
        }

        if (printerName.isBlank()) {
            call.respond(HttpStatusCode.BadRequest, "Printer name is required")
            return@post
        }
        val bytes = fileContent ?: run {
            call.respond(HttpStatusCode.BadRequest, "No file uploaded")
            return@post
        }

        val extension = originalFileName.substringAfterLast('.', "").lowercase()
        val allowedExtensions = DIRECT_PRINT_EXTENSIONS + TEXT_AS_TXT_EXTENSIONS + OFFICE_TO_PDF_EXTENSIONS
        if (extension !in allowedExtensions) {
            call.respond(HttpStatusCode.BadRequest, "Unsupported file type .$extension")
            return@post
        }

        val workingDir = createTempDirectory("printamos_").toFile()
        val uploadedFile = workingDir.resolve(buildWorkingFileName(originalFileName, extension))
        try {
            uploadedFile.writeBytes(bytes)
            clamAvScanner.scanOrThrow(bytes, originalFileName)
            val fileToPrint = when {
                extension in DIRECT_PRINT_EXTENSIONS -> uploadedFile
                extension in TEXT_AS_TXT_EXTENSIONS -> normalizeTextLikeFile(uploadedFile, workingDir)
                extension in OFFICE_TO_PDF_EXTENSIONS -> convertOfficeDocumentToPdf(uploadedFile, extension, workingDir)
                else -> uploadedFile
            }
            val command = mutableListOf("lp", "-E", "-d", printerName, "-n", copies.toString())
            options.forEach { command += listOf("-o", it) }
            command += fileToPrint.absolutePath
            val out = execCommand(command)
            if (out.success) call.respond(HttpStatusCode.OK, out.output.ifEmpty { "Print job sent successfully" })
            else call.respond(HttpStatusCode.InternalServerError, out.errorMessage)
        } catch (e: AntivirusFileRejectedException) {
            call.respond(HttpStatusCode.BadRequest, e.message ?: "Antivirus blocked this file.")
        } catch (e: AntivirusScannerUnavailableException) {
            call.respond(HttpStatusCode.BadGateway, e.message ?: "Antivirus scan could not be completed.")
        } catch (e: Exception) {
            call.respond(HttpStatusCode.InternalServerError, "Error processing print job: ${e.message}")
        } finally {
            workingDir.deleteRecursively()
        }
    }
}

private fun buildWorkingFileName(originalFileName: String, extension: String): String {
    val safeBaseName = originalFileName.substringBeforeLast('.', originalFileName)
        .replace(Regex("[^A-Za-z0-9._-]"), "_")
        .ifBlank { "uploaded_file" }
    val normalizedExtension = if (extension == "xmlx") "xlsx" else extension.ifBlank { "bin" }
    return "$safeBaseName.$normalizedExtension"
}

private fun normalizeTextLikeFile(sourceFile: File, workingDir: File): File {
    val textFile = workingDir.resolve(sourceFile.nameWithoutExtension + ".txt")
    sourceFile.copyTo(textFile, overwrite = true)
    return textFile
}

private fun convertOfficeDocumentToPdf(sourceFile: File, originalExtension: String, workingDir: File): File {
    val outputDir = workingDir.resolve("converted")
    outputDir.mkdirs()
    val convertCommand = listOf(
        "soffice", "--headless", "--nologo", "--nodefault", "--nolockcheck", "--norestore",
        "--convert-to", "pdf:writer_pdf_Export", "--outdir", outputDir.absolutePath, sourceFile.absolutePath,
    )
    val conversionResult = execCommand(convertCommand)
    if (!conversionResult.success) {
        throw IllegalStateException("LibreOffice conversion failed for .$originalExtension: ${conversionResult.errorMessage.ifBlank { conversionResult.output }}")
    }
    val producedPdf = outputDir.resolve(sourceFile.nameWithoutExtension + ".pdf")
    if (producedPdf.exists()) return producedPdf
    val candidates = outputDir.listFiles()?.filter { it.extension.equals("pdf", ignoreCase = true) }.orEmpty()
    if (candidates.size == 1) return candidates.first()
    throw IllegalStateException("LibreOffice conversion did not produce a PDF for ${sourceFile.name}")
}
