package io.opacly.app

import io.sentry.SentryEvent
import io.sentry.protocol.Request
import io.sentry.protocol.User
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CrashReporterScrubTest {
    @Test
    fun scrubEventRemovesUserCookiesHeadersAndSensitiveExtras() {
        val event = SentryEvent().apply {
            user = User().apply {
                email = "driver@example.test"
                ipAddress = "127.0.0.1"
            }
            request = Request().apply {
                cookies = "opacly_session=secret"
                headers = mutableMapOf(
                    "Authorization" to "Bearer secret",
                    "X-Request-ID" to "req-123"
                )
                data = mapOf("password" to "hunter2")
            }
            setExtra("user_email", "driver@example.test")
            setExtra("entry_otp", "482913")
            setExtra("screen", "Explore")
            setTag("auth_token", "tok_secret")
            setTag("flavor", "full")
        }

        val scrubbed = CrashReporter.scrubEvent(event)
        assertNull(scrubbed.user)
        assertNull(scrubbed.request?.cookies)
        assertNull(scrubbed.request?.data)
        assertFalse(scrubbed.request?.headers?.containsKey("Authorization") == true)
        assertEquals("req-123", scrubbed.request?.headers?.get("X-Request-ID"))
        assertEquals("[REDACTED]", scrubbed.extras?.get("user_email"))
        assertEquals("[REDACTED]", scrubbed.extras?.get("entry_otp"))
        assertEquals("Explore", scrubbed.extras?.get("screen"))
        assertNull(scrubbed.tags?.get("auth_token"))
        assertEquals("full", scrubbed.tags?.get("flavor"))
    }
}
