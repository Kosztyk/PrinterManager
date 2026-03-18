package com.pswidersk

import java.sql.ResultSet

class Email2PrintSettingsRepository(private val cryptoService: CryptoService) {
    fun get(): Email2PrintConfig = DatabaseFactory.connection().use { conn ->
        conn.prepareStatement(
            """
            SELECT enabled, email_account, email_password_enc, smtp_username, smtp_password_enc,
                   from_address, imap_server, imap_port, smtp_server, smtp_port, printer_name,
                   sleep_time, confirm_subject, print_email_body, security_word, allowed_senders,
                   allowed_attachment_types, detailed_confirmation
            FROM email2print_settings WHERE id = 1
            """.trimIndent()
        ).use { stmt ->
            stmt.executeQuery().use { rs ->
                if (rs.next()) mapConfig(rs) else Email2PrintConfig()
            }
        }
    }

    fun save(config: Email2PrintConfig, updatedBy: Long? = null): Email2PrintConfig {
        DatabaseFactory.connection().use { conn ->
            conn.prepareStatement(
                """
                INSERT INTO email2print_settings (
                    id, enabled, email_account, email_password_enc, smtp_username, smtp_password_enc,
                    from_address, imap_server, imap_port, smtp_server, smtp_port, printer_name,
                    sleep_time, confirm_subject, print_email_body, security_word, allowed_senders,
                    allowed_attachment_types, detailed_confirmation, updated_by, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW())
                ON CONFLICT (id) DO UPDATE SET
                    enabled = EXCLUDED.enabled,
                    email_account = EXCLUDED.email_account,
                    email_password_enc = EXCLUDED.email_password_enc,
                    smtp_username = EXCLUDED.smtp_username,
                    smtp_password_enc = EXCLUDED.smtp_password_enc,
                    from_address = EXCLUDED.from_address,
                    imap_server = EXCLUDED.imap_server,
                    imap_port = EXCLUDED.imap_port,
                    smtp_server = EXCLUDED.smtp_server,
                    smtp_port = EXCLUDED.smtp_port,
                    printer_name = EXCLUDED.printer_name,
                    sleep_time = EXCLUDED.sleep_time,
                    confirm_subject = EXCLUDED.confirm_subject,
                    print_email_body = EXCLUDED.print_email_body,
                    security_word = EXCLUDED.security_word,
                    allowed_senders = EXCLUDED.allowed_senders,
                    allowed_attachment_types = EXCLUDED.allowed_attachment_types,
                    detailed_confirmation = EXCLUDED.detailed_confirmation,
                    updated_by = EXCLUDED.updated_by,
                    updated_at = NOW()
                """.trimIndent()
            ).use { stmt ->
                stmt.setLong(1, 1)
                stmt.setBoolean(2, config.enabled)
                stmt.setString(3, config.emailAccount)
                stmt.setString(4, cryptoService.encrypt(config.emailPassword))
                stmt.setString(5, config.smtpUsername)
                stmt.setString(6, cryptoService.encrypt(config.smtpPassword))
                stmt.setString(7, config.fromAddress)
                stmt.setString(8, config.imapServer)
                stmt.setInt(9, config.imapPort)
                stmt.setString(10, config.smtpServer)
                stmt.setInt(11, config.smtpPort)
                stmt.setString(12, config.printerName)
                stmt.setInt(13, config.sleepTime)
                stmt.setString(14, config.confirmSubject)
                stmt.setBoolean(15, config.printEmailBody)
                stmt.setString(16, config.securityWord)
                stmt.setString(17, config.allowedSenders.joinToString(","))
                stmt.setString(18, config.allowedAttachmentTypes.joinToString(","))
                stmt.setBoolean(19, config.detailedConfirmation)
                if (updatedBy != null) stmt.setLong(20, updatedBy) else stmt.setNull(20, java.sql.Types.BIGINT)
                stmt.executeUpdate()
            }
        }
        return get()
    }

    private fun mapConfig(rs: ResultSet): Email2PrintConfig = Email2PrintConfig(
        enabled = rs.getBoolean("enabled"),
        emailAccount = rs.getString("email_account") ?: "",
        emailPassword = cryptoService.decrypt(rs.getString("email_password_enc") ?: ""),
        smtpUsername = rs.getString("smtp_username") ?: "",
        smtpPassword = cryptoService.decrypt(rs.getString("smtp_password_enc") ?: ""),
        fromAddress = rs.getString("from_address") ?: "",
        imapServer = rs.getString("imap_server") ?: "",
        imapPort = rs.getInt("imap_port"),
        smtpServer = rs.getString("smtp_server") ?: "",
        smtpPort = rs.getInt("smtp_port"),
        printerName = rs.getString("printer_name") ?: "",
        sleepTime = rs.getInt("sleep_time"),
        confirmSubject = rs.getString("confirm_subject") ?: "Your Print Job Confirmation",
        printEmailBody = rs.getBoolean("print_email_body"),
        securityWord = rs.getString("security_word") ?: "",
        allowedSenders = (rs.getString("allowed_senders") ?: "").splitByCommas(),
        allowedAttachmentTypes = (rs.getString("allowed_attachment_types") ?: "").splitByCommas(),
        detailedConfirmation = rs.getBoolean("detailed_confirmation"),
    )
}
