package com.coinhabit.auth_service.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.mail.MailAuthenticationException
import org.springframework.mail.MailSendException
import java.net.SocketTimeoutException

class SmtpDiagnosticsTest {
    @Test
    fun safeReasons() {
        assertEquals("timeout", smtpReason(MailSendException("private", SocketTimeoutException())))
        assertEquals("authentication smtpCode=535", smtpReason(MailAuthenticationException("535 private")))
        assertEquals("rejected smtpCode=550", smtpReason(IllegalArgumentException("550 mailbox@example.com")))
        assertEquals("send_error", smtpReason(Exception("token=private")))
    }
}
