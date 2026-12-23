package com.coinhabit.auth_service.service

import org.springframework.mail.MailAuthenticationException
import org.springframework.mail.MailSendException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

// Never log exception messages: provider replies may include addresses or message content.
internal fun smtpReason(error: Throwable): String {
    val causes = generateSequence(error) { it.cause }.take(12).toList()
    val failures = causes + causes.filterIsInstance<MailSendException>().flatMap { ex ->
        ex.failedMessages.values.flatMap { nested ->
            generateSequence<Throwable>(nested) { it.cause }.take(12).toList()
        }
    }
    val code = failures.firstNotNullOfOrNull {
        Regex("""^([45][0-9]{2})(?:[ -]|$)""").find(it.message.orEmpty())?.groupValues?.get(1)
    }
    val reason = when {
        failures.any { it is UnknownHostException } -> "dns"
        failures.any { it is SSLException } -> "tls"
        failures.any { it is SocketTimeoutException } -> "timeout"
        failures.any { it is ConnectException } -> "connection"
        failures.any { it is MailAuthenticationException } -> "authentication"
        error is IllegalStateException -> "configuration"
        code != null -> "rejected"
        else -> "send_error"
    }
    return if (code == null) reason else "$reason smtpCode=$code"
}
