
package com.pswidersk

import jakarta.mail.Message
import jakarta.mail.PasswordAuthentication
import jakarta.mail.Session
import jakarta.mail.Transport
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import java.util.Properties

class MailService {
    fun sendEmail(config: Email2PrintConfig, to: String, subject: String, body: String) {
        require(config.smtpServer.isNotBlank()) { "SMTP server is not configured" }
        require(config.fromAddress.isNotBlank()) { "From address is not configured" }

        val props = Properties().apply {
            put("mail.smtp.auth", "true")
            put("mail.smtp.starttls.enable", "true")
            put("mail.smtp.host", config.smtpServer)
            put("mail.smtp.port", config.smtpPort.toString())
        }

        val session = Session.getInstance(props, object : jakarta.mail.Authenticator() {
            override fun getPasswordAuthentication(): PasswordAuthentication =
                PasswordAuthentication(config.smtpUsername, config.smtpPassword)
        })

        val message = MimeMessage(session).apply {
            setFrom(InternetAddress(config.fromAddress))
            setRecipients(Message.RecipientType.TO, InternetAddress.parse(to))
            setSubject(subject)
            setText(body)
        }

        Transport.send(message)
    }
}
