package com.centyllion.nisma

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NismaProtocolTest {

    private fun payload(
        session: String = "nonce-1",
        nbd2: String = "{\"model\":{}}",
        source: String = "# declare",
        type: String = NismaProtocol.PAYLOAD_TYPE,
        version: Int = NismaProtocol.PAYLOAD_VERSION,
    ) = NismaModelPayload(
        type = type, version = version, session = session, nbd2 = nbd2, source = source,
    )

    @Test
    fun originOfExtractsTheOrigin() {
        assertEquals("http://127.0.0.1:8081", NismaProtocol.originOf("http://127.0.0.1:8081/"))
        assertEquals("http://127.0.0.1:8081", NismaProtocol.originOf("http://127.0.0.1:8081/index.html?x=1#y"))
        assertEquals("https://nisma.example", NismaProtocol.originOf("https://nisma.example/atelier/"))
        assertEquals("http://example.com", NismaProtocol.originOf("HTTP://Example.COM:80/"))
        assertEquals("https://example.com", NismaProtocol.originOf("https://example.com:443"))
        assertEquals("https://example.com:8443", NismaProtocol.originOf("https://example.com:8443/a"))
        assertEquals("http://[::1]:5080", NismaProtocol.originOf("http://[::1]:5080/"))
        assertEquals("", NismaProtocol.originOf(""))
        assertEquals("", NismaProtocol.originOf("pas une url"))
        assertEquals("", NismaProtocol.originOf("ftp://example.com/"))
        assertEquals("", NismaProtocol.originOf("https://user@example.com/"))
        assertEquals("", NismaProtocol.originOf("http://"))
    }

    @Test
    fun allowedOriginsIgnoreCaseAndTrailingSlash() {
        val allowed = listOf("http://127.0.0.1:8081/", "https://netbiodyn.example")
        assertTrue(NismaProtocol.isAllowedOrigin("http://127.0.0.1:8081", allowed))
        assertTrue(NismaProtocol.isAllowedOrigin("HTTP://127.0.0.1:8081/", allowed))
        assertTrue(NismaProtocol.isAllowedOrigin("https://NetBioDyn.example", allowed))
        assertFalse(NismaProtocol.isAllowedOrigin("http://127.0.0.1:8082", allowed))
        assertFalse(NismaProtocol.isAllowedOrigin("http://127.0.0.1:8081.evil.example", allowed))
        assertFalse(NismaProtocol.isAllowedOrigin("", allowed))
    }

    @Test
    fun base64UrlMatchesReferenceVectors() {
        assertEquals("", NismaProtocol.base64UrlEncode(""))
        assertEquals("YQ", NismaProtocol.base64UrlEncode("a"))
        assertEquals("YWI", NismaProtocol.base64UrlEncode("ab"))
        assertEquals("YWJj", NismaProtocol.base64UrlEncode("abc"))
        assertEquals("aGVsbG8", NismaProtocol.base64UrlEncode("hello"))
        assertEquals("w6k", NismaProtocol.base64UrlEncode("é"))
        assertEquals("bGlnbmUxCmxpZ25lMg", NismaProtocol.base64UrlEncode("ligne1\nligne2"))
        assertEquals(
            "SmV1IGRlIGxhIHZpZSDigJQgZGV1eCBjb21wb3J0ZW1lbnRz",
            NismaProtocol.base64UrlEncode("Jeu de la vie — deux comportements")
        )
        assertFalse(NismaProtocol.base64UrlEncode("a+b/c").contains('+'))
        assertFalse(NismaProtocol.base64UrlEncode("a+b/c").contains('/'))
        assertFalse(NismaProtocol.base64UrlEncode("a+b/c").contains('='))
    }

    @Test
    fun base64UrlDecodeRoundTripsEncodedText() {
        val samples = listOf("", "a", "ab", "abc", "hello", "é", "ligne1\nligne2",
            "Jeu de la vie — deux comportements", "{\"ok\":true,\"source\":\"# declare\"}")
        for (sample in samples) {
            assertEquals(sample, NismaProtocol.base64UrlDecode(NismaProtocol.base64UrlEncode(sample)))
        }
        assertNotNull(NismaProtocol.base64UrlDecode("YQ"))
        assertNull(NismaProtocol.base64UrlDecode("a+b"))
        assertNull(NismaProtocol.base64UrlDecode("a/b"))
        assertNull(NismaProtocol.base64UrlDecode("a="))
        assertNull(NismaProtocol.base64UrlDecode("A"))
        assertNull(NismaProtocol.base64UrlDecode("AAAAA"))
    }

    @Test
    fun acceptsAValidPostMessagePayload() {
        assertTrue(
            NismaProtocol.acceptsModelPayload(
                payload(), "nonce-1", "https://nisma.example", "https://nisma.example/"
            )
        )
    }

    @Test
    fun rejectsInvalidPostMessagePayloads() {
        val origin = "https://nisma.example"
        fun accepted(p: NismaModelPayload, session: String = "nonce-1", eventOrigin: String = origin) =
            NismaProtocol.acceptsModelPayload(p, session, eventOrigin, origin)

        assertFalse(accepted(payload(type = "autre")))
        assertFalse(accepted(payload(version = 2)))
        assertFalse(accepted(payload(session = "nonce-2")))
        assertFalse(accepted(payload(), session = ""))
        assertFalse(accepted(payload(nbd2 = "")))
        assertFalse(accepted(payload(source = "x".repeat(NismaProtocol.MAX_SOURCE + 1))))
        assertFalse(accepted(payload(nbd2 = "x".repeat(NismaProtocol.MAX_NBD2 + 1))))
        assertFalse(accepted(payload(), eventOrigin = "https://evil.example"))
        assertFalse(NismaProtocol.acceptsModelPayload(payload(), "nonce-1", origin, ""))
    }

    @Test
    fun validatesHandoffResponses() {
        val ok = NismaHandoff(ok = true, nbd2 = "{}", source = "# declare", session = "nonce-1")
        assertTrue(NismaProtocol.acceptsHandoffResponse(ok, "nonce-1"))
        assertFalse(NismaProtocol.acceptsHandoffResponse(ok.copy(ok = false), "nonce-1"))
        assertFalse(NismaProtocol.acceptsHandoffResponse(ok.copy(nbd2 = ""), "nonce-1"))
        assertFalse(NismaProtocol.acceptsHandoffResponse(ok.copy(session = "nonce-2"), "nonce-1"))
        assertFalse(NismaProtocol.acceptsHandoffResponse(ok.copy(source = "x".repeat(NismaProtocol.MAX_SOURCE + 1)), "nonce-1"))
    }
}
