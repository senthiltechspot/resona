package app.resona.core.provider.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HttpOptionsTest {

    @Test fun `parses key value lines and trims`() {
        val headers = HttpOptions.parseHeaders(
            """
            X-Authelia-User: listener
            CF-Access-Client-Id:   abc123
            """.trimIndent(),
        )
        assertEquals(mapOf("X-Authelia-User" to "listener", "CF-Access-Client-Id" to "abc123"), headers)
    }

    @Test fun `drops blank, colon-less and malformed lines`() {
        val headers = HttpOptions.parseHeaders(
            """

            not-a-header-line
            : missing name
            Bad Header: value
            Good-One: yes
            """.trimIndent(),
        )
        assertEquals(mapOf("Good-One" to "yes"), headers)
    }

    @Test fun `null or empty input is an empty map`() {
        assertTrue(HttpOptions.parseHeaders(null).isEmpty())
        assertTrue(HttpOptions.parseHeaders("   ").isEmpty())
    }

    @Test fun `isNoop only when nothing is set`() {
        assertTrue(HttpOptions("host").isNoop)
        assertTrue(!HttpOptions("host", allowInsecureTls = true).isNoop)
        assertTrue(!HttpOptions("host", extraHeaders = mapOf("A" to "b")).isNoop)
    }
}
