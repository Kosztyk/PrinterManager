package com.pswidersk

import java.time.Instant

data class Email2PrintConfig(
    val enabled: Boolean = false,
    val emailAccount: String = "",
    val emailPassword: String = "",
    val smtpUsername: String = "",
    val smtpPassword: String = "",
    val fromAddress: String = "",
    val imapServer: String = "",
    val imapPort: Int = 993,
    val smtpServer: String = "",
    val smtpPort: Int = 587,
    val printerName: String = "",
    val sleepTime: Int = 60,
    val confirmSubject: String = "Your Print Job Confirmation",
    val printEmailBody: Boolean = false,
    val securityWord: String = "",
    val allowedSenders: List<String> = emptyList(),
    val allowedAttachmentTypes: List<String> = emptyList(),
    val detailedConfirmation: Boolean = false,
) {
    fun toResponse(): Email2PrintConfigResponse = Email2PrintConfigResponse(
        enabled = enabled,
        emailAccount = emailAccount,
        emailPasswordConfigured = emailPassword.isNotBlank(),
        smtpUsername = smtpUsername,
        smtpPasswordConfigured = smtpPassword.isNotBlank(),
        fromAddress = fromAddress,
        imapServer = imapServer,
        imapPort = imapPort,
        smtpServer = smtpServer,
        smtpPort = smtpPort,
        printerName = printerName,
        sleepTime = sleepTime,
        confirmSubject = confirmSubject,
        printEmailBody = printEmailBody,
        securityWord = securityWord,
        allowedSenders = allowedSenders,
        allowedAttachmentTypes = allowedAttachmentTypes,
        detailedConfirmation = detailedConfirmation,
    )
}

data class Email2PrintConfigResponse(
    val enabled: Boolean,
    val emailAccount: String,
    val emailPasswordConfigured: Boolean,
    val smtpUsername: String,
    val smtpPasswordConfigured: Boolean,
    val fromAddress: String,
    val imapServer: String,
    val imapPort: Int,
    val smtpServer: String,
    val smtpPort: Int,
    val printerName: String,
    val sleepTime: Int,
    val confirmSubject: String,
    val printEmailBody: Boolean,
    val securityWord: String,
    val allowedSenders: List<String>,
    val allowedAttachmentTypes: List<String>,
    val detailedConfirmation: Boolean,
)

data class Email2PrintConfigUpdateRequest(
    val enabled: Boolean? = null,
    val emailAccount: String? = null,
    val emailPassword: String? = null,
    val smtpUsername: String? = null,
    val smtpPassword: String? = null,
    val fromAddress: String? = null,
    val imapServer: String? = null,
    val imapPort: Int? = null,
    val smtpServer: String? = null,
    val smtpPort: Int? = null,
    val printerName: String? = null,
    val sleepTime: Int? = null,
    val confirmSubject: String? = null,
    val printEmailBody: Boolean? = null,
    val securityWord: String? = null,
    val allowedSenders: List<String>? = null,
    val allowedAttachmentTypes: List<String>? = null,
    val detailedConfirmation: Boolean? = null,
)

data class Email2PrintStatus(
    val enabled: Boolean,
    val running: Boolean,
    val pid: Long? = null,
    val lastStartedAt: String? = null,
    val lastMailboxCheckAt: String? = null,
    val lastSuccessfulPrintAt: String? = null,
    val lastError: String? = null,
    val lastSeenMessageCount: Int = 0,
    val lastProcessedFrom: String? = null,
    val lastPrintedFiles: List<String> = emptyList(),
    val updatedAt: String = Instant.now().toString(),
)

data class Email2PrintActionResponse(
    val success: Boolean,
    val action: String,
    val message: String,
    val status: Email2PrintStatus,
)
