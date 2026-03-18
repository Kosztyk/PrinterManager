package com.pswidersk

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import org.slf4j.Logger
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists
import kotlin.io.path.inputStream

class Email2PrintProcessManager(
    private val configStore: Email2PrintConfigStore,
    private val log: Logger,
    private val workerScriptPath: Path = Paths.get("/app/email2print/print_email.py"),
    private val runtimeConfigPath: Path = Paths.get("/app/data/email2print-runtime.json"),
    private val statePath: Path = Paths.get("/app/data/email2print-state.json"),
    private val workerLogPath: Path = Paths.get("/app/data/email2print.log"),
    private val pythonExecutable: String = listOf(
        "/opt/email2print-venv/bin/python",
        "/opt/email2print-venv/bin/python3",
        "python3",
        "python"
    ).firstOrNull { File(it).exists() || !it.startsWith("/") } ?: "python3",
    private val objectMapper: ObjectMapper = ObjectMapper(),
) {
    private val lock = Any()

    @Volatile
    private var process: Process? = null

    fun startIfEnabled(): Email2PrintStatus {
        val config = configStore.read()
        return if (config.enabled) start() else currentStatus()
    }

    fun start(): Email2PrintStatus = synchronized(lock) {
        val current = process
        if (current?.isAlive == true) return currentStatus()
        prepareRuntimeFiles()
        val builder = ProcessBuilder(
            pythonExecutable,
            workerScriptPath.toString(),
            "--config", runtimeConfigPath.toString(),
            "--state", statePath.toString(),
            "--log", workerLogPath.toString(),
            "--mode", "loop",
        ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(workerLogPath.toFile()))

        val started = builder.start()
        process = started
        writeManagerState(running = true, pid = started.pid(), lastError = null)
        log.info("Started email2print worker with pid {}", started.pid())
        return currentStatus()
    }

    fun stop(): Email2PrintStatus = synchronized(lock) {
        val current = process
        if (current != null && current.isAlive) {
            current.destroy()
            if (!current.waitFor(8, TimeUnit.SECONDS)) {
                current.destroyForcibly()
                current.waitFor(5, TimeUnit.SECONDS)
            }
        }
        process = null
        writeManagerState(running = false, pid = null)
        log.info("Stopped email2print worker")
        return currentStatus()
    }

    fun restart(): Email2PrintStatus = synchronized(lock) {
        stop()
        return if (configStore.read().enabled) start() else currentStatus()
    }

    fun runCheckNow(timeoutSeconds: Long = 300): Email2PrintStatus = synchronized(lock) {
        prepareRuntimeFiles()
        val command = ProcessBuilder(
            pythonExecutable,
            workerScriptPath.toString(),
            "--config", runtimeConfigPath.toString(),
            "--state", statePath.toString(),
            "--log", workerLogPath.toString(),
            "--mode", "once",
        ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(workerLogPath.toFile())).start()

        val finished = command.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) {
            command.destroyForcibly()
            writeManagerState(running = process?.isAlive == true, pid = process?.pid(), lastError = "One-shot mailbox check timed out after ${timeoutSeconds}s")
        }
        return currentStatus()
    }

    fun currentStatus(): Email2PrintStatus {
        val current = process
        return configStore.statusSnapshot(running = current?.isAlive == true, pid = current?.pid(), stateNode = readStateNode())
    }

    fun readLogs(lines: Int = 200): String = tailFile(workerLogPath, lines)

    fun syncConfig(): Email2PrintStatus = synchronized(lock) {
        prepareRuntimeFiles()
        log.info("Synchronized email2print runtime config to {}", runtimeConfigPath)
        currentStatus()
    }

    private fun prepareRuntimeFiles() {
        Files.createDirectories(workerLogPath.parent)
        Files.createDirectories(statePath.parent)
        Files.createDirectories(runtimeConfigPath.parent)
        if (!workerLogPath.exists()) Files.createFile(workerLogPath)
        val config = configStore.read()
        val node = objectMapper.createObjectNode().apply {
            put("enabled", config.enabled)
            put("emailAccount", config.emailAccount)
            put("emailPassword", config.emailPassword)
            put("smtpUsername", config.smtpUsername)
            put("smtpPassword", config.smtpPassword)
            put("fromAddress", config.fromAddress)
            put("imapServer", config.imapServer)
            put("imapPort", config.imapPort)
            put("smtpServer", config.smtpServer)
            put("smtpPort", config.smtpPort)
            put("printerName", config.printerName)
            put("sleepTime", config.sleepTime)
            put("confirmSubject", config.confirmSubject)
            put("printEmailBody", config.printEmailBody)
            put("securityWord", config.securityWord)
            putArray("allowedSenders").addAll(config.allowedSenders.map { objectMapper.nodeFactory.textNode(it) })
            putArray("allowedAttachmentTypes").addAll(config.allowedAttachmentTypes.map { objectMapper.nodeFactory.textNode(it) })
            put("detailedConfirmation", config.detailedConfirmation)
        }
        val tmp = Files.createTempFile(runtimeConfigPath.parent, runtimeConfigPath.fileName.toString(), ".tmp")
        Files.writeString(tmp, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(node) + "\n")
        Files.move(tmp, runtimeConfigPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun readStateNode(): JsonNode? {
        if (!statePath.exists()) return null
        return try {
            statePath.inputStream().use { input -> objectMapper.readTree(input) }
        } catch (e: Exception) {
            log.warn("Failed to read email2print state file {}: {}", statePath, e.message)
            null
        }
    }

    private fun writeManagerState(running: Boolean, pid: Long?, lastError: String? = null) {
        val currentNode = (readStateNode() as? ObjectNode) ?: objectMapper.createObjectNode()
        currentNode.put("running", running)
        if (pid != null) currentNode.put("pid", pid) else currentNode.putNull("pid")
        if (currentNode.path("lastStartedAt").isMissingNode && running) currentNode.put("lastStartedAt", Instant.now().toString())
        if (lastError != null) currentNode.put("lastError", lastError) else if (running) currentNode.putNull("lastError")
        currentNode.put("updatedAt", Instant.now().toString())
        Files.createDirectories(statePath.parent)
        val tmp = Files.createTempFile(statePath.parent, statePath.fileName.toString(), ".tmp")
        Files.writeString(tmp, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(currentNode) + "\n")
        Files.move(tmp, statePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
